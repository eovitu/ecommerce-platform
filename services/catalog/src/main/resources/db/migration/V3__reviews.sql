CREATE TABLE review (
    id         uuid PRIMARY KEY,
    product_id uuid          NOT NULL REFERENCES product (id) ON DELETE CASCADE,
    rating     smallint      NOT NULL CHECK (rating BETWEEN 1 AND 5),
    author     varchar(80)   NOT NULL,
    title      varchar(120)  NOT NULL,
    body       varchar(1000) NOT NULL,
    featured   boolean       NOT NULL DEFAULT false,
    created_at timestamptz   NOT NULL DEFAULT now()
);

CREATE INDEX idx_review_product_newest ON review (product_id, created_at DESC, id DESC);
CREATE INDEX idx_review_featured ON review (created_at DESC, id DESC) WHERE featured;
