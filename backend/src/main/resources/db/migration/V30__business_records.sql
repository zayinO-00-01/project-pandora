CREATE TABLE business_records (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 owner_id BIGINT NOT NULL,
 request_id VARCHAR(80) NOT NULL,
 kind VARCHAR(16) NOT NULL,
 title VARCHAR(80) NOT NULL,
 subtitle VARCHAR(200) NOT NULL,
 detail TEXT NOT NULL,
 activity_date DATE,
 status VARCHAR(16) NOT NULL,
 revision BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP(6) NOT NULL,
 confirmed_at TIMESTAMP(6),
 confirmed_by BIGINT,
 CONSTRAINT uq_business_request UNIQUE (owner_id,request_id),
 CONSTRAINT fk_business_owner FOREIGN KEY (owner_id) REFERENCES users(id),
 CONSTRAINT fk_business_confirmer FOREIGN KEY (confirmed_by) REFERENCES users(id)
);
CREATE INDEX idx_business_owner ON business_records(owner_id,created_at);
