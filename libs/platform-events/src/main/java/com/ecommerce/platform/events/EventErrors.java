package com.ecommerce.platform.events;

import java.sql.SQLException;
import java.util.Set;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.KafkaUtils;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.transaction.TransactionException;
import org.springframework.util.backoff.ExponentialBackOff;

/**
 * Separa erro de dado de dependência fora do ar. Sem isso, uma queda do banco mandaria para o dead
 * letter topic todos os eventos que chegassem durante ela.
 */
final class EventErrors {

    private static final Logger log = LoggerFactory.getLogger(EventErrors.class);

    /** Banco só para leitura e espera por lock esgotada, que o Spring não classifica. */
    private static final Set<String> AWAY = Set.of("25006", "55P03");

    private EventErrors() {
    }

    static DefaultErrorHandler handler(KafkaOperations<?, ?> kafka, EventProperties properties) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafka, (record, exception) -> {
            log.error("event_dead_letter topic={} partition={} offset={} key={}",
                    record.topic(), record.partition(), record.offset(), record.key(), exception);
            return new TopicPartition(record.topic() + "." + KafkaUtils.getConsumerGroupId() + ".dlt", -1);
        });

        ExponentialBackOffWithMaxRetries dataError = new ExponentialBackOffWithMaxRetries(5);
        dataError.setInitialInterval(properties.retryInterval().toMillis());
        dataError.setMultiplier(2);
        dataError.setMaxInterval(properties.retryInterval().toMillis() * 16);

        ExponentialBackOff dependencyDown = new ExponentialBackOff(properties.retryInterval().toMillis(), 2);
        dependencyDown.setMaxInterval(properties.retryInterval().toMillis() * 30);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, dataError);
        handler.setBackOffFunction((record, exception) -> dependencyFailure(exception) ? dependencyDown : dataError);
        return handler;
    }

    static boolean dependencyFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessResourceFailureException || cause instanceof TransientDataAccessException
                    || cause instanceof RecoverableDataAccessException || cause instanceof TransactionException
                    || cause instanceof SQLException sql && AWAY.contains(String.valueOf(sql.getSQLState()))) {
                return true;
            }
        }
        return false;
    }
}
