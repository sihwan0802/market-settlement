-- PG 대사에서 찾은 불일치. resolved_by가 있으면 관리자가 확인한 것, 없이 닫혔으면 다시 맞춰 보니 일치한 것
CREATE TABLE pg_mismatch (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    payment_id  BIGINT      NOT NULL REFERENCES payment (id),
    type        VARCHAR(10) NOT NULL CHECK (type IN ('NOT_FOUND', 'STATUS', 'AMOUNT', 'CANCELLED')),
    db_amount   BIGINT      NOT NULL,
    pg_amount   BIGINT,
    found_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    resolved_at TIMESTAMPTZ,
    resolved_by BIGINT REFERENCES member (id),
    memo        VARCHAR(200)
);
CREATE UNIQUE INDEX uq_pg_mismatch_open ON pg_mismatch (payment_id, type) WHERE resolved_at IS NULL;
CREATE INDEX idx_pg_mismatch_payment ON pg_mismatch (payment_id);
