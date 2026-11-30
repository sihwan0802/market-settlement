ALTER TABLE product ADD COLUMN category VARCHAR(20) NOT NULL DEFAULT 'ETC'
    CHECK (category IN ('FASHION', 'BEAUTY', 'FOOD', 'LIVING', 'DIGITAL', 'HOBBY', 'ETC'));
CREATE INDEX idx_product_category ON product (category, id DESC);
