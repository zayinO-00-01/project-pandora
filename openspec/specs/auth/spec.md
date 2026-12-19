# Authentication and roles

## Purpose
Secure five-role login and current-account authorization.

## Requirements
### Requirement: Login and disabled accounts
The system SHALL authenticate credentials, issue JWT for enabled accounts only, reject unauthenticated protected requests and close public registration. Each authenticated request SHALL use current account status/role so disabling an account invalidates existing tokens.
#### Scenario: Disabled token
- **WHEN** an administrator disables an account with an existing token
- **THEN** protected requests using that token return401

### Requirement: Business role separation
ADMIN SHALL use the Web account, organization and company-item administration functions and SHALL NOT access business logs, tasks, panels, business organization or view requests. Organization-based work reads SHALL allow FOUNDER access to active business accounts company-wide, DEPT_HEAD and TEAM_LEAD to their actual descendants, and STAFF to their own work. Direct-manager read grants SHALL NOT confer write authority. Task participation and dispatch SHALL follow [Task dispatch](../task-dispatch/spec.md).
#### Scenario: Approved upward read
- **WHEN** a current direct manager approves the employee's request
- **THEN** employee may read that manager's submitted logs and assigned tasks until revoked or invalidated

### Requirement: 同端登录替换
系统 MUST 为每个账号分别保留最近一次成功登录的 Android 和 Web 会话。未传 client 的旧 APK 归入 Android。升级前未分端的登录凭证需要重新登录。

#### Scenario: 第二台手机登录
- **WHEN** 同一账号已登录手机和 Web，随后在另一台手机成功登录
- **THEN** 第一台手机下一次请求返回 401 SESSION_REPLACED，客户端提示并回到登录页，Web 保持登录
- **AND** 重复登录 Web 同样只替换旧 Web，输错密码不影响现有登录，改密或停用使两端失效
