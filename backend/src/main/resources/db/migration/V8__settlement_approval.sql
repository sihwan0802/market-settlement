ALTER TABLE settlement ADD COLUMN approved_at TIMESTAMPTZ;
ALTER TABLE settlement ADD COLUMN approved_by BIGINT REFERENCES member (id);
