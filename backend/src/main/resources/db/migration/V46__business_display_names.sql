-- Keep customer IDs, import keys, task links and ledger amounts unchanged.
UPDATE crm_customers SET name=REPLACE(name,'【二期演示】',''), name_key=REPLACE(name_key,'【二期演示】','')
 WHERE name LIKE '【二期演示】%' OR name_key LIKE '【二期演示】%';
UPDATE crm_services SET description=REPLACE(description,'【二期演示】','') WHERE description LIKE '【二期演示】%';
UPDATE business_records SET title=REPLACE(title,'【二期演示】','') WHERE title LIKE '【二期演示】%';
UPDATE crm_cash SET note=REPLACE(note,'【二期演示】','') WHERE note LIKE '【二期演示】%';
UPDATE crm_card_uses SET reverse_reason='核对后发现实际由同行人使用' WHERE reverse_reason='演示撤销：核对后发现实际由同行人使用';
UPDATE crm_service_events SET detail=REPLACE(detail,'演示交接：','') WHERE detail LIKE '%演示交接：由下一班接待同事确认活动安排';
UPDATE crm_contracts SET title='员工劳动合同' WHERE title='【二期演示】员工合同样本';
UPDATE mall_ledger SET title='初始积分' WHERE title='演示初始积分' AND event_key='opening';
UPDATE mall_ledger SET title='合作结算' WHERE title='模拟合作结算';
UPDATE dispatch_tasks SET title=REPLACE(title,'【二期演示】','') WHERE title LIKE '【二期演示】%';
UPDATE task_events SET note=REPLACE(note,'【二期演示】','') WHERE note LIKE '%【二期演示】%';
UPDATE notifications SET title=REPLACE(title,'【二期演示】',''), body=REPLACE(body,'【二期演示】','')
 WHERE title LIKE '%【二期演示】%' OR body LIKE '%【二期演示】%';

-- Earlier batches also copied template labels into notifications, logs and personal calendars.
UPDATE dispatch_tasks SET title=REPLACE(REPLACE(title,'核对验收演示流程','核对项目验收流程'),'准备中期验收材料','准备阶段汇报材料'),
 detail=REPLACE(REPLACE(REPLACE(detail,'演示任务：','任务内容：'),'核对验收演示流程','核对项目验收流程'),'准备中期验收材料','准备阶段汇报材料')
 WHERE detail LIKE '演示任务：%目标：明确交付范围，记录过程与结果。%';
UPDATE dispatch_tasks SET approval_note='已完成初审' WHERE approval_note='演示数据中已完成初审';
UPDATE task_events SET note='创建任务' WHERE note='演示数据：创建任务';
UPDATE notifications SET title='任务已生效' WHERE title='演示任务已生效';
UPDATE notifications SET body=REPLACE(REPLACE(body,'核对验收演示流程','核对项目验收流程'),'准备中期验收材料','准备阶段汇报材料')
 WHERE task_id IS NOT NULL AND body IN ('核对验收演示流程','准备中期验收材料');
UPDATE personal_todos SET title='核对项目验收流程' WHERE title='核对验收演示流程';
UPDATE work_logs SET content=REPLACE(content,'核对验收演示流程','核对项目验收流程')
 WHERE content LIKE '【%日报】%核对验收演示流程%';
UPDATE users SET address=REPLACE(REPLACE(address,'演示资料（虚构） · ',''),'示例市协作路','澄江市松云路')
 WHERE address LIKE '演示资料（虚构） · 示例市协作路%' OR address LIKE '示例市协作路%';
UPDATE users SET emergency_contact=CASE MOD(id,6) WHEN 0 THEN '林雅婷' WHEN 1 THEN '徐明杰' WHEN 2 THEN '宋清禾'
 WHEN 3 THEN '周欣' WHEN 4 THEN '陈晓宁' ELSE '郭宇航' END WHERE emergency_contact REGEXP '^演示联系人[0-9]+$';
