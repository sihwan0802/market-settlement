-- 적립금 잔액. 내역은 point_history
ALTER TABLE member ADD COLUMN points BIGINT NOT NULL DEFAULT 0 CHECK (points >= 0);

CREATE TABLE coupon (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code             VARCHAR(30)  NOT NULL UNIQUE,
    name             VARCHAR(100) NOT NULL,
    discount_type    VARCHAR(10)  NOT NULL CHECK (discount_type IN ('FIXED', 'PERCENT')),
    value            BIGINT       NOT NULL CHECK (value > 0),
    max_discount     BIGINT       NOT NULL DEFAULT 0 CHECK (max_discount >= 0), -- 정률 쿠폰의 상한, 0이면 없음
    min_order_amount BIGINT       NOT NULL DEFAULT 0 CHECK (min_order_amount >= 0),
    expires_at       TIMESTAMPTZ  NOT NULL,
    max_issue        INT          NOT NULL DEFAULT 0 CHECK (max_issue >= 0),    -- 0이면 제한 없음
    issued           INT          NOT NULL DEFAULT 0,
    active           BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE member_coupon (
    id        BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id BIGINT      NOT NULL REFERENCES member (id),
    coupon_id BIGINT      NOT NULL REFERENCES coupon (id),
    status    VARCHAR(10) NOT NULL DEFAULT 'UNUSED' CHECK (status IN ('UNUSED', 'USED')),
    order_id  BIGINT REFERENCES orders (id),
    issued_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (member_id, coupon_id)
);

CREATE TABLE point_history (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id  BIGINT      NOT NULL REFERENCES member (id),
    amount     BIGINT      NOT NULL,
    type       VARCHAR(10) NOT NULL CHECK (type IN ('EARN', 'USE', 'RESTORE', 'REVOKE')),
    order_id   BIGINT REFERENCES orders (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_point_history_member ON point_history (member_id, id DESC);

-- 주문 금액은 할인 뒤 실제 결제금액이다. 할인은 상품 금액에 비례해 항목마다 나눠 둔다 (부분 환불 계산용)
ALTER TABLE orders ADD COLUMN coupon_discount BIGINT NOT NULL DEFAULT 0;
ALTER TABLE orders ADD COLUMN points_used BIGINT NOT NULL DEFAULT 0;
ALTER TABLE order_item ADD COLUMN coupon_share BIGINT NOT NULL DEFAULT 0;
ALTER TABLE order_item ADD COLUMN point_share BIGINT NOT NULL DEFAULT 0;
ALTER TABLE order_item ADD COLUMN points_earned BIGINT NOT NULL DEFAULT 0;

-- 환불에 포함된 할인 몫. 정산은 할인 전 금액(refund.amount + discount)으로 한다 (할인은 플랫폼 부담)
ALTER TABLE refund ADD COLUMN discount BIGINT NOT NULL DEFAULT 0;
