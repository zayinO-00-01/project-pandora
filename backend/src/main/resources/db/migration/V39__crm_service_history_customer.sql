ALTER TABLE crm_service_events ADD COLUMN customer_id BIGINT;

-- Older edits did not always record the previous customer. Only backfill events
-- that are known to belong to the customer at the time of this migration.
UPDATE crm_service_events
SET customer_id = (
  SELECT s.customer_id FROM crm_services s WHERE s.id = crm_service_events.service_id
)
WHERE id > COALESCE((
  SELECT boundaries.last_edit
  FROM (
    SELECT service_id, MAX(id) AS last_edit
    FROM crm_service_events
    WHERE event_type IN ('UPDATED', 'CORRECTED')
    GROUP BY service_id
  ) boundaries
  WHERE boundaries.service_id = crm_service_events.service_id
), 0);

ALTER TABLE crm_service_events ADD CONSTRAINT fk_crm_event_customer
  FOREIGN KEY (customer_id) REFERENCES crm_customers(id);
