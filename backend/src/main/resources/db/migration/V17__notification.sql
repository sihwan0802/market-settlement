CREATE TABLE notification (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    member_id  BIGINT       NOT NULL REFERENCES member (id),
    message    VARCHAR(200) NOT NULL,
    link       VARCHAR(100) NOT NULL DEFAULT '',
    read_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_notification_member ON notification (member_id, id DESC);

-- 만료 임박 알림을 쿠폰마다 한 번만 보내기 위한 표시
ALTER TABLE member_coupon ADD COLUMN expiry_notified BOOLEAN NOT NULL DEFAULT FALSE;
