package com.ecommerce.gateway;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.jwk.source.RateLimitReachedException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.savedrequest.NoOpServerRequestCache;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Configuration(proxyBeanMethods = false)
@EnableWebFluxSecurity
class SecurityConfig {

    private static final Duration KEYS_USABLE_WHILE_IDENTITY_IS_DOWN = Duration.ofHours(4);

    @Bean
    SecurityWebFilterChain security(ServerHttpSecurity http, Problems problems) {
        ServerAuthenticationEntryPoint unauthorized = (exchange, failure) -> {
            exchange.getResponse().getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
            return problems.write(exchange, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED",
                    "Não autenticado", "Entre para continuar.");
        };
        ServerAccessDeniedHandler forbidden = (exchange, failure) -> problems.write(exchange,
                HttpStatus.FORBIDDEN, "FORBIDDEN", "Acesso negado", "Você não tem permissão para esta ação.");
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);

        String[] publicReads = {"/api/v1/products/**", "/api/v1/categories/**", "/api/v1/stock/**",
                "/api/v1/search/**", "/api/v1/media/**", "/api/v1/reviews/**", "/api/v1/status"};
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .requestCache(cache -> cache.requestCache(NoOpServerRequestCache.getInstance()))
                .authorizeExchange(rules -> rules
                        .pathMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .pathMatchers(HttpMethod.GET, publicReads).permitAll()
                        .pathMatchers(HttpMethod.HEAD, publicReads).permitAll()
                        .pathMatchers(HttpMethod.POST,
                                "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                        // Desligado, o PathGuardWebFilter responde 404 antes daqui.
                        .pathMatchers(HttpMethod.GET, SwaggerConfig.PATHS.toArray(String[]::new)).permitAll()
                        // Alcançável só na porta de gestão: na outra, o PathGuardWebFilter já respondeu 404.
                        .pathMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .anyExchange().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                new ReactiveJwtAuthenticationConverterAdapter(converter))))
                .build();
    }

    /** Mesmas regras de token que platform-web aplica nos serviços. */
    @Bean
    ReactiveJwtDecoder jwtDecoder(
            @Value("${platform.jwt.jwk-set-uri}") String jwkSetUri,
            @Value("${platform.jwt.issuer}") String issuer,
            @Value("${platform.jwt.audience}") String audience,
            @Value("${gateway.jwks-cache-ttl}") Duration cacheTtl) throws MalformedURLException {
        JWKSource<SecurityContext> keys = JWKSourceBuilder.create(URI.create(jwkSetUri).toURL())
                // Os outros três prazos são os padrões do Nimbus, encolhidos quando o TTL não os comporta.
                .cache(cacheTtl.toMillis(), atMost(Duration.ofSeconds(15), cacheTtl.dividedBy(4)))
                .refreshAheadCache(atMost(Duration.ofSeconds(30), cacheTtl.dividedBy(4)), false)
                .rateLimited(atMost(Duration.ofSeconds(30), cacheTtl.dividedBy(2)))
                .retrying(true)
                .outageTolerant(KEYS_USABLE_WHILE_IDENTITY_IS_DOWN.toMillis())
                .build();
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, refusingUnknownKeys(keys)));
        // Os validadores do Spring abaixo cuidam das claims.
        processor.setJWTClaimsSetVerifier((claims, context) -> { });
        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<Jwt>(
                new JwtTimestampValidator(Duration.ofSeconds(5)),
                new JwtClaimValidator<>(JwtClaimNames.EXP, exp -> exp != null),
                new JwtIssuerValidator(issuer),
                new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
                        claim -> claim != null && claim.contains(audience))));
        // Buscar o JWKS bloqueia, por isso fora das threads do Netty.
        return token -> Mono.fromCallable(() -> decoder.decode(token)).subscribeOn(Schedulers.boundedElastic());
    }

    private static long atMost(Duration limit, Duration value) {
        return Math.min(limit.toMillis(), value.toMillis());
    }

    /**
     * A busca de chaves tem limite, e um kid inventado a cada requisição o esgota. Com chaves em cache, o kid
     * é desconhecido e o token é recusado; sem nenhuma chave, a falha segue adiante e vira 503.
     */
    private static JWKSource<SecurityContext> refusingUnknownKeys(JWKSource<SecurityContext> keys) {
        JWKSelector any = new JWKSelector(new JWKMatcher.Builder().build());
        return (selector, context) -> {
            try {
                return keys.get(selector, context);
            } catch (RateLimitReachedException limited) {
                keys.get(any, context);
                return List.of();
            }
        };
    }
}
