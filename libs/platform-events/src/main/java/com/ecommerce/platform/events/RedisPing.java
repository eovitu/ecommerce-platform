package com.ecommerce.platform.events;

import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

final class RedisPing {

    private RedisPing() {
    }

    static boolean up(RedisConnectionFactory factory) {
        try {
            RedisConnection connection = factory.getConnection();
            try {
                connection.ping();
                return true;
            } finally {
                connection.close();
            }
        } catch (RuntimeException failure) {
            // Recusar o comando por falta de permissão também é uma resposta.
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (String.valueOf(cause.getMessage()).startsWith("NOPERM")) {
                    return true;
                }
            }
            return false;
        }
    }
}
