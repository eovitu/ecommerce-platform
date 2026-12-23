package com.ecommerce.identity;

import com.ecommerce.platform.web.PlatformJwt;
import com.ecommerce.platform.web.PlatformJwtProperties;
import com.ecommerce.platform.web.PlatformSecurity;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, PlatformSecurity security) {
        return security.build(http, rules -> rules
                .requestMatchers(HttpMethod.POST,
                        "/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh").permitAll()
                .requestMatchers(HttpMethod.GET, "/.well-known/jwks.json").permitAll()
                .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                .anyRequest().authenticated());
    }

    /** Valida com a chave local: buscar o próprio JWKS por HTTP faria o serviço depender de si mesmo. */
    @Bean
    JwtDecoder jwtDecoder(SigningKey key, PlatformJwtProperties properties) {
        return PlatformJwt.decoder(new ImmutableJWKSet<>(new JWKSet(key.publicJwk())), properties);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
