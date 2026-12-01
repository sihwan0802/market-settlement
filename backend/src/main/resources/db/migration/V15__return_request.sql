-- 수령확인 뒤 7일까지 신청할 수 있어서 시각이 필요하다. 이미 받은 상품은 지금부터 센다
ALTER TABLE order_item ADD COLUMN delivered_at TIMESTAMPTZ;
UPDATE order_item SET delivered_at = now() WHERE delivery_status = 'DELIVERED';

CREATE TABLE return_request (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_item_id BIGINT       NOT NULL REFERENCES order_item (id),
    type          VARCHAR(10)  NOT NULL CHECK (type IN ('RETURN', 'EXCHANGE')),
    reason        VARCHAR(20)  NOT NULL CHECK (reason IN ('CHANGE_OF_MIND', 'DEFECT', 'WRONG_ITEM')),
    detail        VARCHAR(500) NOT NULL,
    return_fee    BIGINT       NOT NULL DEFAULT 0 CHECK (return_fee >= 0),
    status        VARCHAR(10)  NOT NULL DEFAULT 'REQUESTED'
        CHECK (status IN ('REQUESTED', 'COMPLETED', 'REJECTED', 'CANCELED')),
    reply         VARCHAR(500),
    requested_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    closed_at     TIMESTAMPTZ
);
CREATE INDEX idx_return_request_item ON return_request (order_item_id);
CREATE UNIQUE INDEX uq_return_request_open ON return_request (order_item_id) WHERE status = 'REQUESTED';
