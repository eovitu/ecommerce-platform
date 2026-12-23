CREATE TABLE stock (
    product_id        uuid PRIMARY KEY,
    total_quantity    integer NOT NULL,
    reserved_quantity integer NOT NULL DEFAULT 0,
    CONSTRAINT chk_stock_total_non_negative CHECK (total_quantity >= 0),
    CONSTRAINT chk_stock_reserved_non_negative CHECK (reserved_quantity >= 0),
    CONSTRAINT chk_stock_reserved_within_total CHECK (reserved_quantity <= total_quantity)
);

CREATE TABLE orders (
    id            uuid PRIMARY KEY,
    user_id       uuid NOT NULL,
    customer_name varchar(255) NOT NULL,
    status        varchar(32) NOT NULL,
    total         numeric(19, 2) NOT NULL,
    expires_at    timestamptz NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now(),
    version       bigint NOT NULL DEFAULT 0,
    CONSTRAINT chk_order_status CHECK (status IN (
        'AGUARDANDO_PAGAMENTO', 'PAGO', 'ENVIADO', 'ENTREGUE', 'CANCELADO',
        'RECONCILIACAO_PENDENTE', 'REEMBOLSADO'))
);

CREATE INDEX idx_orders_user ON orders (user_id, created_at DESC, id DESC);
CREATE INDEX idx_orders_created ON orders (created_at DESC, id DESC);
CREATE INDEX idx_orders_awaiting_expiry ON orders (expires_at, id) WHERE status = 'AGUARDANDO_PAGAMENTO';

CREATE TABLE order_item (
    order_id     uuid NOT NULL REFERENCES orders (id),
    product_id   uuid NOT NULL,
    product_name varchar(255) NOT NULL,
    image_url    text,
    unit_price   numeric(12, 2) NOT NULL CHECK (unit_price >= 0),
    quantity     integer NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (order_id, product_id)
);

CREATE TABLE payment (
    order_id   uuid PRIMARY KEY REFERENCES orders (id),
    status     varchar(32) NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT chk_payment_status CHECK (status IN (
        'PENDENTE', 'CONFIRMADO', 'CANCELADO', 'RECONCILIACAO_PENDENTE', 'REEMBOLSADO'))
);

CREATE TABLE payment_attempt (
    id            uuid PRIMARY KEY,
    order_id      uuid NOT NULL REFERENCES orders (id),
    method        varchar(32) NOT NULL CHECK (method IN ('PIX_SIMULADO')),
    scenario      varchar(16) NOT NULL CHECK (scenario IN ('APROVAR', 'RECUSAR', 'ATRASAR')),
    status        varchar(16) NOT NULL CHECK (status IN ('PENDENTE', 'APROVADA', 'RECUSADA')),
    process_after timestamptz NOT NULL,
    created_at    timestamptz NOT NULL DEFAULT now(),
    processed_at  timestamptz
);

CREATE UNIQUE INDEX uk_payment_attempt_pending ON payment_attempt (order_id) WHERE status = 'PENDENTE';
CREATE INDEX idx_payment_attempt_due ON payment_attempt (process_after, id) WHERE status = 'PENDENTE';
CREATE INDEX idx_payment_attempt_order ON payment_attempt (order_id, created_at DESC);

CREATE TABLE stock_reservation (
    id         uuid PRIMARY KEY,
    product_id uuid NOT NULL REFERENCES stock (product_id),
    order_id   uuid NOT NULL REFERENCES orders (id),
    quantity   integer NOT NULL CHECK (quantity > 0),
    expires_at timestamptz NOT NULL,
    status     varchar(32) NOT NULL CHECK (status IN ('ATIVA', 'CONSUMIDA', 'EXPIRADA', 'LIBERADA')),
    CONSTRAINT uk_stock_reservation_order_product UNIQUE (order_id, product_id)
);

CREATE TABLE checkout_guard (
    user_id uuid PRIMARY KEY
);

CREATE TABLE idempotency_key (
    user_id       uuid NOT NULL,
    operation     varchar(32) NOT NULL,
    key           varchar(128) NOT NULL,
    request_hash  char(64) NOT NULL,
    status_code   integer,
    response_body jsonb,
    created_at    timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, operation, key)
);

CREATE TABLE stock_replenishment (
    id         uuid PRIMARY KEY,
    product_id uuid NOT NULL REFERENCES stock (product_id),
    quantity   integer NOT NULL CHECK (quantity > 0),
    reason     varchar(200) NOT NULL,
    actor_id   uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
