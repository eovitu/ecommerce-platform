package com.ecommerce.search;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Leva as mudanças do banco ao Elasticsearch e refaz o índice quando pedido ou quando ele não existe.
 *
 * <p>Só uma instância trabalha por vez, e tudo que grava no índice passa por aqui. Por isso a troca do alias
 * não disputa com nenhuma gravação.
 */
@Component
class Indexer {

    private static final int BATCH = 500;
    private static final Duration LOOK_FOR_THE_INDEX = Duration.ofSeconds(10);
    private static final Logger log = LoggerFactory.getLogger(Indexer.class);

    private final ProductStore products;
    private final ProductIndex index;
    private final Reindex reindex;
    private final JdbcClient db;
    private final TransactionTemplate transaction;
    private final boolean enabled;
    /** Quando o índice não pode ser criado, insistir a cada passo só encheria o log. */
    private long createAgainAt = System.nanoTime();
    private long lookedAt = System.nanoTime() - LOOK_FOR_THE_INDEX.toNanos();
    private boolean failing;

    Indexer(ProductStore products, ProductIndex index, Reindex reindex, JdbcClient db,
            TransactionTemplate transaction, @Value("${search.indexing.enabled}") boolean enabled) {
        this.products = products;
        this.index = index;
        this.reindex = reindex;
        this.db = db;
        this.transaction = transaction;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelay = 200)
    void run() throws InterruptedException {
        if (!enabled) {
            return;
        }
        try {
            while (step() && !Thread.currentThread().isInterrupted()) {
                // Segue até não haver o que fazer.
            }
            if (failing) {
                failing = false;
                log.info("indexing_back");
            }
        } catch (RuntimeException away) {
            if (!failing) {
                failing = true;
                log.warn("indexing_waiting", away);
            }
            Thread.sleep(1000);
        }
    }

    /** Falso quando não havia trabalho. Se algo falhar, nada foi marcado como feito e o próximo passo repete. */
    synchronized boolean step() {
        return Boolean.TRUE.equals(transaction.execute(status -> {
            if (!db.sql("SELECT pg_try_advisory_xact_lock(20261222)").query(Boolean.class).single()) {
                return false;
            }
            Reindex.Run run = reindex.running().orElse(null);
            List<ProductStore.Row> pending = products.pending(BATCH);
            if (run == null && pending.isEmpty()
                    && System.nanoTime() - lookedAt < LOOK_FOR_THE_INDEX.toNanos()) {
                return false;
            }
            String live = index.live().orElse(null);
            lookedAt = System.nanoTime();
            if (run == null && live == null) {
                if (System.nanoTime() - createAgainAt < 0) {
                    return false;
                }
                log.info("index_missing starting a full reindex");
                reindex.start();
                run = reindex.running().orElseThrow();
            }
            if (run != null && !index.exists(run.index())) {
                if (run.lastId() != null) {
                    return fail(run, live, "index disappeared");
                }
                try {
                    index.create(run.index());
                } catch (IllegalStateException refused) {
                    return fail(run, live, refused.getMessage());
                }
            }
            if (!pending.isEmpty()) {
                List<String> targets = Stream.of(live, run == null ? null : run.index())
                        .filter(name -> name != null).distinct().toList();
                products.markIndexed(pending, reported(index.write(pending, targets)));
            }
            if (run != null) {
                try {
                    copy(run, live);
                } catch (IllegalStateException refused) {
                    return fail(run, live, refused.getMessage());
                }
            }
            return run != null || !pending.isEmpty();
        }));
    }

    private void copy(Reindex.Run run, String live) {
        List<ProductStore.Row> page = products.after(run.lastId(), BATCH);
        if (!page.isEmpty()) {
            products.markCopied(page, reported(index.write(page, List.of(run.index()))));
            reindex.advance(run, page.getLast().id(), page.size());
            return;
        }
        ProductStore.Totals totals = products.totals();
        long found = index.count(run.index());
        // Um produto pendente pode estar de um lado e ainda não do outro.
        if (Math.abs(totals.expected() - found) > totals.pending()) {
            fail(run, live, "expected " + totals.expected() + " documents, found " + found);
            return;
        }
        index.publish(run.index(), live);
        reindex.finish(run, "DONE");
        log.info("reindex_done index={} documents={}", run.index(), found);
    }

    /** O índice no ar continua valendo, e as mudanças voltam a ir só para ele. */
    private boolean fail(Reindex.Run run, String live, String cause) {
        log.error("reindex_failed index={} cause={}", run.index(), cause);
        if (!run.index().equals(live)) {
            index.delete(run.index());
        }
        reindex.finish(run, "FAILED");
        if (live != null) {
            return true;
        }
        createAgainAt = System.nanoTime() + LOOK_FOR_THE_INDEX.toNanos();
        return false;
    }

    private static Map<UUID, String> reported(Map<UUID, String> rejected) {
        rejected.forEach((id, reason) -> log.error("document_rejected product={} cause={}", id, reason));
        return rejected;
    }
}
