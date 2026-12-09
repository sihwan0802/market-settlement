-- 관리자가 정지한 회원은 로그인과 기존 토큰이 모두 막힌다
ALTER TABLE member ADD COLUMN suspended_at TIMESTAMPTZ;
ALTER TABLE member ADD COLUMN suspend_reason VARCHAR(200);
-- 관리자가 숨긴 상품. 판매자가 상태를 바꿔도 다시 열리지 않는다
ALTER TABLE product ADD COLUMN blocked BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE product ADD COLUMN block_reason VARCHAR(200);
