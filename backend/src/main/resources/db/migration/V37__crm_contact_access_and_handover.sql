ALTER TABLE crm_customer_visibility ADD COLUMN full_contact BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE crm_services ADD COLUMN handover_required BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_crm_services_customer_owner_status ON crm_services (customer_id, owner_id, status);

UPDATE crm_services SET handover_required=TRUE
WHERE status='PENDING' AND EXISTS (
  SELECT 1 FROM users u WHERE u.id=crm_services.owner_id
    AND (u.disabled=TRUE OR u.role='ADMIN' OR (u.role<>'FOUNDER' AND NOT EXISTS (
      SELECT 1 FROM crm_customer_visibility v WHERE v.customer_id=crm_services.customer_id AND v.user_id=u.id
    )))
);

DELETE FROM crm_customer_visibility WHERE user_id IN (SELECT id FROM users WHERE disabled=TRUE);
