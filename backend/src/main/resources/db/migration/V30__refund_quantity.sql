-- 항목 안의 일부 수량만 환불한다. 지금까지의 환불은 항목 전체였다
ALTER TABLE refund ADD COLUMN quantity INTEGER;
UPDATE refund r SET quantity = oi.quantity FROM order_item oi WHERE oi.id = r.order_item_id;
ALTER TABLE refund ALTER COLUMN quantity SET NOT NULL;
ALTER TABLE refund ADD CHECK (quantity > 0);
-- 항목당 환불 하나에서, 결과를 모르는(처리 중인) 환불 하나로. 남은 수량은 주문 행을 잠그고 검사한다
DROP INDEX uq_refund_order_item;
CREATE UNIQUE INDEX uq_refund_order_item_open ON refund (order_item_id) WHERE status = 'REQUESTED';
CREATE INDEX idx_refund_order_item ON refund (order_item_id);
