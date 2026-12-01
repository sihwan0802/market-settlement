-- 옵션이 있는 상품은 재고를 옵션별로 관리한다. 지운 옵션은 주문이 참조하므로 active=false
CREATE TABLE product_option (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id  BIGINT      NOT NULL REFERENCES product (id),
    name        VARCHAR(50) NOT NULL,
    extra_price BIGINT      NOT NULL DEFAULT 0 CHECK (extra_price >= 0),
    stock       INT         NOT NULL CHECK (stock >= 0),
    active      BOOLEAN     NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_product_option_name ON product_option (product_id, name) WHERE active;

-- 주문 시점의 옵션 이름을 남긴다
ALTER TABLE order_item ADD COLUMN option_id BIGINT REFERENCES product_option (id);
ALTER TABLE order_item ADD COLUMN option_name VARCHAR(50);
