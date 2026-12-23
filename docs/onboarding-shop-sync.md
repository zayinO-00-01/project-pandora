# 入职合同与商城联调

- Web 管理员在「创建账号 → 入职合同」可选填上传 PDF（至多 1,000,000 字节）。识别在浏览器完成，读取前 10 页及末 2 页的文字层；扫描件、特殊排版需要手工核对。签订、生效和到期日期独立。已有姓名和手机号不覆盖。建号和归档同时成功或回滚。通过员工 ID 关联当前手机，下载仍需合同权限，未增加手机端合同入口。
- `POST /api/v1/admin/users/onboard` 使用 multipart：`account` 为原建号 JSON（application/json），`file` 为 PDF，另附 `title`、`signedOn`、`startOn`、`endOn`。普通建号沿用原接口。
- `POST /api/v1/crm/admin/shop-sync` 需要 SHOP_IMPORT 授权，接收单笔订单完整快照。沿用商城导入的来源 mall-export 与订单号去重，退款传累计值，日期 YYYY-MM-DD、时间 ISO 本地时间、金额为元。检查响应 `committed` 和 `rows`，重复提交不会新增流水。外部系统仍需配置推送。支付流水、配送信息沿用经手人核对和寄件登记。

```json
{"memberNumber":"m01","orderNumber":"o01","name":"陈小青","phone":"13800000000","ownerId":8,"product":"GENERAL","orderedAt":"2026-12-01T10:00:00","paidOn":"2026-12-01","orderAmount":"100.00","amount":"95.00","cashbackAmount":"3.00","productDescription":"茶叶"}
```

- `GET /api/v1/mall/records/{customer}` 增加 `availableCashbackCents`（分）。时间按支付日，核对时不使用本单返现。按来源订单支付日期、编号顺序抵扣，保留每笔分配。退款按累计退款与实付比例恢复抵扣（不足一分向下取整，全退全返），退回来源订单时相应减少可用额度，已使用的差额由后续返现抵消。历史积分不折算。V52 仅增加签订日期和抵扣关联表，不生成接待。
