package com.ecommerce.platform.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.web.filter.OncePerRequestFilter;

/** Sem as chaves não dá para dizer que o token é inválido. O padrão do contêiner acabaria em 401. */
class TokenKeysUnavailableFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TokenKeysUnavailableFilter.class);

    private final PlatformSecurity security;

    TokenKeysUnavailableFilter(PlatformSecurity security) {
        this.security = security;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (AuthenticationServiceException exception) {
            log.warn("token_keys_unavailable cause={}", exception.getMessage());
            security.write(response, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "Serviço indisponível",
                    "Não foi possível concluir agora. Tente de novo em instantes.");
        }
    }
}
