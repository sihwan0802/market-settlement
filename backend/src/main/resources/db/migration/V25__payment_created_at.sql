-- 취소 요청이 오래 남은 결제를 찾는 기준
ALTER TABLE payment ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT now();
