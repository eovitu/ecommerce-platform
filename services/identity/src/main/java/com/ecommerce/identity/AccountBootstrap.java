package com.ecommerce.identity;

import jakarta.validation.Validator;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Cria o primeiro ADMIN e a conta de demonstração. Uma conta existente nunca é promovida nem alterada. */
@Component
class AccountBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AccountBootstrap.class);

    private final UserStore users;
    private final PasswordHasher passwords;
    private final Validator validator;
    private final String adminEmail;
    private final String adminPassword;
    private final String demoEmail;
    private final String demoPassword;

    AccountBootstrap(UserStore users, PasswordHasher passwords, Validator validator,
            @Value("${ADMIN_EMAIL:}") String adminEmail,
            @Value("${ADMIN_PASSWORD:}") String adminPassword,
            @Value("${DEMO_USER_EMAIL:}") String demoEmail,
            @Value("${DEMO_USER_PASSWORD:}") String demoPassword) {
        this.users = users;
        this.passwords = passwords;
        this.validator = validator;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.demoEmail = demoEmail;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (configured("ADMIN", adminEmail, adminPassword) && !users.adminExists()) {
            create("ADMIN", "Administrador", adminEmail, adminPassword, User.Role.ADMIN);
        }
        if (configured("DEMO_USER", demoEmail, demoPassword)) {
            create("DEMO_USER", "Cliente Demonstração", demoEmail, demoPassword, User.Role.USER);
        }
    }

    private boolean configured(String prefix, String email, String password) {
        if (email.isBlank() != password.isBlank()) {
            log.warn("Conta não criada: defina {}_EMAIL e {}_PASSWORD juntos", prefix, prefix);
        }
        return !email.isBlank() && !password.isBlank();
    }

    private void create(String prefix, String name, String email, String password, User.Role role) {
        RegisterRequest request = new RegisterRequest(name, email, password, null);
        if (users.findByEmail(request.email()).isPresent()) {
            if (role == User.Role.ADMIN) {
                log.warn("ADMIN não criado: ADMIN_EMAIL já pertence a uma conta comum, que não foi alterada. "
                        + "Use outro e-mail");
            }
            return;
        }
        var violations = validator.validate(request);
        if (!violations.isEmpty()) {
            String problems = violations.stream()
                    .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            throw new IllegalStateException(prefix + "_EMAIL ou " + prefix + "_PASSWORD inválido. " + problems);
        }
        users.insert(new User(UUID.randomUUID(), name, request.email(), passwords.hash(password), role, null, true));
        log.info("Conta {} criada", role);
    }
}
