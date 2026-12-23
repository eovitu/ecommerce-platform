package com.ecommerce.platform.events;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Aplica cada evento uma vez: o id é gravado na mesma transação do efeito. */
public class EventProcessor {

    private static final Logger log = LoggerFactory.getLogger(EventProcessor.class);

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final JsonMapper json;

    public EventProcessor(JdbcClient jdbc, TransactionTemplate transaction, JsonMapper json) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.json = json;
    }

    public void process(ConsumerRecord<String, String> record, Map<String, Consumer<Event>> handlers) {
        String correlationId = header(record, "correlationId");
        if (correlationId != null) {
            MDC.put("correlationId", correlationId);
        }
        try {
            Event event = read(record);
            Consumer<Event> handler = handlers.get(event.eventType());
            if (handler == null) {
                return;
            }
            transaction.executeWithoutResult(status -> {
                int first = jdbc.sql("""
                        INSERT INTO processed_event (event_id, processed_at) VALUES (:id, clock_timestamp())
                        ON CONFLICT DO NOTHING
                        """).param("id", event.eventId()).update();
                if (first == 1) {
                    handler.accept(event);
                } else {
                    log.info("event_repeated id={} type={}", event.eventId(), event.eventType());
                }
            });
        } finally {
            MDC.remove("correlationId");
        }
    }

    private Event read(ConsumerRecord<String, String> record) {
        try {
            Event event = json.readValue(record.value(), Event.class);
            if (event.eventId() == null || event.eventType() == null || event.aggregateId() == null
                    || event.data() == null || !event.data().isObject()) {
                throw new IllegalArgumentException("missing required field");
            }
            return event;
        } catch (RuntimeException exception) {
            throw new InvalidEventException("Unreadable event at " + record.topic() + "-" + record.partition()
                    + "@" + record.offset(), exception);
        }
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null || header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
