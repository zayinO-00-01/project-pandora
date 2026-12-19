ALTER TABLE crm_orders ADD COLUMN membership_plan VARCHAR(20);
CREATE TABLE crm_service_confirmations (
  service_id BIGINT PRIMARY KEY REFERENCES crm_services(id),
  actor_id BIGINT NOT NULL REFERENCES users(id),
  confirmed_at TIMESTAMP NOT NULL
);
