package com.ecommerce.platform.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {"platform.events.retry-interval=50ms", "spring.kafka.consumer.group-id=test",
        "spring.kafka.consumer.auto-offset-reset=earliest", "spring.kafka.consumer.enable-auto-commit=false", "platform.events.monitored-groups=test"})
@Timeout(60)
class EventsTest {

    private static final AtomicInteger attempts = new AtomicInteger();
    private static volatile int failuresLeft;
    private static volatile RuntimeException failure;
    private static volatile String seenCorrelation;

    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private KafkaContainer broker;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Outbox outbox;
    @Autowired
    private EventCleanup cleanup;
    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private PlatformHealth health;

    @Test
    void theHealthDetailsMeasureTheLagOfTheMonitoredGroups() {
        String marker = UUID.randomUUID().toString();
        kafka.send("test.thing.v1", marker, event(UUID.randomUUID(), marker, "thing.changed"));
        awaitEffect(marker);

        assertThat(health.health().getDetails()).containsKeys("computedAt", "lag")
                .containsEntry("dependencies", Map.of("kafka", "UP"));
    }

    @BeforeEach
    void reset() {
        jdbc.sql("TRUNCATE outbox_event, processed_event, effect").update();
        attempts.set(0);
        failuresLeft = 0;
    }

    @Test
    void repeatedEventHasOneEffect() {
        String event = event(UUID.randomUUID(), "a", "thing.changed");
        for (int i = 0; i < 5; i++) {
            kafka.send("test.thing.v1", "a", event);
        }
        String marker = UUID.randomUUID().toString();
        kafka.send("test.thing.v1", "a", event(UUID.randomUUID(), marker, "thing.changed"));

        awaitEffect(marker);
        assertThat(effects("a")).isEqualTo(1);
    }

    @Test
    void unknownTypeIsIgnored() {
        String marker = UUID.randomUUID().toString();
        kafka.send("test.thing.v1", "k", event(UUID.randomUUID(), "x", "thing.not_known_yet"));
        kafka.send("test.thing.v1", "k", event(UUID.randomUUID(), marker, "thing.changed"));

        awaitEffect(marker);
        assertThat(effects("x")).isZero();
    }

    @Test
    void failureUndoesTheEffectAndTheIdThenRetries() {
        failure = new IllegalStateException("bad data");
        failuresLeft = 3;
        kafka.send("test.thing.v1", "k", event(UUID.randomUUID(), "retry", "thing.changed"));

        awaitEffect("retry");
        assertThat(attempts).hasValue(4);
        assertThat(effects("retry")).isEqualTo(1);
    }

    @Test
    void dataErrorGoesToTheDeadLetterTopicAfterFiveRetriesAndCanBeReplayed() throws Exception {
        failure = new IncorrectResultSizeDataAccessException(1);
        failuresLeft = Integer.MAX_VALUE;
        kafka.send("test.thing.v1", "k", event(UUID.randomUUID(), "poison", "thing.changed"));
        kafka.send("test.thing.v1", "k", "{ not json");

        await().atMost(Duration.ofSeconds(30)).until(() -> attempts.get() == 6);
        failuresLeft = 0;
        String marker = UUID.randomUUID().toString();
        kafka.send("test.thing.v1", "k", event(UUID.randomUUID(), marker, "thing.changed"));
        awaitEffect(marker);
        assertThat(effects("poison")).isZero();

        // O ilegível volta para o dead letter topic; o que foi corrigido é aplicado.
        assertThat(DltReplay.replay(broker.getBootstrapServers(), "test.thing.v1.test.dlt")).isEqualTo(2);
        awaitEffect("poison");
        assertThat(effects("poison")).isEqualTo(1);
    }

    @Test
    void dependencyFailureNeverGoesToTheDeadLetterTopic() {
        failure = new CannotAcquireLockException("database is away");
        failuresLeft = 9;
        kafka.send("test.thing.v1", "k", event(UUID.randomUUID(), "patient", "thing.changed"));

        awaitEffect("patient");
        assertThat(attempts).hasValue(10);
    }

