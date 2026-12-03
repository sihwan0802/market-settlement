-- 소셜 로그인 연결. 같은 소셜 계정은 한 회원에게만 붙는다
CREATE TABLE member_oauth (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id        BIGINT      NOT NULL REFERENCES member (id),
    provider         VARCHAR(10) NOT NULL CHECK (provider IN ('KAKAO', 'GOOGLE')),
    provider_user_id VARCHAR(100) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (provider, provider_user_id)
);
CREATE INDEX idx_member_oauth_member ON member_oauth (member_id);
