package com.ecommerce.platform.events;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.KafkaFuture;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.GroupIdNotFoundException;
import org.apache.kafka.common.errors.UnknownTopicOrPartitionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Atraso dos grupos da plataforma, medido no broker: um consumidor caído não informa o próprio.
 * O resultado vale por 10 s.
 */
public class ConsumerLag implements AutoCloseable {

    public record Entry(String group, String topic, long lag) {
    }

    /** Sem resposta do broker, available é falso e lag é nulo: desconhecido não é zero. */
    public record Report(Instant computedAt, boolean available, List<Entry> lag) {
    }

    private static final Logger log = LoggerFactory.getLogger(ConsumerLag.class);
    private static final long CACHE_NANOS = Duration.ofSeconds(10).toNanos();
    private static final int TIMEOUT_MILLIS = 2000;

    private final Supplier<Map<String, Object>> config;
    private final List<String> groups;
    private final LongSupplier nanoTime;
    private Admin admin;
    private Report report;
    private long reportedAt;

    ConsumerLag(Supplier<Map<String, Object>> config, List<String> groups, LongSupplier nanoTime) {
        this.config = config;
        this.groups = groups;
        this.nanoTime = nanoTime;
    }

    public synchronized Report report() {
        if (report == null || nanoTime.getAsLong() - reportedAt >= CACHE_NANOS) {
            report = compute();
            reportedAt = nanoTime.getAsLong();
        }
        return report;
    }

    private Report compute() {
        try {
            if (admin == null) {
                Map<String, Object> settings = new HashMap<>(config.get());
                settings.put("request.timeout.ms", TIMEOUT_MILLIS);
                settings.put("default.api.timeout.ms", TIMEOUT_MILLIS);
                admin = Admin.create(settings);
            }
            return new Report(Instant.now(), true, measure());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | RuntimeException failure) {
            log.debug("consumer_lag_unavailable cause={}", failure.toString());
        }
        return new Report(Instant.now(), false, null);
    }

    private List<Entry> measure() throws InterruptedException, ExecutionException, TimeoutException {
        Map<String, Map<TopicPartition, OffsetAndMetadata>> committed = new TreeMap<>();
        for (String group : groups) {
            try {
                committed.put(group, get(admin.listConsumerGroupOffsets(group).partitionsToOffsetAndMetadata()));
            } catch (ExecutionException failure) {
                // Grupo de um serviço que nunca rodou.
                if (!(failure.getCause() instanceof GroupIdNotFoundException)) {
                    throw failure;
                }
            }
        }
        Map<String, List<TopicPartition>> topics = new HashMap<>();
        for (var name : committed.values().stream().flatMap(offsets -> offsets.keySet().stream())
                .map(TopicPartition::topic).distinct().toList()) {
            try {
                var description = get(admin.describeTopics(List.of(name)).topicNameValues().get(name));
                topics.put(name, description.partitions().stream()
                        .map(partition -> new TopicPartition(name, partition.partition())).toList());
            } catch (ExecutionException failure) {
                // Tópico apagado com posições ainda guardadas.
                if (!(failure.getCause() instanceof UnknownTopicOrPartitionException)) {
                    throw failure;
                }
            }
        }
        List<TopicPartition> partitions = topics.values().stream().flatMap(List::stream).toList();
        Map<TopicPartition, Long> ends = offsets(partitions, OffsetSpec.latest());
        Map<TopicPartition, Long> starts = offsets(partitions, OffsetSpec.earliest());

        List<Entry> entries = new ArrayList<>();
        committed.forEach((group, positions) -> positions.keySet().stream()
                .map(TopicPartition::topic).distinct().sorted().filter(topics::containsKey)
                .forEach(topic -> entries.add(new Entry(group, topic, topics.get(topic).stream()
                        .mapToLong(partition -> {
                            OffsetAndMetadata position = positions.get(partition);
                            long from = position != null ? position.offset() : starts.get(partition);
                            return Math.max(0, ends.get(partition) - from);
                        })
                        .sum()))));
        return entries;
    }

    private Map<TopicPartition, Long> offsets(List<TopicPartition> partitions, OffsetSpec spec)
            throws InterruptedException, ExecutionException, TimeoutException {
        Map<TopicPartition, OffsetSpec> request = new HashMap<>();
        partitions.forEach(partition -> request.put(partition, spec));
        Map<TopicPartition, Long> result = new HashMap<>();
        get(admin.listOffsets(request).all()).forEach((partition, info) -> result.put(partition, info.offset()));
        return result;
    }

    private static <T> T get(KafkaFuture<T> future)
            throws InterruptedException, ExecutionException, TimeoutException {
        return future.get(TIMEOUT_MILLIS + 1000, TimeUnit.MILLISECONDS);
    }

    @Override
    public synchronized void close() {
        if (admin != null) {
            admin.close(Duration.ofSeconds(1));
            admin = null;
        }
    }
}
