CREATE TABLE crm_customer_visibility (
  customer_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  granted_by BIGINT NOT NULL,
  PRIMARY KEY (customer_id, user_id),
  FOREIGN KEY (customer_id) REFERENCES crm_customers(id),
  FOREIGN KEY (user_id) REFERENCES users(id),
  FOREIGN KEY (granted_by) REFERENCES users(id)
);
CREATE INDEX idx_crm_customer_visibility_user ON crm_customer_visibility (user_id, customer_id);
