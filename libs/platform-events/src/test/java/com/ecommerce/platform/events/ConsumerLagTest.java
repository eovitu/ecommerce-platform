package com.ecommerce.platform.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

@Testcontainers
@Timeout(60)
class ConsumerLagTest {

    @Container
    static final KafkaContainer BROKER = new KafkaContainer("apache/kafka:4.4.0");

    private final AtomicLong nanos = new AtomicLong();

    @Test
    void sumsPerTopicWhatEachGroupHasNotConfirmedEvenWithNoConsumerRunning() throws Exception {
        Map<String, Object> config = Map.of("bootstrap.servers", BROKER.getBootstrapServers());
        try (Admin admin = Admin.create(config);
                var producer = new KafkaProducer<String, String>(config, new StringSerializer(), new StringSerializer());
                var lag = new ConsumerLag(() -> config, List.of("order", "search", "never-ran"), nanos::get)) {
            admin.createTopics(List.of(new NewTopic("products", 3, (short) 1), new NewTopic("stock", 1, (short) 1)))
                    .all().get();
            for (int partition = 0; partition < 3; partition++) {
                for (int i = 0; i < 10; i++) {
                    producer.send(new ProducerRecord<>("products", partition, "key", "value")).get();
                }
            }
            producer.send(new ProducerRecord<>("stock", 0, "key", "value")).get();
            // A partição 2 nunca foi confirmada: conta inteira.
            admin.alterConsumerGroupOffsets("order", Map.of(
                    new TopicPartition("products", 0), new OffsetAndMetadata(4),
                    new TopicPartition("products", 1), new OffsetAndMetadata(10))).all().get();
            admin.alterConsumerGroupOffsets("search", Map.of(
                    new TopicPartition("stock", 0), new OffsetAndMetadata(1))).all().get();

            ConsumerLag.Report report = lag.report();

            assertThat(report.available()).isTrue();
            assertThat(report.lag()).containsExactly(
                    new ConsumerLag.Entry("order", "products", 16L),
                    new ConsumerLag.Entry("search", "stock", 0L));

            producer.send(new ProducerRecord<>("stock", 0, "key", "value")).get();
            nanos.addAndGet(Duration.ofSeconds(9).toNanos());
            assertThat(lag.report()).as("antes de 10 s vale o cálculo anterior").isSameAs(report);

            nanos.addAndGet(Duration.ofSeconds(1).toNanos());
            assertThat(lag.report().lag()).contains(new ConsumerLag.Entry("search", "stock", 1L));
        }
    }

    @Test
    void withoutABrokerThereIsNoNumberAtAll() {
        Map<String, Object> config = Map.of("bootstrap.servers", "127.0.0.1:1");
        try (var lag = new ConsumerLag(() -> config, List.of("order"), nanos::get)) {
            ConsumerLag.Report report = lag.report();

            assertThat(report.available()).isFalse();
            assertThat(report.lag()).isNull();
        }
    }
}
