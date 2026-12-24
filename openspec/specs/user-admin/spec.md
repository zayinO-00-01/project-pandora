# user-admin

## Purpose
Five-role authentication and account administration.
## Requirements
### Requirement: Admin manages user accounts
The system SHALL allow an authenticated ADMIN to create users with App roles (STAFF, TEAM_LEAD, DEPT_HEAD, FOUNDER) or ADMIN, change roles, set manager_id, and soft-disable users. A newly created department head, team lead or staff account SHALL have a valid enabled higher-rank business manager. ADMIN and FOUNDER SHALL NOT have a manager. The hierarchy SHALL NOT contain cycles. Non-ADMIN callers SHALL receive 403.

#### Scenario: Admin creates a staff under a team lead
- **WHEN** an ADMIN creates a STAFF user with manager_id pointing to a TEAM_LEAD
- **THEN** the user is persisted and the manager relationship is used for downward penetrate checks

#### Scenario: Admin assigns four App levels
- **WHEN** an ADMIN sets a user's role to TEAM_LEAD, DEPT_HEAD, or FOUNDER
- **THEN** the role is stored and returned on subsequent login

#### Scenario: Admin soft-disables a user
- **WHEN** an ADMIN sets disabled=true
- **THEN** that user cannot log in; historical data remains

#### Scenario: Non-admin forbidden
- **WHEN** FOUNDER, DEPT_HEAD, TEAM_LEAD, or STAFF calls user-admin APIs
- **THEN** the system responds with 403 Forbidden

### Requirement: Client split
ADMIN uses the Web admin console only. FOUNDER, DEPT_HEAD, TEAM_LEAD, and STAFF use the Android App for business operations. Web SHALL NOT be required for subordinate log viewing.

#### Scenario: Leader log access via App API
- **WHEN** a TEAM_LEAD, DEPT_HEAD, or FOUNDER reads subordinate or company logs through the logs API
- **THEN** authorization follows the penetrate rules in the auth capability (not via Web-only endpoints)

### Requirement: 员工离职留档

系统 MUST 区分临时停用和离职。仅管理员可办理离职。保留员工和原合同，以服务器上海日期登记离职，停用账号并使原会话失效。

#### Scenario: 管理员为员工办理离职
- **WHEN** 管理员确认无在职下属的员工离职且入职日期不晚于今日
- **THEN** 返回离职日期和停用状态，旧会话再次访问返回 401，管理员刷新可见离职日期

#### Scenario: 阻止无效办理
- **WHEN** 非管理员申请离职，或管理员重复办理、为仍有在职下属者办理、直接启用离职账号
- **THEN** 非管理员收到 403，业务冲突收到 409，原档案不改变

#### Scenario: 离职档案保留
- **WHEN** 有人事权限的用户查看该档案并尝试更改岗位
- **THEN** 允许查看，拒绝修改，已存邮箱、岗位与合同保留
