package com.ecommerce.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class PlatformHealthDefaultsTest {

    private static final String GROUP = "management.endpoint.health.group.platform.";

    private final StandardEnvironment environment = new StandardEnvironment();

    @Test
    void definesTheGroupThatTheGatewayReads() {
        new PlatformHealthDefaults().postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty(GROUP + "include")).isEqualTo("*");
        assertThat(environment.getProperty(GROUP + "show-details")).isEqualTo("always");
    }

    @Test
    void theServiceConfigurationWins() {
        environment.getPropertySources().addFirst(
                new MapPropertySource("service", Map.of(GROUP + "include", "db")));

        new PlatformHealthDefaults().postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty(GROUP + "include")).isEqualTo("db");
    }
}
