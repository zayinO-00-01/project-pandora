# Task dispatch

## Purpose
明确任务从派发到完成的权限和状态变化。责任人汇报进度，创建人提交完成，创建人的当前直属上级审核完成申请；创始人完成自建任务免审。多人共用一条任务记录，超时关闭待审申请并保留历史。

## Requirements
### Requirement: Authorized dispatch
Any active business user SHALL be able to create a task for any active business member, including self and members of other departments. The assignee selection SHALL be independent of the contact directory and of log or profile read permissions. ADMIN and disabled accounts SHALL NOT be assignees. Founder creation SHALL take effect directly; other creation SHALL require the creator's current valid direct manager to approve before execution.
#### Scenario: Cross-department assignment
- **WHEN** a STAFF user with a valid direct manager assigns work to a member of another department
- **THEN** the task is pending until approval and the assignment does not grant access to that member's other work
#### Scenario: Reviewer changes
- **WHEN** the applicant's direct manager changes while creation is pending
- **THEN** the former manager loses review access and the current valid direct manager can review it

### Requirement: Shared task assignees
A task SHALL have a primary assignee and MAY have additional distinct assignees. A submitted assignee list SHALL contain the primary assignee. All assignees SHALL share the same task, status and progress note. Editing the task definition SHALL NOT replace its assignees.
#### Scenario: Two assignees share progress
- **WHEN** one of two assignees submits progress on the approved task and their current direct manager approves it
- **THEN** both assignees see the same updated task and neither receives a separate copy
#### Scenario: Duplicate assignee
- **WHEN** the request lists the same assignee more than once
- **THEN** creation is rejected and no task is created

### Requirement: Task visibility and progress

指定成员的工作查询 MUST 校验工作查看权限。只有责任人可以提交进度。创始人作为责任人提交时直接生效，其他责任人由提交者当前有效直属上级审核。待审期间保持原状态与说明。新任务为 `todo`，百分比为空。进度说明去除首尾空白后须为 1–2000 字。进度仅接受 `todo`、`doing`；可省略百分比，提供时必须为 JSON 整数，分别允许 0、0–99。旧请求仅给百分比时仍推导状态；状态和百分比都缺失则拒绝。完成必须走独立接口。

#### Scenario: 不填百分比汇报进度
- **WHEN** 普通责任人提交 `doing` 与说明，当前直属上级批准
- **THEN** 所有责任人看到同一份生效的状态和说明，百分比保持为空

#### Scenario: 查看不等于反馈
- **WHEN** 仅获查看权限的非责任人提交进度
- **THEN** 返回 403，不改变任务

#### Scenario: 进度不得代替完成
- **WHEN** 责任人用合法说明提交 `done` 或旧客户端仅提交百分比 100 和说明
- **THEN** 返回 409，不写入完成状态；`todo` 配 40 等矛盾输入返回 400

### Requirement: Usable Android task flow
Android SHALL provide task creation, assignee selection from the authoritative candidate list, list/detail/refresh and assignee feedback using explicit status and explanation. Android SHALL NOT provide percentage input or require a percentage for feedback. Failed input SHALL be retained and pending writes SHALL prevent duplicate submission.
#### Scenario: Feedback roundtrip
- **WHEN** staff selects doing without a percentage, explains the work and the manager approves it
- **THEN** a leader refresh sees doing and the explanation without an invented number

### Requirement: Task scheduling and definition changes
Creation and approval of an initial task SHALL validate start and deadline; the deadline SHALL be no earlier than the start or the current time. Approved tasks with an unchanged historical schedule MAY have their definition edited under the existing creator or founder rights. Rescheduling SHALL require the creator, an assignee or a founder; non-founder changes SHALL use the applicant's current direct manager review. An older record lacking a start time SHALL require one before rescheduling.
#### Scenario: Deadline passes while approval is pending
- **WHEN** a reviewer approves an initial task after its deadline passes
- **THEN** approval is rejected and the task does not become executable
#### Scenario: Edit text on expired work
- **WHEN** a founder edits the title of an approved expired task without changing its schedule and no conflicting review is pending
- **THEN** the text can be updated while the historical schedule and assignees are retained

### Requirement: Task content labels and legacy keywords
Task labels SHALL be readable by authorized task viewers, including the current reviewer. On an approved task a participating non-founder SHALL submit label changes for direct-manager review, while a founder MAY apply them directly within their authorized scope. Pending review SHALL leave the existing labels in effect. Android SHALL show historical keywords without offering keyword editing; legacy API keyword rules are separate from task labels.
#### Scenario: Assignee changes labels
- **WHEN** a non-founder assignee changes labels on an approved task
- **THEN** the old labels remain until the assignee's current direct manager approves the change
#### Scenario: Reviewer can read but cannot edit
- **WHEN** a reviewer who is neither a task participant nor a founder opens the task
- **THEN** the current labels are visible but the reviewer cannot change them

### Requirement: Dispatch panel
The Android home dispatch panel SHALL preview at most two approved tasks assigned to the signed-in member, in task priority order, with navigation to the full list. The dispatch panel API SHALL return at most ten newest approved tasks in the caller's owned-or-created scope.
#### Scenario: New assignment
- **WHEN** staff refreshes home after assignment
- **THEN** the task appears without unrelated assignments

### Requirement: 任务身份与多人归属

系统 MUST 按登录账号确定创建人，按任务 ID 区分记录，按主责任人和所有共同责任人判断负责关系，不按标题、姓名或角色推断归属。

#### Scenario: 不同账号的同名任务
- **WHEN** 两个用户查看同名但 ID 不同的任务，或切换账号后打开日历与详情
- **THEN** 各视图保持原创建人及责任人列表，个人「与我相关」仅包含我创建或负责的任务，临时审核权限不扩展列表

### Requirement: 创建人确认任务完成

系统 MUST 仅允许创建人在任务已生效、有开始时间且已经开始、未截止、未完成、无待审操作时提交完成。责任人身份、查看权限或创始人职位都不能代替创建人身份。

#### Scenario: 创始人完成自己创建的任务
- **WHEN** 创始人提交符合条件的自建任务，即使责任人是其他员工
- **THEN** 立即返回 `status=done`、`reviewStatus=none`、`progress=100`，记录时间与操作，不产生待审申请

#### Scenario: 其他创建人申请完成
- **WHEN** 非创始人创建人提交符合条件的任务
- **THEN** 必须有有效且非本人的直属上级；进入 `pending_done` 并保留生效进度，只有创建人当前直属上级可以审批
- **AND** 通过后变为 `done`、`approved` 和 100，退回则保留原因及原进度，满足条件后可重新提交

#### Scenario: 非创建人或时机不符
- **WHEN** 非创建人尝试完成，或创建人对未开始、已截止或已有待审变更的任务提交完成
- **THEN** 请求被拒绝，不产生完成记录或第二份申请

### Requirement: 超时关闭审批

系统 MUST 在截止时阻止迟到的审批，清理失效待办并保留记录，改期申请按原截止与拟改截止中的较早时间判断。

#### Scenario: 提前改期但到期未批
- **WHEN** 拟改截止时间先到且上级未批复，后台重复检查该申请
- **THEN** 申请关闭，原生效日期不变，申请人收到一次超时通知并可回看历史

#### Scenario: 创建申请过期
- **WHEN** 任务创建申请到期仍未获批准
- **THEN** 关闭申请并记录原因，不删除原任务、关联记录或后续重提之前的历史
