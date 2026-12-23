package com.ecommerce.platform.events;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;

public class EventCleanup {

    private final JdbcClient jdbc;

    public EventCleanup(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * O Kafka apaga por segmento, de um dia: uma mensagem vive até 8 dias. Os ids ficam mais que isso, senão uma
     * releitura repetiria o efeito. Nos tópicos compactados, que não expiram, quem protege é a versão.
     */
    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT1H")
    public void run() {
        // Quem só consome eventos não tem outbox.
        if (jdbc.sql("SELECT to_regclass('outbox_event') IS NOT NULL").query(Boolean.class).single()) {
            jdbc.sql("DELETE FROM outbox_event WHERE created_at < now() - interval '3 days'").update();
        }
        jdbc.sql("DELETE FROM processed_event WHERE processed_at < now() - interval '10 days'").update();
    }
}
