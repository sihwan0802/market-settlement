-- 반품은 일부 수량만 신청할 수 있다. 교환은 남은 수량 전체
ALTER TABLE return_request ADD COLUMN quantity INTEGER;
UPDATE return_request rr SET quantity = oi.quantity - CASE WHEN rr.status = 'REQUESTED'
    THEN (SELECT COALESCE(sum(r.quantity), 0) FROM refund r WHERE r.order_item_id = oi.id AND r.status = 'COMPLETED')
    ELSE 0 END
FROM order_item oi WHERE oi.id = rr.order_item_id;
ALTER TABLE return_request ALTER COLUMN quantity SET NOT NULL;
ALTER TABLE return_request ADD CHECK (quantity > 0);
