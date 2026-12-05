ALTER TABLE crm_orders ADD COLUMN order_amount_cents BIGINT;
ALTER TABLE crm_orders ADD COLUMN product_description VARCHAR(500);
ALTER TABLE crm_orders ADD COLUMN ordered_at TIMESTAMP;
ALTER TABLE crm_orders ADD COLUMN membership_expires_on DATE;
