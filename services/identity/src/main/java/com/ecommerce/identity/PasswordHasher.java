package com.ecommerce.identity;

import com.ecommerce.platform.web.ApiException;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** BCrypt é caro de propósito; o semáforo limita quantas requisições gastam CPU com ele. */
@Component
class PasswordHasher {

    interface Permit extends AutoCloseable {
        @Override
        void close();
    }

    private final PasswordEncoder encoder;
    private final Semaphore permits;
    private final String dummyHash;

    PasswordHasher(PasswordEncoder encoder, IdentityProperties properties) {
        this.encoder = encoder;
        this.permits = new Semaphore(properties.password().maxConcurrent(), true);
        this.dummyHash = encoder.encode(UUID.randomUUID().toString());
    }

    Permit acquire() {
        try {
            if (permits.tryAcquire(2, TimeUnit.SECONDS)) {
                return permits::release;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "LOGIN_BUSY", "Serviço ocupado",
                "Muitos acessos ao mesmo tempo. Tente de novo em instantes.")
                .withHeader(HttpHeaders.RETRY_AFTER, "2");
    }

    String hash(String password) {
        return encoder.encode(password);
    }

    /** Sem conta, compara com um hash qualquer para o tempo de resposta não revelar isso. */
    boolean matches(String password, User user) {
        boolean matches = encoder.matches(password, user == null ? dummyHash : user.passwordHash());
        return user != null && matches;
    }
}
