package com.ecommerce.platform.events;

import java.time.Instant;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Grava o evento na transação de negócio. Quem publica no Kafka é o Debezium, lendo o WAL. */
public class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String aggregateType, String aggregateId, String eventType, long aggregateVersion,
            Object data) {
        Event event = new Event(UUID.randomUUID(), eventType, Instant.now(), aggregateId, aggregateVersion,
                json.valueToTree(data));
        jdbc.sql("""
                INSERT INTO outbox_event
                    (id, aggregatetype, aggregateid, type, payload, traceparent, correlation_id, created_at)
                VALUES (:id, :aggregateType, :aggregateId, :type, CAST(:payload AS jsonb), :traceparent,
                        :correlationId, clock_timestamp())
                """)
                .param("id", event.eventId())
                .param("aggregateType", aggregateType)
                .param("aggregateId", aggregateId)
                .param("type", eventType)
                .param("payload", json.writeValueAsString(event))
                .param("traceparent", MDC.get("traceparent"))
                .param("correlationId", MDC.get("correlationId"))
                .update();
    }
}
