# docs/api/ops-reconcile.md — 每日只读资金/库存守恒巡检（Sprint 3 Task 3.3）

## 1. 调度与手动触发
- 定时：`PlatformMaintenanceScheduler.scheduledReconcile()` 每日 `04:00`（Asia/Shanghai）执行，使用同一 MySQL 连接 `GET_LOCK('job:reconcile', 0)` 抢锁并在 `finally` 中 `RELEASE_LOCK`，多实例仅一个执行。
- 手动：`POST /api/v1/admin/ops/reconcile`，仅 `SUPER_ADMIN` / `FINANCE`（其他角色 `403 AUTH_403_001`）；与定时任务共用同一锁，锁冲突返回 `409 COMMON_409_001`；返回 `ReconcileReportVo`。
- 巡检为纯只读 SQL，不修改任何账本、库存或业务单据。

## 2. 核验项（异常计数，正常全 0）
1. `creditAccountConservationAnomalies`：`biz_credit_account` 中 `available_amount <> total_credit - used_amount - frozen_amount` 或四列任一为负的账户数。
2. `creditBillConsistencyAnomalies`：账户 `used_amount <> SUM(该账户 deleted=0 且 status<>'SETTLED' 账单 unpaid_amount)` 的账户数。
3. `stockConservationAnomalies`：`biz_warehouse_stock` 中 `available_qty <> physical_qty - locked_qty` 或 `physical_qty/locked_qty/available_qty/scrap_qty` 任一为负的行数。
4. `commissionAccountConsistencyAnomalies`：`available_balance <> 已解锁 EARN 及关联 REVERSAL 净额 + ADJUST + PAYOUT - frozen_withdraw_amount` 的账户数（未解锁 WAIT_* EARN 及其冲销不入账；已解锁口径为 EARN 状态 `AVAILABLE/WITHDRAWN/LOCKED_CLAWBACK`，与 dist 实际记账一致）。
5. 异常悬挂监控：
   - `manualRefundPendingCount`：待人工线下退款悬挂合计 = `biz_refund_record` 中 `refund_type='MANUAL_REFUND'` 且状态非 `SUCCESS/CLOSED` 的数量 + 对公已核销订单存在已就绪未结算售后单（`RETURN_GOODS=GOODS_RECEIVED` / `DAMAGE_REFUND=APPROVED` 且 `refund_type IS NULL`）的数量（等待后台 `offline-settle` 以 `PREPAY`/`MANUAL_REFUND` 完结）；
   - `refundingOver24hCount`：`biz_order` 中 `status='REFUNDING'` 且 `update_time < NOW()-INTERVAL 24 HOUR` 的数量；
   - `lateRefundRetryExhaustedCount`：`biz_refund_record` 中幂等键以 `refund:late-pay:` 开头、`status='FAILED'` 且 `retry_count >= 5` 的数量。

## 3. 告警
- 配置 `ops.alert.webhook-url`（默认空）：为空时仅打印 `ERROR ALERT` 日志；配置时在只读查询结束后事务外 HTTP POST 钉钉/企微机器人通用文本消息 `{"msgtype":"text","text":{"content":"..."}}`，连接/请求超时 3s；发送失败仅 `WARN` 不中断巡检。
- 告警正文仅包含巡检时间与各项计数，不包含任何密钥、token、手机号或对象 key。
