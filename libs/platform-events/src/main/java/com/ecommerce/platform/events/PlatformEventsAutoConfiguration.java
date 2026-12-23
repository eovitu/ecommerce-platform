package com.ecommerce.platform.events;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.JdbcClientAutoConfiguration",
        "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration"})
@EnableConfigurationProperties(EventProperties.class)
@EnableScheduling
public class PlatformEventsAutoConfiguration {

    @Bean
    Outbox outbox(JdbcClient jdbc, JsonMapper json) {
        return new Outbox(jdbc, json);
    }

    @Bean
    EventProcessor eventProcessor(JdbcClient jdbc, TransactionTemplate transaction, JsonMapper json) {
        return new EventProcessor(jdbc, transaction, json);
    }

    @Bean
    CommonErrorHandler eventErrorHandler(KafkaTemplate<?, ?> kafka, EventProperties properties) {
        return EventErrors.handler(kafka, properties);
    }

    @Bean
    EventCleanup eventCleanup(JdbcClient jdbc) {
        return new EventCleanup(jdbc);
    }
}
