CREATE TABLE notice (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      VARCHAR(100)  NOT NULL,
    body       VARCHAR(2000) NOT NULL,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT now()
);

-- 사이트 전체에 대한 문의(상품 문의와 별개). 관리자가 답하면 답변한 시각이 남는다
CREATE TABLE inquiry (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id   BIGINT        NOT NULL REFERENCES member (id),
    title       VARCHAR(100)  NOT NULL,
    body        VARCHAR(1000) NOT NULL,
    status      VARCHAR(10)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ANSWERED')),
    answer      VARCHAR(1000),
    answered_by BIGINT REFERENCES member (id),
    answered_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX idx_inquiry_member ON inquiry (member_id, id DESC);
CREATE INDEX idx_inquiry_status ON inquiry (status, id);
