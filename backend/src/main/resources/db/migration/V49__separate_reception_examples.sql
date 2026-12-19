-- Preserve historical records. Only hide the known paired tasks from the old reception seed.
ALTER TABLE dispatch_tasks ADD COLUMN reception_example BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE dispatch_tasks SET reception_example=TRUE
WHERE EXISTS (SELECT 1 FROM crm_audit WHERE event_type='DEMO_DATA' AND detail='pandora-reception-examples-v1')
  AND id IN (SELECT task_id FROM crm_service_tasks WHERE service_id IN
    (SELECT service_id FROM crm_service_tasks GROUP BY service_id HAVING COUNT(*)=2))
  AND (title LIKE '核对来访名单和车辆 · %' OR title LIKE '归档参访问题清单 · %'
    OR title LIKE '复核餐忌及座次 · %' OR title LIKE '核对晚宴结算单 · %'
    OR title LIKE '确认嘉宾发言顺序 · %' OR title LIKE '发送沙龙纪要 · %'
    OR title LIKE '复核座位及取票方式 · %' OR title LIKE '登记到场核销结果 · %'
    OR title LIKE '整理会员权益使用情况 · %' OR title LIKE '记录回访意见 · %'
    OR title LIKE '释放预留资源 · %' OR title LIKE '确认改约意向 · %')
  AND (detail LIKE '与接待同事复核现场情况，提交%' OR detail LIKE '%请提交%记录。'
    OR detail LIKE '%请提交%安排。' OR detail LIKE '%请提交%材料。' OR detail LIKE '%请提交%信息。'
    OR detail LIKE '%请提交%结果。' OR detail LIKE '逐项取消场地及接待预订%' OR detail LIKE '客户已取消，联系对方%');

CREATE TABLE crm_sms_guard (id INT PRIMARY KEY);
INSERT INTO crm_sms_guard(id) VALUES (1);
