-- 주문한 시점의 상품명을 남긴다. 상품 이름을 바꿔도 지난 주문과 영수증은 그대로 보인다
ALTER TABLE order_item ADD COLUMN product_name VARCHAR(200);
UPDATE order_item oi SET product_name = p.name FROM product p WHERE p.id = oi.product_id;
ALTER TABLE order_item ALTER COLUMN product_name SET NOT NULL;
