-- 가게별 배송비. free_shipping_over 가 0이면 무료 기준 없음
ALTER TABLE seller ADD COLUMN shipping_fee BIGINT NOT NULL DEFAULT 0 CHECK (shipping_fee >= 0);
ALTER TABLE seller ADD COLUMN free_shipping_over BIGINT NOT NULL DEFAULT 0 CHECK (free_shipping_over >= 0);

-- 주문 시점의 배송비를 가게별로 고정한다 (0원이면 행이 없다)
CREATE TABLE order_shipping (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id  BIGINT NOT NULL REFERENCES orders (id),
    seller_id BIGINT NOT NULL REFERENCES seller (id),
    fee       BIGINT NOT NULL CHECK (fee > 0),
    UNIQUE (order_id, seller_id)
);

-- refund.amount 중 배송비 몫
ALTER TABLE refund ADD COLUMN shipping_fee BIGINT NOT NULL DEFAULT 0;

-- 정산의 배송비 순액(판매 - 환불). 수수료를 떼지 않는 몫
ALTER TABLE settlement ADD COLUMN shipping_amount BIGINT NOT NULL DEFAULT 0;
ALTER TABLE settlement_item DROP CONSTRAINT settlement_item_source_type_check;
ALTER TABLE settlement_item ADD CONSTRAINT settlement_item_source_type_check
    CHECK (source_type IN ('SALE', 'REFUND', 'SHIPPING'));
