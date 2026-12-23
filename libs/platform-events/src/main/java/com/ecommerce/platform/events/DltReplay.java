package com.ecommerce.platform.events;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.ByteArraySerializer;

/**
 * Comando manual: devolve ao tópico original o que está num dead letter topic e ainda não foi
 * reenviado. Os outros grupos também recebem, e a deduplicação por id evita o efeito repetido.
 */
public final class DltReplay {

    private DltReplay() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !args[0].endsWith(".dlt")) {
            System.err.println("Uso: DltReplay <topico>.<grupo>.dlt");
            System.exit(2);
        }
        System.setProperty("logback.configurationFile", "dlt-replay-logback.xml");
        String servers = System.getenv().getOrDefault("KAFKA_BOOTSTRAP_SERVERS", "kafka:9092");
        System.out.println("Eventos reenviados: " + replay(servers, args[0]));
    }

    static int replay(String servers, String deadLetterTopic) throws Exception {
        Map<String, Object> consumer = Map.of("bootstrap.servers", servers, "group.id", "dlt-replay",
                "enable.auto.commit", false, "auto.offset.reset", "earliest",
                "key.deserializer", ByteArrayDeserializer.class, "value.deserializer", ByteArrayDeserializer.class);
        Map<String, Object> producer = Map.of("bootstrap.servers", servers, "acks", "all",
                "key.serializer", ByteArraySerializer.class, "value.serializer", ByteArraySerializer.class);
        int sent = 0;
        try (var from = new KafkaConsumer<byte[], byte[]>(consumer);
                var to = new KafkaProducer<byte[], byte[]>(producer)) {
            List<TopicPartition> partitions = from.partitionsFor(deadLetterTopic).stream()
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition())).toList();
            from.assign(partitions);
            // Só o que já estava lá: um evento que falhar de novo volta para cá e seria reenviado sem fim.
            Map<TopicPartition, Long> end = from.endOffsets(partitions);
            while (partitions.stream().anyMatch(partition -> from.position(partition) < end.get(partition))) {
                for (ConsumerRecord<byte[], byte[]> record : from.poll(Duration.ofSeconds(1))) {
                    TopicPartition partition = new TopicPartition(record.topic(), record.partition());
                    if (record.offset() >= end.get(partition)) {
                        continue;
                    }
                    to.send(original(record)).get();
                    from.commitSync(Map.of(partition, new OffsetAndMetadata(record.offset() + 1)));
                    sent++;
                }
            }
        }
        return sent;
    }

    private static ProducerRecord<byte[], byte[]> original(ConsumerRecord<byte[], byte[]> record) {
        String topic = new String(
                record.headers().lastHeader("kafka_dlt-original-topic").value(), StandardCharsets.UTF_8);
        List<Header> headers = StreamSupport.stream(record.headers().spliterator(), false)
                .filter(header -> !header.key().startsWith("kafka_")).toList();
        return new ProducerRecord<>(topic, null, record.key(), record.value(), headers);
    }
}
