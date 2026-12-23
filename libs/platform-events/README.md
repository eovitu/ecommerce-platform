# platform-events

Infraestrutura de eventos: gravação no outbox, consumo sem repetição, novas tentativas e dead letter topic. Não conhece nenhuma regra de negócio.

Cada serviço cria as próprias tabelas na migration:

```sql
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
```

Configuração do consumidor no serviço: `spring.kafka.consumer.group-id`, `auto-offset-reset: earliest` e `enable-auto-commit: false`.

## Saúde interna

`/actuator/health/platform` traz as dependências do serviço e o atraso dos grupos `catalog`, `order` e `search`, medido no broker no máximo a cada 10 s. O gateway lê essa rota pela rede interna e mostra o resultado em `GET /api/v1/admin/status`. Com o Kafka fora, o atraso vem ausente. A lista de grupos muda com `platform.events.monitored-groups`.
