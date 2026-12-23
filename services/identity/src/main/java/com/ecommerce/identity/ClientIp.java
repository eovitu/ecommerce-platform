package com.ecommerce.identity;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
class ClientIp {

    private final boolean trustedGateway;

    ClientIp(IdentityProperties properties) {
        this.trustedGateway = properties.trustedGateway();
    }

    String of(HttpServletRequest request) {
        String fromGateway = trustedGateway ? request.getHeader("X-Client-Ip") : null;
        return fromGateway == null || fromGateway.isBlank() ? request.getRemoteAddr() : fromGateway;
    }
}
