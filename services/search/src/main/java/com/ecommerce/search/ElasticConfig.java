package com.ecommerce.search;

import co.elastic.clients.transport.rest5_client.low_level.Rest5ClientBuilder;
import java.time.Duration;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.elasticsearch.autoconfigure.Rest5ClientBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class ElasticConfig {

    /**
     * O cliente espera 3 minutos por uma conexão livre e mais 3 pela resposta, e esse segundo limite vale no
     * lugar do socket-timeout do Spring Boot. Com o Elasticsearch travado, a busca inteira pararia.
     */
    @Bean
    Rest5ClientBuilderCustomizer limits(@Value("${spring.elasticsearch.socket-timeout}") Duration answer) {
        return new Rest5ClientBuilderCustomizer() {

            @Override
            public void customize(Rest5ClientBuilder builder) {
            }

            @Override
            public void customize(RequestConfig.Builder requests) {
                requests.setConnectionRequestTimeout(Timeout.ofMilliseconds(500))
                        .setResponseTimeout(Timeout.of(answer));
            }

            @Override
            public void customize(PoolingAsyncClientConnectionManagerBuilder connections) {
                connections.setMaxConnPerRoute(50).setMaxConnTotal(50);
            }
        };
    }
}
