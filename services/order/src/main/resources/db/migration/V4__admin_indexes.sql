-- O nome do cliente já existe em orders (V1). Aqui entram só índices, sem reescrever tabela.
CREATE INDEX idx_payment_confirmed ON payment (updated_at, order_id) WHERE status = 'CONFIRMADO';
CREATE INDEX idx_stock_replenishment_product ON stock_replenishment (product_id, created_at DESC, id DESC);
