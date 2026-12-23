package com.ecommerce.identity;

import java.util.function.IntSupplier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class ExpiredDataCleanup {

    /** Cada lote é uma transação: nenhuma trava muitas linhas nem cresce com o acúmulo. */
    static final int BATCH_SIZE = 500;

    private final LoginAttemptStore attempts;
    private final SessionStore sessions;

    ExpiredDataCleanup(LoginAttemptStore attempts, SessionStore sessions) {
        this.attempts = attempts;
        this.sessions = sessions;
    }

    @Scheduled(initialDelayString = "${identity.cleanup.initial-delay:PT1M}",
            fixedDelayString = "${identity.cleanup.delay:PT1M}")
    void run() {
        drain(attempts::cleanup);
        // Os tokens antes, para o cascade de um lote de sessões não levar milhares de uma vez.
        drain(sessions::deleteExpiredTokens);
        drain(sessions::deleteExpired);
    }

    private static void drain(IntSupplier batch) {
        int deleted;
        do {
            deleted = batch.getAsInt();
        } while (deleted == BATCH_SIZE);
    }
}
