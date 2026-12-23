package com.ecommerce.platform.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;

class PlatformHealthTest {

    private static final Instant AT = Instant.parse("2026-12-22T12:00:00Z");

    private final ConsumerLag lag = mock(ConsumerLag.class);

    @Test
    void publishesDependenciesAndLagWithoutEverChangingTheServiceStatus() {
        when(lag.report()).thenReturn(new ConsumerLag.Report(AT, true,
                List.of(new ConsumerLag.Entry("order", "products", 3))));

        Health health = new PlatformHealth(lag, List.of(new PlatformHealth.Dependency("redis", () -> false))).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("computedAt", AT.toString())
                .containsEntry("dependencies", Map.of("kafka", "UP", "redis", "DOWN"))
                .containsEntry("lag", List.of(new ConsumerLag.Entry("order", "products", 3)));
    }

    @Test
    void kafkaOutHasNoLag() {
        when(lag.report()).thenReturn(new ConsumerLag.Report(AT, false, null));

        Health health = new PlatformHealth(lag, List.of()).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("dependencies", Map.of("kafka", "DOWN"))
                .doesNotContainKey("lag");
    }

    @Test
    void startsWithOrWithoutRedis() {
        ApplicationContextRunner context = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PlatformHealthAutoConfiguration.class));

        context.withClassLoader(new FilteredClassLoader(RedisConnectionFactory.class))
                .run(application -> assertThat(application).hasSingleBean(PlatformHealth.class)
                        .doesNotHaveBean(PlatformHealth.Dependency.class));
        context.run(application -> assertThat(application).doesNotHaveBean(PlatformHealth.Dependency.class));
        context.withBean(RedisConnectionFactory.class, () -> mock(RedisConnectionFactory.class))
                .run(application -> assertThat(application).hasSingleBean(PlatformHealth.Dependency.class));
    }

    @Test
    void redisThatAnswersEvenRefusingTheCommandIsUp() {
        RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
        RedisConnection connection = mock(RedisConnection.class);
        when(factory.getConnection()).thenReturn(connection);
        when(connection.ping()).thenReturn("PONG");
        assertThat(RedisPing.up(factory)).isTrue();

        // O usuário de cada serviço não pode executar PING.
        when(connection.ping()).thenThrow(new RedisSystemException("Error in execution",
                new IllegalStateException("NOPERM this user has no permissions to run the 'ping' command")));
        assertThat(RedisPing.up(factory)).isTrue();

        when(factory.getConnection()).thenThrow(new RedisConnectionFailureException("Unable to connect"));
        assertThat(RedisPing.up(factory)).isFalse();
    }
}
