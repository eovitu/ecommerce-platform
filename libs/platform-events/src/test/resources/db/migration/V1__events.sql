CREATE TABLE outbox_event (
    id             uuid PRIMARY KEY,
    aggregatetype  varchar(255) NOT NULL,
    aggregateid    varchar(255) NOT NULL,
    type           varchar(255) NOT NULL,
    payload        jsonb NOT NULL,
    traceparent    varchar(55),
    correlation_id varchar(64),
    created_at     timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX idx_outbox_event_created ON outbox_event (created_at);

CREATE TABLE processed_event (
    event_id     uuid PRIMARY KEY,
    processed_at timestamptz NOT NULL
);
CREATE INDEX idx_processed_event_processed ON processed_event (processed_at);

-- Só inserções: a limpeza da tabela não chega ao Debezium.
CREATE PUBLICATION outbox FOR TABLE outbox_event WITH (publish = 'insert');

-- O papel só existe no Compose, criado antes do serviço subir.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'debezium') THEN
        GRANT SELECT ON outbox_event TO debezium;
    END IF;
END
$$;

CREATE TABLE effect (aggregate_id varchar(64) NOT NULL);
