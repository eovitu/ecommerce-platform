package com.ecommerce.gateway;

import java.time.Duration;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.netty.http.client.HttpClient;

@Configuration(proxyBeanMethods = false)
class DnsConfig {

    /**
     * O DNS do Docker diz que o endereço vale por 10 minutos. Quando dois contêineres são recriados,
     * um pode ficar com o IP do outro, e o gateway mandaria a requisição para o serviço errado.
     * Já o nome de um contêiner parado demora 4 s para falhar, daí o limite da consulta.
     */
    static HttpClient shortLivedAddresses(HttpClient client) {
        return client.resolver(dns -> dns
                .cacheMaxTimeToLive(Duration.ofSeconds(5))
                .cacheNegativeTimeToLive(Duration.ofSeconds(1))
                .queryTimeout(Duration.ofMillis(500)));
    }

    @Bean
    HttpClientCustomizer shortLivedAddresses() {
        return DnsConfig::shortLivedAddresses;
    }
}
