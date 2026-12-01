CREATE TABLE address (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id   BIGINT NOT NULL REFERENCES member (id),
    recipient   VARCHAR(50) NOT NULL,
    phone       VARCHAR(20) NOT NULL,
    address     VARCHAR(300) NOT NULL,
    UNIQUE (member_id, recipient, phone, address)
);

CREATE TABLE wish (
    member_id   BIGINT NOT NULL REFERENCES member (id),
    product_id  BIGINT NOT NULL REFERENCES product (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (member_id, product_id)
);
