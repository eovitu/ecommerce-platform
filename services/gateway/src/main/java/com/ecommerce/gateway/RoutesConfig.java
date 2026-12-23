package com.ecommerce.gateway;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.support.RouteMetadataUtils;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;

@Configuration(proxyBeanMethods = false)
class RoutesConfig {

    @Bean
    RouteLocator serviceRoutes(
            RouteLocatorBuilder builder, EdgeProperties properties, Backends backends, Problems problems) {
        RouteLocatorBuilder.Builder routes = builder.routes();
        // Uma instância só: o limite de envios simultâneos é do gateway inteiro.
        RequestBodyFilter body = new RequestBodyFilter(
                properties.body().timeout(), properties.body().uploadTimeout(), problems);
        // Vem antes da rota geral do catalog, só para esperar mais pela resposta.
        routes.route("catalog-upload", route -> route
                .order(-1)
                .method(HttpMethod.POST).and().path(RequestBodyFilter.UPLOAD_PATH)
                .filters(filters -> filters
                        .filter(body)
                        .filter(new ServiceCallFilter(Backend.CATALOG, backends, problems)))
                .metadata(RouteMetadataUtils.RESPONSE_TIMEOUT_ATTR,
                        properties.body().uploadResponseTimeout().toMillis())
                .uri(Backend.CATALOG.url(properties.services())));
        for (Backend backend : Backend.values()) {
            routes.route(backend.id(), route -> route
                    .path(backend.paths().toArray(String[]::new))
                    .filters(filters -> filters
                            .filter(body)
                            .filter(new ServiceCallFilter(backend, backends, problems)))
                    .uri(backend.url(properties.services())));
        }
        return routes.build();
    }
}
