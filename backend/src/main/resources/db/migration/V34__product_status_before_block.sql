-- 관리자 숨김을 풀 때 숨기기 전 상태로 되돌린다 (삭제한 상품이 다시 팔리지 않게)
ALTER TABLE product ADD COLUMN status_before_block VARCHAR(20);

-- 삭제와 숨김을 구분한다. 지금까지 숨겨진 상품은 어느 쪽인지 알 수 없어 그대로 안 보이게 삭제로 둔다
ALTER TABLE product ADD COLUMN deleted BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE product SET deleted = TRUE WHERE status = 'HIDDEN' AND NOT blocked;
