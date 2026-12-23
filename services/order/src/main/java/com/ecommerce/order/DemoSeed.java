package com.ecommerce.order;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name = "orders.seed-demo", havingValue = "true")
public class DemoSeed implements ApplicationRunner {

    private static final List<String> SLUGS = List.of("fone-grafite", "mouse-sem-fio", "fone-salvia",
            "caixa-de-som-bluetooth", "teclado-areia", "fones-sem-fio-creme", "microfone-estudio",
            "teclado-edicao-limitada", "teclado-mecanico", "caixa-seixo", "luminaria-de-mesa", "fone-prata",
            "microfone-usb", "fones-sem-fio-preto", "cabo-trancado");

    private final JdbcClient db;
    private final TransactionTemplate transaction;

    private final StockEvents events;

    public DemoSeed(JdbcClient db, TransactionTemplate transaction, StockEvents events) {
        this.db = db;
        this.transaction = transaction;
        this.events = events;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedStock();
        seedHistory();
    }

    private void seedHistory() {
        transaction.executeWithoutResult(tx -> {
            // Duas instâncias subindo juntas não podem passar as duas pela conferência de tabela vazia.
            db.sql("SELECT pg_advisory_xact_lock(hashtextextended('demo-history', 0))").query(rs -> { });
            if (!db.sql("SELECT EXISTS (SELECT 1 FROM orders)").query(Boolean.class).single()) {
                DemoHistory.create(db);
            }
        });
    }

    private void seedStock() {
        transaction.executeWithoutResult(tx -> {
            if (db.sql("SELECT count(*) FROM stock").query(Integer.class).single() > 0) {
                return;
            }
            for (String slug : SLUGS) {
                int quantity = switch (slug) {
                    case "teclado-edicao-limitada" -> 1;
                    case "luminaria-de-mesa" -> 0;
                    default -> 100;
                };
                UUID id = UUID.nameUUIDFromBytes(("product:" + slug).getBytes(StandardCharsets.UTF_8));
                int inserted = db.sql(
                        "INSERT INTO stock (product_id, total_quantity) VALUES (:id, :quantity) ON CONFLICT DO NOTHING")
                        .param("id", id).param("quantity", quantity).update();
                if (inserted == 1) {
                    events.availabilityChanged(id, 0, quantity > 0);
                }
            }
        });
    }
}
