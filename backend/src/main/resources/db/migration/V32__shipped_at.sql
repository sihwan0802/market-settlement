-- 발송 후 7일이 지나면 자동 수령확인한다. 이미 발송한 상품은 지금부터 센다
ALTER TABLE order_item ADD COLUMN shipped_at TIMESTAMPTZ;
UPDATE order_item SET shipped_at = now() WHERE delivery_status = 'SHIPPED';
CREATE INDEX idx_order_item_shipped ON order_item (shipped_at) WHERE delivery_status = 'SHIPPED';
