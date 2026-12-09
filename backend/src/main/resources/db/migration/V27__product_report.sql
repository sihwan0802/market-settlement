-- 구매자의 상품 신고. 같은 회원은 한 상품을 한 번만 신고할 수 있다
CREATE TABLE product_report (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id  BIGINT       NOT NULL REFERENCES product (id),
    reporter_id BIGINT       NOT NULL REFERENCES member (id),
    reason      VARCHAR(10)  NOT NULL CHECK (reason IN ('FAKE', 'ILLEGAL', 'SPAM', 'ETC')),
    detail      VARCHAR(500) NOT NULL,
    status      VARCHAR(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED')),
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    handled_by  BIGINT REFERENCES member (id),
    handled_at  TIMESTAMPTZ,
    UNIQUE (product_id, reporter_id)
);
CREATE INDEX idx_product_report_status ON product_report (status, id);
