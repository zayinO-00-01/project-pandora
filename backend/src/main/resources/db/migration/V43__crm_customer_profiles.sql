ALTER TABLE crm_customers ADD COLUMN company_name VARCHAR(120) NOT NULL DEFAULT '';
ALTER TABLE crm_customers ADD COLUMN gender VARCHAR(16) NOT NULL DEFAULT '';
ALTER TABLE crm_customers ADD COLUMN job_title VARCHAR(120) NOT NULL DEFAULT '';
ALTER TABLE crm_customers ADD COLUMN id_number VARCHAR(32) NOT NULL DEFAULT '';
ALTER TABLE crm_customers ADD COLUMN email VARCHAR(254) NOT NULL DEFAULT '';
ALTER TABLE crm_customers ADD COLUMN cooperation VARCHAR(32) NOT NULL DEFAULT '';

CREATE TABLE crm_customer_field_grants (
  customer_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  field_code VARCHAR(24) NOT NULL,
  starts_at DATETIME NOT NULL,
  ends_at DATETIME NOT NULL,
  PRIMARY KEY (customer_id, user_id, field_code),
  FOREIGN KEY (customer_id, user_id) REFERENCES crm_customer_visibility(customer_id, user_id) ON DELETE CASCADE
);
CREATE INDEX idx_crm_customer_field_grant_user ON crm_customer_field_grants(user_id, starts_at, ends_at);
