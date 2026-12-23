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

-- Sem chave estrangeira: o evento de estoque pode chegar para um produto que o catálogo não conhece.
CREATE TABLE product_availability (
    product_id uuid PRIMARY KEY,
    available  boolean NOT NULL,
    version    bigint  NOT NULL
);

-- Um evento para cada produto que já existia, no mesmo formato dos que o serviço grava.
WITH existing AS (
    SELECT gen_random_uuid() AS event_id,
           CASE status WHEN 'ARCHIVED' THEN 'product.archived' ELSE 'product.upserted' END AS event_type,
           product.*
    FROM product
)
INSERT INTO outbox_event (id, aggregatetype, aggregateid, type, payload)
SELECT p.event_id, 'catalog.product', p.id::text, p.event_type,
       jsonb_build_object(
           'eventId', p.event_id,
           'eventType', p.event_type,
           'occurredAt', to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'),
           'aggregateId', p.id,
           'aggregateVersion', p.version,
           'data', jsonb_build_object(
               'name', p.name,
               'description', p.description,
               'price', p.price::text,
               'status', p.status,
               'categories', (SELECT coalesce(
                       jsonb_agg(jsonb_build_object('id', c.id, 'name', c.name) ORDER BY lower(c.name), c.id), '[]')
                   FROM product_category pc JOIN category c ON c.id = pc.category_id
                   WHERE pc.product_id = p.id),
               'images', (SELECT coalesce(
                       jsonb_agg(jsonb_build_object('url', i.url, 'alt', i.alt) ORDER BY i.position), '[]')
                   FROM product_image i WHERE i.product_id = p.id),
               'createdAt', to_char(p.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')))
FROM existing p;
