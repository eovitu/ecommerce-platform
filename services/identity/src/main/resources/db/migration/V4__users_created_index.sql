-- A lista do admin vai dos mais novos para os mais antigos.
CREATE INDEX users_created_idx ON users (created_at DESC, id DESC);