    @Test
    void outboxNeedsTheBusinessTransactionAndCarriesTheCorrelation() {
        assertThatThrownBy(() -> outbox.append("test.thing", "a", "thing.changed", 1, Map.of()))
                .isInstanceOf(IllegalTransactionStateException.class);

        MDC.put("correlationId", "pedido-12345");
        try {
            transaction.executeWithoutResult(tx -> outbox.append("test.thing", "a", "thing.changed", 1, Map.of()));
        } finally {
            MDC.clear();
        }
        assertThat(jdbc.sql("SELECT correlation_id FROM outbox_event WHERE id = CAST(payload->>'eventId' AS uuid)")
                .query(String.class).single()).isEqualTo("pedido-12345");
    }

    @Test
    void consumerSeesTheCorrelationOfTheRequest() {
        var record = new org.apache.kafka.clients.producer.ProducerRecord<>("test.thing.v1", "k",
                event(UUID.randomUUID(), "traced", "thing.changed"));
        record.headers().add("correlationId", "pedido-67890".getBytes());
        kafka.send(record);

        awaitEffect("traced");
        assertThat(seenCorrelation).isEqualTo("pedido-67890");
    }

    @Test
    void cleanupKeepsWhatIsRecent() {
        for (String age : List.of("4 days", "2 days")) {
            jdbc.sql("INSERT INTO outbox_event (id, aggregatetype, aggregateid, type, payload, created_at) "
                    + "VALUES (gen_random_uuid(), 'a', 'a', 'a', '{}', now() - CAST(:age AS interval))")
                    .param("age", age).update();
        }
        for (String age : List.of("11 days", "9 days")) {
            jdbc.sql("INSERT INTO processed_event VALUES (gen_random_uuid(), now() - CAST(:age AS interval))")
                    .param("age", age).update();
        }
        cleanup.run();
        assertThat(jdbc.sql("SELECT count(*) FROM outbox_event").query(Integer.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM processed_event").query(Integer.class).single()).isEqualTo(1);
    }

    private void awaitEffect(String aggregate) {
        await().atMost(Duration.ofSeconds(30)).until(() -> effects(aggregate) > 0);
    }

    private int effects(String aggregate) {
        return jdbc.sql("SELECT count(*) FROM effect WHERE aggregate_id = :id").param("id", aggregate)
                .query(Integer.class).single();
    }

    private static String event(UUID id, String aggregate, String type) {
        return """
                {"eventId":"%s","eventType":"%s","occurredAt":"2026-12-22T18:00:00Z","aggregateId":"%s",
                 "aggregateVersion":1,"data":{},"addedLater":true}""".formatted(id, type, aggregate);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class App {

        @Bean
        @ServiceConnection
        static PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:18.7-alpine");
        }

        @Bean
        @ServiceConnection
        static KafkaContainer broker() {
            return new KafkaContainer("apache/kafka:4.4.0");
        }

        @Bean
        NewTopic topic() {
            return TopicBuilder.name("test.thing.v1").partitions(1).build();
        }

        @Bean
        NewTopic deadLetterTopic() {
            return TopicBuilder.name("test.thing.v1.test.dlt").partitions(1).build();
        }

        @Bean
        Listener listener(EventProcessor events, JdbcClient jdbc) {
            return new Listener(events, jdbc);
        }
    }

    static class Listener {

        private final EventProcessor events;
        private final JdbcClient jdbc;

        Listener(EventProcessor events, JdbcClient jdbc) {
            this.events = events;
            this.jdbc = jdbc;
        }

        @KafkaListener(topics = "test.thing.v1")
        void on(ConsumerRecord<String, String> record) {
            events.process(record, Map.of("thing.changed", event -> {
                seenCorrelation = MDC.get("correlationId");
                jdbc.sql("INSERT INTO effect VALUES (:id)").param("id", event.aggregateId()).update();
                boolean fail = failuresLeft > 0;
                // Contada só depois da decisão, senão o teste poderia mudar o resultado desta tentativa.
                attempts.incrementAndGet();
                if (fail) {
                    failuresLeft--;
                    throw failure;
                }
            }));
        }
    }
}
