package com.ecommerce.platform.redis;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.resource.Delay;
import java.time.Duration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.ClientResourcesBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;

@AutoConfiguration(beforeName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration")
public class PlatformRedisAutoConfiguration {

    @Bean
    RedisGuard redisGuard() {
        return new RedisGuard();
    }

    @Bean
    LettuceClientConfigurationBuilderCustomizer shortRedisTimeout() {
        return client -> client.commandTimeout(Duration.ofMillis(200));
    }

    /** Sem conexão, o padrão do Lettuce guarda os comandos numa fila até ela voltar. */
    @Bean
    LettuceClientOptionsBuilderCustomizer failFast() {
        return options -> options
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .socketOptions(SocketOptions.builder().connectTimeout(Duration.ofMillis(500)).build());
    }

    /** O padrão espera cada vez mais, até 30 s, e o Redis já estaria de volta há muito tempo. */
    @Bean
    ClientResourcesBuilderCustomizer steadyReconnect() {
        return resources -> resources.reconnectDelay(Delay.constant(Duration.ofSeconds(1)));
    }
}
