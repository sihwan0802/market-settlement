-- 비밀번호를 바꿀 때마다 올린다. 토큰에 든 값과 다르면 그 토큰은 거부한다
ALTER TABLE member ADD COLUMN token_version INT NOT NULL DEFAULT 0;
