ALTER TABLE crm_service_tasks ADD COLUMN customer_id BIGINT;

-- Old task links lack a customer. Backfill only when there is no record of a service edit.
UPDATE crm_service_tasks
SET customer_id = (SELECT s.customer_id FROM crm_services s WHERE s.id=crm_service_tasks.service_id)
WHERE NOT EXISTS (
  SELECT 1 FROM crm_service_events e
  WHERE e.service_id=crm_service_tasks.service_id AND e.event_type IN ('UPDATED', 'CORRECTED')
);

ALTER TABLE crm_service_tasks ADD CONSTRAINT fk_crm_service_task_customer
  FOREIGN KEY (customer_id) REFERENCES crm_customers(id);
