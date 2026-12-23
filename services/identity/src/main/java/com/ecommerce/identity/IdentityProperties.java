package com.ecommerce.identity;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("identity")
public record IdentityProperties(
        @DefaultValue Cookie cookie,
        @DefaultValue Password password,
        @DefaultValue Signing signing,
        @DefaultValue("false") boolean trustedGateway) {

    public record Cookie(@DefaultValue("true") boolean secure) {
    }

    public record Password(@DefaultValue("4") int maxConcurrent) {
    }

    public record Signing(Path privateKeyPath) {
    }
}
