-- 리뷰 사진 (리뷰당 5장까지는 코드에서 확인). 리뷰를 지우면 함께 지워진다
CREATE TABLE review_image (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    review_id    BIGINT      NOT NULL REFERENCES review (id) ON DELETE CASCADE,
    content_type VARCHAR(20) NOT NULL,
    data         BYTEA       NOT NULL
);
CREATE INDEX idx_review_image_review ON review_image (review_id);
