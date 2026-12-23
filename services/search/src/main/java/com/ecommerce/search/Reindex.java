package com.ecommerce.search;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Andamento das reindexações. Fica no banco para outra instância continuar de onde esta parou. */
@Repository
class Reindex {

    record Run(long id, String index, String status, UUID lastId, long copied, Instant startedAt, Instant finishedAt) {
    }

    private final JdbcClient db;

    Reindex(JdbcClient db) {
        this.db = db;
    }

    Optional<Run> running() {
        return one("WHERE status = 'RUNNING'");
    }

    Optional<Run> latest() {
        return one("ORDER BY id DESC LIMIT 1");
    }

    /** Falso se já havia uma em andamento. */
    boolean start() {
        return db.sql("INSERT INTO reindex (index_name) VALUES (:name) ON CONFLICT DO NOTHING")
                .param("name", ProductIndex.ALIAS + "-" + System.currentTimeMillis()).update() == 1;
    }

    void advance(Run run, UUID lastId, int copied) {
        db.sql("UPDATE reindex SET last_id = :last, copied = copied + :copied WHERE id = :id")
                .param("last", lastId).param("copied", copied).param("id", run.id()).update();
    }

    void finish(Run run, String status) {
        db.sql("UPDATE reindex SET status = :status, finished_at = clock_timestamp() WHERE id = :id")
                .param("status", status).param("id", run.id()).update();
    }

    private Optional<Run> one(String condition) {
        return db.sql("SELECT * FROM reindex " + condition).query((row, n) -> new Run(row.getLong("id"),
                row.getString("index_name"), row.getString("status"), row.getObject("last_id", UUID.class),
                row.getLong("copied"), row.getObject("started_at", OffsetDateTime.class).toInstant(),
                Optional.ofNullable(row.getObject("finished_at", OffsetDateTime.class))
                        .map(OffsetDateTime::toInstant).orElse(null))).optional();
    }
}
