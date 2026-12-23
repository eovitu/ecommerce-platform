package com.ecommerce.gateway;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Swagger UI com o contrato de cada serviço, buscado nele. Só para uso local, e desligado por padrão.
 * Não usa o springdoc, que geraria um contrato do próprio gateway.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "gateway.swagger.enabled", havingValue = "true")
class SwaggerConfig {

    private static final String WEBJAR = "META-INF/resources/webjars/swagger-ui/5.36.0/";
    private static final List<String> FILES =
            List.of("swagger-ui.css", "swagger-ui-bundle.js", "swagger-ui-standalone-preset.js");
    static final List<String> PATHS = Stream.of(
                    Stream.of("/swagger-ui.html", "/swagger-ui/init.js"),
                    FILES.stream().map(file -> "/swagger-ui/" + file),
                    Arrays.stream(Backend.values()).map(backend -> "/v3/api-docs/" + backend.id()))
            .flatMap(paths -> paths)
            .toList();

    private static final String PAGE = """
            <!doctype html>
            <html lang="pt-BR">
            <head>
              <meta charset="utf-8">
              <title>API</title>
              <link rel="stylesheet" href="/swagger-ui/swagger-ui.css">
            </head>
            <body>
              <div id="swagger-ui"></div>
              <script src="/swagger-ui/swagger-ui-bundle.js"></script>
              <script src="/swagger-ui/swagger-ui-standalone-preset.js"></script>
              <script src="/swagger-ui/init.js"></script>
            </body>
            </html>
            """;

    @Bean
    RouterFunction<ServerResponse> swagger(EdgeProperties properties, JsonMapper json) {
        HttpClient client = DnsConfig.shortLivedAddresses(HttpClient.create());
        String urls = Arrays.stream(Backend.values())
                .map(backend -> "{url: '/v3/api-docs/%1$s', name: '%1$s'}".formatted(backend.id()))
                .collect(Collectors.joining(", "));
        String init = "SwaggerUIBundle({dom_id: '#swagger-ui', urls: [" + urls + "], "
                + "presets: [SwaggerUIBundle.presets.apis, SwaggerUIStandalonePreset], "
                + "layout: 'StandaloneLayout', validatorUrl: null});\n";

        RouterFunctions.Builder routes = RouterFunctions.route()
                .GET("/swagger-ui.html", request -> ServerResponse.ok()
                        .contentType(MediaType.parseMediaType("text/html;charset=UTF-8")).bodyValue(PAGE))
                .GET("/swagger-ui/init.js", request -> ServerResponse.ok()
                        .contentType(MediaType.parseMediaType("text/javascript;charset=UTF-8")).bodyValue(init));
        for (String file : FILES) {
            MediaType type = MediaType.parseMediaType(file.endsWith(".css") ? "text/css" : "text/javascript");
            routes.GET("/swagger-ui/" + file, request -> ServerResponse.ok()
                    .contentType(type).bodyValue(new ClassPathResource(WEBJAR + file)));
        }
        for (Backend backend : Backend.values()) {
            URI url = URI.create(backend.url(properties.services()) + "/v3/api-docs");
            routes.GET("/v3/api-docs/" + backend.id(), request -> contract(client, url, json));
        }
        return routes.build();
    }

    private static Mono<ServerResponse> contract(HttpClient client, URI url, JsonMapper json) {
        return client.get().uri(url)
                .responseSingle((response, body) -> response.status().code() == 200
                        ? body.asByteArray() : Mono.empty())
                .timeout(Duration.ofSeconds(5))
                .map(body -> {
                    ObjectNode contract = (ObjectNode) json.readTree(body);
                    // O serviço se anuncia pelo endereço interno; o navegador só alcança o gateway.
                    contract.putArray("servers").addObject().put("url", "/");
                    return json.writeValueAsString(contract);
                })
                .flatMap(contract -> ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).bodyValue(contract))
                .onErrorResume(failure -> Mono.empty())
                .switchIfEmpty(ServerResponse.status(HttpStatus.SERVICE_UNAVAILABLE).build());
    }
}
