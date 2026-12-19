ALTER TABLE crm_services ADD COLUMN show_level INT;
ALTER TABLE crm_services ADD COLUMN card_type VARCHAR(16);
CREATE TABLE crm_service_guests (
 service_id BIGINT NOT NULL REFERENCES crm_services(id),
 user_id BIGINT NOT NULL REFERENCES users(id),
 PRIMARY KEY(service_id,user_id)
);
ALTER TABLE crm_contract_reminders ADD COLUMN milestone INT DEFAULT 30 NOT NULL;
ALTER TABLE crm_contract_reminders DROP PRIMARY KEY;
ALTER TABLE crm_contract_reminders ADD PRIMARY KEY(contract_id,end_on,recipient_id,milestone);
