CREATE TABLE category (
    id   uuid PRIMARY KEY,
    name varchar(80) NOT NULL
);

CREATE UNIQUE INDEX uk_category_name_normalized ON category (lower(btrim(name)));

CREATE TABLE product (
    id          uuid PRIMARY KEY,
    name        varchar(120)  NOT NULL,
    description varchar(500)  NOT NULL,
    price       numeric(12, 2) NOT NULL CHECK (price > 0),
    status      varchar(16)   NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    version     bigint        NOT NULL DEFAULT 0,
    created_at  timestamptz   NOT NULL DEFAULT now(),
    updated_at  timestamptz   NOT NULL DEFAULT now()
);

CREATE INDEX idx_product_newest ON product (created_at DESC, id DESC);
CREATE INDEX idx_product_status_newest ON product (status, created_at DESC, id DESC);

CREATE TABLE product_category (
    product_id  uuid NOT NULL REFERENCES product (id),
    category_id uuid NOT NULL REFERENCES category (id),
    PRIMARY KEY (product_id, category_id)
);

CREATE INDEX idx_product_category_category ON product_category (category_id);

CREATE TABLE product_image (
    product_id uuid         NOT NULL REFERENCES product (id),
    position   int          NOT NULL,
    url        varchar(500) NOT NULL,
    alt        varchar(200) NOT NULL,
    PRIMARY KEY (product_id, position)
);
