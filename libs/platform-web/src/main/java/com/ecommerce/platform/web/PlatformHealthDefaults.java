package com.ecommerce.platform.web;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Cria o grupo /actuator/health/platform, com os componentes e detalhes que o gateway mostra ao admin.
 * Só os serviços são alcançáveis nele, pela rede interna: o gateway não encaminha /actuator.
 */
public class PlatformHealthDefaults implements EnvironmentPostProcessor {

    private static final String GROUP = "management.endpoint.health.group.platform.";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addLast(new MapPropertySource("platformHealth",
                Map.of(GROUP + "include", "*", GROUP + "show-details", "always")));
    }
}
