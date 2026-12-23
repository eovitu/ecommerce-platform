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

CREATE TABLE product_replica (
    product_id uuid PRIMARY KEY,
    name       varchar(255) NOT NULL,
    price      numeric(12, 2) NOT NULL,
    status     varchar(32) NOT NULL,
    image_url  text,
    version    bigint NOT NULL,
    updated_at timestamptz NOT NULL
);

ALTER TABLE stock ADD COLUMN version bigint NOT NULL DEFAULT 0;

-- O catálogo ainda não sabe a disponibilidade do estoque que já existe.
INSERT INTO outbox_event (id, aggregatetype, aggregateid, type, payload)
SELECT id, 'order.stock', product_id::text, 'stock.availability_changed',
       jsonb_build_object(
           'eventId', id,
           'eventType', 'stock.availability_changed',
           'occurredAt', to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
           'aggregateId', product_id,
           'aggregateVersion', version,
           'data', jsonb_build_object('available', total_quantity > reserved_quantity))
FROM (SELECT gen_random_uuid() AS id, product_id, total_quantity, reserved_quantity, version FROM stock) AS existing;
