package com.ecommerce.identity;

import com.ecommerce.platform.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class AccountService {

    private final UserStore users;
    private final SessionStore sessions;
    private final LoginLimiter limiter;
    private final PasswordHasher passwords;
    private final TransactionTemplate transaction;

    AccountService(UserStore users, SessionStore sessions, LoginLimiter limiter, PasswordHasher passwords,
            PlatformTransactionManager transactionManager) {
        this.users = users;
        this.sessions = sessions;
        this.limiter = limiter;
        this.passwords = passwords;
        this.transaction = Transactions.requiresNew(transactionManager);
    }

    UserResponse profile(UUID userId) {
        return UserResponse.from(require(userId));
    }

    UserResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        users.updateProfile(userId, request.name(), request.phone());
        return profile(userId);
    }

    void changePassword(UUID userId, ChangePasswordRequest request, String clientIp) {
        User user = require(userId);
        List<LoginLimiter.Key> keys = limiter.keys(clientIp, user.email());
        try (var permit = passwords.acquire()) {
            transaction.executeWithoutResult(status -> limiter.rejectIfBlocked(keys));
            boolean matches = passwords.matches(request.currentPassword(), user);
            String newHash = matches ? passwords.hash(request.newPassword()) : null;
            Outcome outcome = transaction.execute(status -> {
                var now = limiter.lock(keys);
                if (matches && users.lock(userId)
                        .filter(current -> current.passwordHash().equals(user.passwordHash()))
                        .isPresent()) {
                    users.updatePassword(userId, newHash);
                    sessions.revokeAll(userId);
                    return new Outcome(true, null);
                }
                return new Outcome(false, limiter.recordFailure(keys, now));
            });
            if (outcome.blocked() != null) {
                throw outcome.blocked();
            }
            if (!outcome.changed()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "WRONG_PASSWORD", "Senha incorreta",
                        "A senha atual está incorreta.");
            }
        }
    }

    private User require(UUID userId) {
        return users.findById(userId).filter(User::active)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Não autenticado",
                        "Entre na sua conta para continuar."));
    }

    private record Outcome(boolean changed, ApiException blocked) {
    }
}
