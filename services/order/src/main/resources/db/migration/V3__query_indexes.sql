CREATE INDEX idx_idempotency_key_created ON idempotency_key (created_at);
CREATE INDEX idx_orders_status ON orders (status, created_at DESC, id DESC);
