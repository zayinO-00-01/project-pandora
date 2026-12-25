# 客户与活动九宫格 · 后端交接与验收

**最优先交付可演示的活动和任务。** 保留现有九宫格、活动卡片、列表、操作位置及转场。接口调整应兼容当前客户端。确实需要改变交互时，先说明原界面无法承载的业务场景。

## 12 月 18 日更新 · 0.10.61

以下旧版接口表留作历史对照。新版本已接入[会员核销、待办、交接和授权](../openspec/changes/phase2-crm/design.md)。员工人事已改为我的业务，独立活动在该页登记。按[演示步骤](二期CRM演示.md)验收。

## 12 月 15 日联调补充

- 任务已生效、已开始、未过期且无待审变更时，仅创建人可调用 `POST /api/v1/tasks/{id}/complete`。创始人完成自己创建的任务直接返回 `status=done`、`reviewStatus=none`、`progress=100`，写入完成时间和操作记录。其他创建人仍返回 `reviewStatus=pending_done`，由直属上级审核。
- 新增接待人或更换客户时，先检查接待人能否查看对应客户。无权限时返回 400，提示具体人员，阻止保存和通知；由创始人授权后可重试。撤权后旧通知不能绕过权限。
- 已有客户可见权限的人员可直接查看性别。编辑企业客户时保留企业类型与原对接人。

## P0　让演示人员有足够的真实操作样例

本次已实现可选导入。请后端在隔离演示环境执行并提供各角色可见数量、活动 ID 和关联任务 ID 供联调。不要将样例导入生产库，导入会执行正常业务流程并产生通知。先确认数据源和通知渠道均与正式环境隔离。

### 执行方法

使用 Java 17，在独立演示目录放入本次构建的 JAR，命名为 pandora-api.jar。新库先正常启动一次，初始化完成后按 Ctrl+C 停服。在同一目录、同一演示数据源执行第二行，导入进程退出后执行第三行。

~~~powershell
java -jar .\pandora-api.jar --server.address=127.0.0.1 --server.port=18429
java -jar .\pandora-api.jar --seed-phase2-demo=admin,staff,team_lead,leader --include-reception-examples
java -jar .\pandora-api.jar --server.address=127.0.0.1 --server.port=18429
~~~

需要一个启用的创始人、一个管理员和三个不同的启用业务账号，业务账号须有有效直属上级。已有[二期演示库](二期CRM演示.md)请沿用原导入账号和客户可见权限。仅传旧参数仍只导入基础数据。基础批次 pandora-phase2-demo 与扩展批次 pandora-reception-examples-v1 分开去重。重复执行不会刷新日期，需重置日期时另建演示库。

### 增量验收基准

- 原基础数据有 18 位客户、36 条服务、24 笔订单、9 条旧独立活动及 3 份合同。扩展后全新演示库共 96 条 CRM 服务。以下数量只统计新增批次，单个员工仅能看到授权范围内的记录。
- 以上海导入日为第 0 天，从第 −4 天到第 +7 天，每天五类各一场。每类 12 场，共 40 场待服务、15 场已完成、5 场已取消。
- 每场关联两条任务，一条由接待人自建并经上级审批，一条由创始人指派跟进。共 120 条，其中 15 条完成、5 条等待完成审核、5 条已退回，其余 95 条按开始时间区分。取消场次应显示释放资源和确认改约意向。

| 场景 | 进入方式 | 核对内容 |
| --- | --- | --- |
| 企业参访 VISIT | 企业参访 | 到访名单、路线与签到 |
| 晚宴接待 BANQUET | 权益记录 | 桌次、餐饮需求与改约 |
| 主题沙龙 SALON | 沙龙活动 | 嘉宾提纲、签到与交流资料 |
| 剧场观演 SHOW | 演出活动 | 座位、取票与到场时间 |
| 会员回访 OTHER | 权益记录 | 客户偏好与后续跟进 |

验收时用员工打开一场活动，核对两个关联任务。用创建者提交一条已开始任务，再用直属上级分别验证通过和退回。确认创建者能看到通过时间或退回原因。用无权限账号复查详情不可见。重复导入须新增 0 场、0 条任务。

## 九宫格现状

以下为登录后的实际请求，统一前缀 /api/v1。客户端入口见 BusinessWorkspace.kt、CrmScreen.kt、ApiClient.kt 和 MallData.kt。

| 位置 | 入口 | 当前接口与逻辑 |
| --- | --- | --- |
| 1 | 客户档案 | GET /crm/customers、/crm/members、/crm/services。详情 GET /crm/customers/{id}，订单另读 /crm/customers/{id}/orders。 |
| 2 | 会员管理 | GET /business，客户端在 customer 类记录的标题、副标题和详情里匹配「会员」。 |
| 3 | 演出年卡 | 同上，匹配「年卡」。当前不按订单有效期或剩余次数判断。 |
| 4 | 权益记录 | GET /crm/services，进入服务列表和详情，支持筛选、登记和跟进。 |
| 5 | 服务跟进 | GET /business 的 service 类记录，POST /business/{id}/confirm 携带 baseRevision。确认不会自动完成 CRM 服务。 |
| 6 | 积分商城 | 交接时仅存本机；12 月 16 日起接入[服务端账户和订单](../openspec/changes/archive/2026-12-24-points-mall/design.md)。 |
| 7 | 演出活动 | GET /crm/services，按 SHOW 筛选。 |
| 8 | 企业参访 | 同一服务列表，按 VISIT 筛选。 |
| 9 | 沙龙活动 | 同一服务列表，按 SALON 筛选。 |

首页依次读取 /crm/services 和 /business。近期活动只取 scheduledAt 可解析、日期不早于今天且状态为 PENDING 的服务，按计划时间升序取前五条。当天较早时段仍可入选。「全部活动」进入权益记录。三个分类页按类型显示各状态，支持搜索客户名、负责人和描述。旧 activity 记录不进入近期活动。

「待跟进客户」按旧 customer 数量显示，点开却进入 CRM 档案。「待确认服务」按旧服务中未确认的数量显示。新增 CRM 样例不会自动填充旧会员、年卡和服务跟进列表。

### 写入与权限

- 客户授权先检查 GET /crm/capabilities。PUT /crm/customers/{id}/viewers/{userId} 开通可见，PUT /crm/customers/{id}/grants 保存字段和起止时间，DELETE /crm/customers/{id}/grants/{userId} 撤销字段授权。
- POST /crm/services 登记，GET 或 PUT /crm/services/{id} 读取或修改。其下 PUT /status 更新状态，POST /transfer 转交，POST /notes 跟进，POST /tasks 以 taskId 关联任务。
- 授权时段及接待分配通知分别为 crm-customer-grant、crm-service-assigned。验收新增、修改、原样保存、撤权后点击旧消息四种情况，通知不携带敏感字段。

## P1　后端待补齐，以下为需求

1. 将会员和年卡改为按客户 ID、权益类型、有效期、剩余次数及退款状态查询。提供有效、过期、用尽、退款四组样例，避免依赖名称关键词。
2. 统一待办计数与目标列表的权限和筛选条件。给出旧业务记录到 CRM 服务的 ID 对照、去重和迁移方案，保留确认与完成两个动作的区别。
3. 积分商城保留独立入口。0.10.60 已接通余额、流水、库存和兑换订单，重复提交见[验收记录](../openspec/changes/archive/2026-12-24-points-mall/tasks.md)。
4. 联调交付附请求与脱敏响应、角色权限表、空数据和失败用例。新增分页或筛选时保证旧客户端仍可取到正确的近期五条。
