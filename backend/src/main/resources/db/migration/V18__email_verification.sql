-- 이미 가입한 회원은 인증한 것으로 본다
ALTER TABLE member ADD COLUMN email_verified BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE member SET email_verified = TRUE;

-- 메일로 보내는 일회용 링크. 토큰 원문은 저장하지 않고 SHA-256 해시만 둔다 (DB가 새도 링크를 못 만든다)
CREATE TABLE email_token (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id  BIGINT      NOT NULL REFERENCES member (id),
    type       VARCHAR(10) NOT NULL CHECK (type IN ('VERIFY', 'RESET')),
    token_hash CHAR(64)    NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_email_token_member ON email_token (member_id, type, created_at DESC);
