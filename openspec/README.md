# OpenSpec

本目录采用 [OpenSpec](https://openspec.dev/) 规范驱动开发约定。

## 0.10.67 进度与验收

[本次实际测试](../docs/验收-0.10.67.md) · [离职场景](changes/archive/2026-12-24-employee-departure/specs/user-admin/spec.md) · [任务和证据](changes/archive/2026-12-24-employee-departure/tasks.md) · [现行人员规格](specs/user-admin/spec.md)。[CI](specs/ci-pipeline/spec.md) 已用 #63 核对。[Sprint 0](changes/archive/2026-12-24-sprint-0-baseline/tasks.md) 仅作历史归档，5 项未勾选，不重新应用旧版三角色规则。

仍在验证的五项：Android 反馈、个人事项、工作台、月历、二期 CRM。旧日志增量不是现行口径：只允许今天、昨天、前天新建，每天一篇，创建起 24 小时内可编辑，见 [日志规格](specs/log-demo/spec.md)。

| 变更 | 记录 | 状态 |
|---|---|---|
| 二期 CRM | [需求场景](changes/phase2-crm/specs/company-business-entry/spec.md) · [任务](changes/phase2-crm/tasks.md) · [验收](changes/phase2-crm/verification.md) | 0.10.67 已核对会员管理、服务跟进与日历切换，部分真机和线上场景待验 |
| 公司月历 | [性能对照](changes/calendar-on-demand/verification.md) · [任务](changes/calendar-on-demand/tasks.md) | 等待同一手机对比和手势验收 |
| 积分商城 | [P1 提案](changes/archive/2026-12-24-points-mall/proposal.md) · [任务](changes/archive/2026-12-24-points-mall/tasks.md) | 已接入服务端；支付与发货为模拟 |

答辩可用「创始人完成自己创建的任务」展示一次完整变更：[问题](changes/archive/2026-12-16-task-completion-review/proposal.md) → [设计](changes/archive/2026-12-16-task-completion-review/design.md) → [场景](changes/archive/2026-12-16-task-completion-review/specs/task-dispatch/spec.md) → [任务和测试](changes/archive/2026-12-16-task-completion-review/tasks.md) → [正式规格](specs/task-dispatch/spec.md)。这是根据已有实现和报告补记的变更，不代表此前每一步都有事前记录。

以下四项已在一期规格中体现。12 月 16 日只归档原材料，不再套用旧增量；归档日期不是原交付日期。

| 历史变更 | 核对依据 |
|---|---|
| [账号与角色](changes/archive/2026-12-16-admin-web-app-clients/tasks.md) | [账号规格](specs/user-admin/spec.md)、[角色联调](../docs/本周功能验收-2026-11-12.md)；二期业务 Web 权限另见 CRM 增量。 |
| [进度与日期交互](changes/archive/2026-12-16-human-friendly-task-feedback/tasks.md) | [10 月交付记录](../docs/backlog.md)、[工作台](specs/human-friendly-workspace/spec.md)；完成审核以新任务规格为准。 |
| [备注与通知](changes/archive/2026-12-16-workflow-notes-and-notification-fixes/tasks.md) | [0.8.2 接口和构建验证](../docs/MVP验收.md)、[工作台规则](specs/workspace-planning/spec.md)。 |
| [登录与日志窗口](changes/archive/2026-12-16-login-polish-log-window/tasks.md) | [登录验证](../docs/水墨播放与居中登录.md)、[背景验证](../docs/水墨鹭鸟动画.md)；历史七天规则已由[三天创建、24 小时编辑](specs/log-demo/spec.md)取代。 |

## 结构

```
openspec/
├── specs/                    # 当前已归档的能力规格（系统「现在」的行为）
│   ├── auth/
│   ├── log-demo/
│   ├── task-dispatch/
│   ├── organization-directory/
│   └── workspace-planning/
├── changes/                  # 进行中的变更
│   └── <change-id>/
│       ├── proposal.md
│       ├── design.md
│       ├── tasks.md
│       └── specs/            # 相对 specs/ 的增量（delta）
└── changes/archive/          # 已完成归档的变更（可选）
```

## 工作流

本目录只保留项目需求规格和变更记录。各成员的 AI 工具配置、技能和记忆在个人环境维护，不随项目提交；使用不同编辑器不需要在仓库生成工具目录。

已安装 CLI 时，在项目根目录用 PowerShell 查看进度。`status` 检查文档是否齐全；`validate` 检查格式。实际完成情况查 `tasks.md` 和测试记录。

```powershell
openspec.cmd list
openspec.cmd status --change phase2-crm
openspec.cmd validate --all --strict --no-interactive
```

1. 新建 `changes/<id>/`，写 proposal → specs → design → tasks
2. 按 tasks 实现并勾选；勾选不等于合格，要有测试记录
3. 归档：把 delta 合并进 `specs/`，change 移到 `changes/archive/`

一期现行规格及核对范围见 [能力索引](specs/README.md)。`changes/` 中的早期提案、增量和归档记录保留当时的设计口径，不用来覆盖现行规格。
