package com.ecommerce.platform.events;

import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.kafka.core.KafkaAdmin;

/** Publica em /actuator/health/platform o atraso do Kafka e o estado das dependências. */
@AutoConfiguration(afterName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration")
@ConditionalOnClass(name = "org.springframework.boot.health.contributor.HealthIndicator")
public class PlatformHealthAutoConfiguration {

    @Bean(destroyMethod = "close")
    ConsumerLag consumerLag(ObjectProvider<KafkaAdmin> kafka,
            @Value("${platform.events.monitored-groups:catalog,order,search}") List<String> groups) {
        return new ConsumerLag(() -> kafka.getObject().getConfigurationProperties(), groups, System::nanoTime);
    }

    @Bean
    PlatformHealth platformEventsHealthIndicator(ConsumerLag lag,
            ObjectProvider<PlatformHealth.Dependency> dependencies) {
        return new PlatformHealth(lag, dependencies.orderedStream().toList());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.data.redis.connection.RedisConnectionFactory")
    static class Redis {

        @Bean
        @ConditionalOnBean(RedisConnectionFactory.class)
        PlatformHealth.Dependency redisDependency(RedisConnectionFactory factory) {
            return new PlatformHealth.Dependency("redis", () -> RedisPing.up(factory));
        }
    }
}
