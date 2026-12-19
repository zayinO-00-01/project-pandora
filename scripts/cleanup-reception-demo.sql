-- One-off H2 cleanup for the reviewed Pandora demo snapshot only.
-- Run offline with RunScript (stop on first error), never as a migration.
-- Preview and backup instructions: docs/reception-cleanup.md.
SET AUTOCOMMIT FALSE;
SELECT CASE WHEN id<=3 THEN 'manual' WHEN id<=39 THEN 'base'
            WHEN id<=99 THEN 'expanded' ELSE 'benefits' END AS batch,
       owner_id, COUNT(*) AS row_count FROM crm_services GROUP BY 1,2;
SELECT direction, COUNT(*), SUM(amount_cents) FROM crm_cash WHERE service_id IS NOT NULL GROUP BY direction;
-- Reject changed populations, including any later services on a rerun.
SELECT 1 / CASE WHEN
 (SELECT COUNT(*) FROM crm_audit WHERE event_type='DEMO_DATA' AND detail IN
 ('pandora-phase2-demo','pandora-reception-examples-v1','pandora-entitlements-v1'))=3
 AND (SELECT COUNT(*) FROM crm_services) IN (0,118)
 AND NOT EXISTS (SELECT 1 FROM crm_services WHERE id NOT BETWEEN 1 AND 118)
 AND NOT EXISTS (SELECT 1 FROM dispatch_tasks WHERE reception_example AND id NOT BETWEEN 254 AND 373)
 AND (SELECT COUNT(*) FROM dispatch_tasks WHERE reception_example) =
     CASE WHEN EXISTS(SELECT 1 FROM crm_services) THEN 120 ELSE 0 END
 AND (SELECT COUNT(DISTINCT t.id) FROM dispatch_tasks t JOIN crm_service_tasks l ON t.id=l.task_id
      WHERE t.reception_example AND l.service_id BETWEEN 40 AND 99)=(SELECT COUNT(*) FROM dispatch_tasks WHERE reception_example)
 AND NOT EXISTS (SELECT 1 FROM crm_service_tasks WHERE task_id NOT BETWEEN 254 AND 373 AND task_id NOT IN (131,250))
 AND NOT EXISTS (SELECT 1 FROM crm_cash WHERE service_id IS NOT NULL AND order_id IS NOT NULL)
 THEN 1 ELSE 0 END AS snapshot_ok;
DELETE FROM notifications WHERE type IN ('crm-service-assigned','crm-service-transfer') AND reference_id BETWEEN 1 AND 118;
DELETE FROM notifications WHERE task_id IN (SELECT id FROM dispatch_tasks WHERE reception_example);
DELETE FROM task_reviews WHERE task_id IN (SELECT id FROM dispatch_tasks WHERE reception_example);
DELETE FROM task_events WHERE task_id IN (SELECT id FROM dispatch_tasks WHERE reception_example);
DELETE FROM task_notes WHERE task_id IN (SELECT id FROM dispatch_tasks WHERE reception_example);
DELETE FROM task_keywords WHERE task_id IN (SELECT id FROM dispatch_tasks WHERE reception_example);
DELETE FROM task_assignees WHERE task_id IN (SELECT id FROM dispatch_tasks WHERE reception_example);
DELETE FROM crm_service_tasks WHERE service_id BETWEEN 1 AND 118;
DELETE FROM dispatch_tasks WHERE reception_example;
DELETE FROM crm_service_confirmations WHERE service_id BETWEEN 1 AND 118;
DELETE FROM crm_service_guests WHERE service_id BETWEEN 1 AND 118;
DELETE FROM crm_service_members WHERE service_id BETWEEN 1 AND 118;
DELETE FROM crm_service_events WHERE service_id BETWEEN 1 AND 118;
DELETE FROM crm_card_uses WHERE service_id BETWEEN 1 AND 118;
DELETE FROM crm_cash WHERE service_id BETWEEN 1 AND 118 AND order_id IS NULL;
DELETE FROM crm_services WHERE id BETWEEN 1 AND 118;
SELECT 1 / CASE WHEN NOT EXISTS (SELECT 1 FROM crm_services)
 AND NOT EXISTS (SELECT 1 FROM crm_service_tasks)
 AND NOT EXISTS (SELECT 1 FROM crm_service_events)
 AND NOT EXISTS (SELECT 1 FROM crm_card_uses)
 AND NOT EXISTS (SELECT 1 FROM crm_cash WHERE service_id IS NOT NULL)
 AND NOT EXISTS (SELECT 1 FROM notifications WHERE type LIKE 'crm-service-%' OR task_id BETWEEN 254 AND 373)
 AND NOT EXISTS (SELECT 1 FROM dispatch_tasks WHERE reception_example)
 AND (SELECT COUNT(*) FROM dispatch_tasks WHERE id IN (131,250))=2
 THEN 1 ELSE 0 END AS cleared;
COMMIT;
