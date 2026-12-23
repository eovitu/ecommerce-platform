CREATE TABLE processed_event (
    event_id     uuid PRIMARY KEY,
    processed_at timestamptz NOT NULL
);
CREATE INDEX idx_processed_event_processed ON processed_event (processed_at);

-- Tudo o que o índice precisa saber de cada produto. O índice pode ser refeito daqui a qualquer momento.
-- Estoque e vendas podem chegar antes do produto: até lá, data é nulo e nada vai para o índice.
CREATE TABLE product (
    id               uuid PRIMARY KEY,
    version          bigint  NOT NULL DEFAULT -1,
    data             jsonb,
    available        boolean NOT NULL DEFAULT false,
    stock_version    bigint  NOT NULL DEFAULT -1,
    sold             bigint  NOT NULL DEFAULT 0 CHECK (sold >= 0),
    revision         bigint  NOT NULL,
    indexed_revision bigint  NOT NULL DEFAULT 0,
    index_error      text
);
CREATE INDEX idx_product_pending ON product (revision) WHERE revision <> indexed_revision AND data IS NOT NULL;

-- Sempre cresce, mesmo que este banco seja recriado e o índice antigo continue existindo.
CREATE FUNCTION next_revision(current bigint) RETURNS bigint LANGUAGE sql VOLATILE AS
$$ SELECT greatest(current + 1, (extract(epoch FROM clock_timestamp()) * 1000)::bigint) $$;

CREATE TABLE reindex (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    index_name  varchar(60) NOT NULL UNIQUE,
    status      varchar(10) NOT NULL DEFAULT 'RUNNING' CHECK (status IN ('RUNNING', 'DONE', 'FAILED')),
    last_id     uuid,
    copied      bigint NOT NULL DEFAULT 0,
    started_at  timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz
);
CREATE UNIQUE INDEX idx_reindex_one_running ON reindex (status) WHERE status = 'RUNNING';
