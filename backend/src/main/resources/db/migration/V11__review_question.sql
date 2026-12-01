CREATE TABLE review (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_item_id  BIGINT NOT NULL UNIQUE REFERENCES order_item (id),
    product_id     BIGINT NOT NULL REFERENCES product (id),
    member_id      BIGINT NOT NULL REFERENCES member (id),
    rating         INT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    content        VARCHAR(1000) NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_review_product ON review (product_id, id DESC);

CREATE TABLE question (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id  BIGINT NOT NULL REFERENCES product (id),
    member_id   BIGINT NOT NULL REFERENCES member (id),
    content     VARCHAR(1000) NOT NULL,
    answer      VARCHAR(1000),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    answered_at TIMESTAMPTZ
);
CREATE INDEX idx_question_product ON question (product_id, id DESC);
