-- 인기순 정렬은 상품마다 판매 수량을 센다 (review(product_id), 환불 항목 조회 인덱스는 이미 있다)
CREATE INDEX idx_order_item_product ON order_item (product_id);
