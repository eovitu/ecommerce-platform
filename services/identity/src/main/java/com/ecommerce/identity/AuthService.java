package com.ecommerce.identity;

import com.ecommerce.platform.web.ApiException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class AuthService {

    record SignedIn(TokenResponse body, String refreshToken, Duration cookieLifetime) {
    }

    private final UserStore users;
    private final SessionStore sessions;
    private final LoginLimiter limiter;
    private final PasswordHasher passwords;
    private final TokenIssuer tokens;
    private final RefreshCookie cookie;
    private final TransactionTemplate transaction;
    private final SecureRandom random = new SecureRandom();

    AuthService(UserStore users, SessionStore sessions, LoginLimiter limiter, PasswordHasher passwords,
            TokenIssuer tokens, RefreshCookie cookie, PlatformTransactionManager transactionManager) {
        this.users = users;
        this.sessions = sessions;
        this.limiter = limiter;
        this.passwords = passwords;
        this.tokens = tokens;
        this.cookie = cookie;
        this.transaction = Transactions.requiresNew(transactionManager);
    }

    UserResponse register(RegisterRequest request) {
        String hash;
        try (var permit = passwords.acquire()) {
            hash = passwords.hash(request.password());
        }
        User user = new User(UUID.randomUUID(), request.name(), request.email(), hash, User.Role.USER,
                request.phone(), true);
        try {
            users.insert(user);
        } catch (DuplicateKeyException exception) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_ALREADY_REGISTERED", "E-mail já cadastrado",
                    "Já existe uma conta com este e-mail.");
        }
        return UserResponse.from(user);
    }

    SignedIn login(LoginRequest request, String clientIp) {
        List<LoginLimiter.Key> keys = limiter.keys(clientIp, request.email());
        try (var permit = passwords.acquire()) {
            transaction.executeWithoutResult(status -> limiter.rejectIfBlocked(keys));
            User found = users.findByEmail(request.email()).orElse(null);
            boolean matches = passwords.matches(request.password(), found);
            Attempt attempt = transaction.execute(status -> {
                var now = limiter.lock(keys);
                if (matches) {
                    // A conta pode ter mudado enquanto o BCrypt rodava.
                    User current = users.lock(found.id()).orElse(null);
                    if (current != null && current.active()
                            && current.passwordHash().equals(found.passwordHash())) {
                        return new Attempt(startSession(current), null);
                    }
                }
                return new Attempt(null, limiter.recordFailure(keys, now));
            });
            if (attempt.blocked() != null) {
                throw attempt.blocked();
            }
            if (attempt.signedIn() == null) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Credenciais inválidas",
                        "E-mail ou senha incorretos.");
            }
            return attempt.signedIn();
        }
    }

    SignedIn refresh(String refreshToken) {
        SignedIn result = refreshToken == null ? null : transaction.execute(status -> rotate(refreshToken));
        if (result == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SESSION", "Sessão inválida",
                    "Entre novamente na sua conta.")
                    .withHeader(HttpHeaders.SET_COOKIE, cookie.cleared());
        }
        return result;
    }

    /** Trava o usuário para não correr com um login que esteja criando sessão. */
    void logout(UUID userId) {
        transaction.executeWithoutResult(status -> {
            users.lock(userId);
            sessions.revokeAll(userId);
        });
    }

    /** Devolve null em vez de lançar, para que a revogação por reuso seja confirmada. */
    private SignedIn rotate(String refreshToken) {
        String hash = Sha256.hex(refreshToken);
        var session = sessions.lockByToken(hash).orElse(null);
        if (session == null || !session.usable()) {
            return null;
        }
        var token = sessions.tokenState(hash);
        if (token.reused()) {
            sessions.revoke(session.id());
            return null;
        }
        User user = users.findById(session.userId()).orElse(null);
        if (!token.usable() || user == null || !user.active()) {
            return null;
        }
        if (!token.rotated()) {
            sessions.markRotated(session.id());
        }
        return issue(user, session.id(), Duration.ofSeconds(session.secondsLeft()));
    }

    private SignedIn startSession(User user) {
        UUID sessionId = UUID.randomUUID();
        sessions.create(sessionId, user.id());
        return issue(user, sessionId, Duration.ofSeconds(SessionStore.LIFETIME_SECONDS));
    }

    private SignedIn issue(User user, UUID sessionId, Duration cookieLifetime) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.addToken(sessionId, Sha256.hex(refreshToken));
        TokenResponse body = new TokenResponse(tokens.accessToken(user, sessionId), "Bearer",
                TokenIssuer.ACCESS_TOKEN_LIFETIME.toSeconds(),
                new TokenResponse.SignedInUser(user.id(), user.name(), user.email(), List.of(user.role().name())));
        return new SignedIn(body, refreshToken, cookieLifetime);
    }

    private record Attempt(SignedIn signedIn, ApiException blocked) {
    }
}
