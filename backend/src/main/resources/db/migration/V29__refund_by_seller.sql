-- 판매자가 품절 등으로 먼저 돌려준 환불. 없는 물건이므로 재고를 되돌리지 않는다
ALTER TABLE refund ADD COLUMN by_seller BOOLEAN NOT NULL DEFAULT FALSE;
