ALTER TABLE crm_customers ADD COLUMN parent_id BIGINT REFERENCES crm_customers(id);
ALTER TABLE crm_customers ADD COLUMN annual_purchased BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE crm_customers SET annual_purchased=TRUE WHERE id IN (
 SELECT customer_id FROM crm_orders WHERE product='ANNUAL_CARD' AND paid_on IS NOT NULL AND refunded_cents<total_cents
);
ALTER TABLE crm_orders ADD COLUMN cashback_cents BIGINT DEFAULT 0 NOT NULL;
CREATE TABLE crm_sms_receipts (
 contract_id BIGINT NOT NULL, end_on DATE NOT NULL, milestone INT NOT NULL,
 PRIMARY KEY(contract_id,end_on,milestone)
);
