CREATE TABLE users (
    id            uuid PRIMARY KEY,
    name          varchar(120) NOT NULL,
    email         varchar(255) NOT NULL UNIQUE,
    password_hash varchar(72) NOT NULL,
    role          varchar(10) NOT NULL CHECK (role IN ('USER', 'ADMIN')),
    phone         varchar(11),
    active        boolean NOT NULL DEFAULT true,
    created_at    timestamptz NOT NULL DEFAULT now(),
    updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE user_session (
    id         uuid PRIMARY KEY,
    user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz
);
CREATE INDEX user_session_user_idx ON user_session (user_id);
CREATE INDEX user_session_expiry_idx ON user_session (expires_at);

CREATE TABLE refresh_token (
    id         uuid PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES user_session (id) ON DELETE CASCADE,
    token_hash varchar(64) NOT NULL UNIQUE,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL,
    rotated_at timestamptz
);
CREATE INDEX refresh_token_session_idx ON refresh_token (session_id);
