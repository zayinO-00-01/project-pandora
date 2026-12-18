## MODIFIED Requirements

### Requirement: Admin workspace

Web MUST 仅向 ADMIN 开放 `/admin/users` 的账号查询、搜索、新建、编辑、角色、直属上级、密码及启停操作，以及组织架构、部门筛选、公司事项和二期授权。公开注册关闭。业务账号可按 `/crm/capabilities` 进入获授权的二期模块，不授予账号管理或下属日志查看权限。

#### Scenario: 未获得 Web 业务权限
- **WHEN** 无经营汇总和业务模块权限的员工登录 Web
- **THEN** 引导前往 Android，可重新检查权限，不能管理账号

#### Scenario: 按岗位进入二期工作区
- **WHEN** 业务账号有营收汇总权限或已获商城导入、财务台账、行政合同模块之一
- **THEN** 仅展示相应模块，财务明细另按客户可见权限过滤；管理员维护授权不自动取得业务明细
