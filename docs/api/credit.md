# docs/api/credit.md — credit 赊销授信 / 月结账单 / 还款核销 / 预存款滚动接口契约（Sprint 2 / Task 2.1）

> 状态：滚动契约（Sprint 2 Task 2.1，2026-12-31）。表名/列名以 `V1__init.sql` + `V6__s2_credit_extension.sql` 为准；`V1`~`V5` 未改动。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串（`setScale(2, HALF_UP)`）；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`；`LocalDate` 为 `yyyy-MM-dd`；请求头 `satoken`。
> 范围：授信账户开户/调额/人工冻结与状态投影、`CreditOrderSpi` 真实实现（确认冻结/取消释放/出库切账与账单生成）、线上/线下还款与账单核销（最早到期优先/财务指定顺序）、溢缴款转预存款、逾期锁定与解冻、到期催收提醒、预存款账户与 `CreditFacade`（`depositToPrepay` / `offsetReturnAgainstOrderBill`）、调度接入。**不包含**售后退货单审核流程、佣金解锁（由后续 Sprint 模块通过 `CreditBillSettledHook` 接入）。

## 0. V6 增量（纯追加，不改 V1~V5）

| 变更 | 原因 |
|---|---|
| `biz_credit_bill_order.is_paid_off TINYINT NOT NULL DEFAULT 0` + 索引 `idx_bill_order_bill_paid (bill_id, is_paid_off)` | 账单 `SETTLED` 时标记关联订单已核销；`PART_PAID` 保持 0；供结清钩子/对账查询 |
| `biz_credit_repayment.payment_id BIGINT NULL` + 索引 `idx_repayment_payment (payment_id)` | 线上还款关联 `biz_payment_record.id`（来源支付单 `biz_type=CREDIT_REPAY`，`order_id=repaymentId`、`order_no=repaymentNo`） |
| `biz_credit_repayment.reject_reason VARCHAR(255) NULL` | 线下对公回单财务驳回原因（驳回必填） |
| `biz_credit_repayment.verify_by BIGINT NULL` / `verify_time DATETIME NULL` | 线下回单财务审核人/审核时间（`operator_id` 保留为核销确认人） |
| `biz_credit_repayment` 索引 `idx_repayment_store_status (store_id, status)` | 门店/后台还款列表查询 |
| `biz_credit_repayment` 唯一索引 `uk_repayment_request_no (request_no)` | 客户端幂等请求号唯一（`request_no` 可空但线上/线下创建均必填） |

> `biz_notify_log.idempotent_key` 已为 `UNIQUE`，`biz_credit_ledger.idempotent_key`、`biz_prepay_ledger.idempotent_key` 已为 `UNIQUE`，无需追加。

## 1. 鉴权与角色

| 范围 | 路径前缀 | 鉴权 |
|---|---|---|
| 后台财务/管理 | `/api/v1/admin/credit/**` | `@SaCheckRole(value = {"SUPER_ADMIN", "FINANCE"}, mode = SaMode.OR)`（其他角色 `403 AUTH_403_001`） |
| 门店端 | `/api/v1/store/credit/**` | 类级 `@RequireStoreOwner`：非门店成员 `403 AUTH_403_003`，`STAFF` `403 AUTH_403_002`；`storeId`/`userId` 一律取服务端 `StoreContext`，请求体不得传 storeId/userId |
| 跨门店越权（IDOR） | 按账单/还款 ID 查询或操作 | 记录 `store_id != currentStoreId` → `403 AUTH_403_001` |

- 错误码全部复用 `docs/03-ENUMS-AND-ERRORS.md` CREDIT 段 + 通用 `AUTH_*` / `COMMON_*`，不新增错误码。
- 后台跨店查询属于合法管理场景，可按 `storeId` 过滤；后台操作者取 `CurrentUserContextFacade.currentUserId()`。

## 2. 授信账户管理与状态投影

### 2.1 状态投影规则（`biz_credit_account.status` + `manual_frozen` + `overdue_locked` 双/三字段）

| `overdue_locked` | `manual_frozen` | `status` 投影 |
|---|---|---|
| 1 | 0/1 | `OVERDUE_LOCKED`（保留 `manual_frozen` 原值） |
| 0 | 1 | `FROZEN` |
| 0 | 0 | `NORMAL` |

- 人工冻结：`manual_frozen=1`，`status = overdue_locked==1 ? OVERDUE_LOCKED : FROZEN`。
- 人工解冻：`manual_frozen=0`，`status = overdue_locked==1 ? OVERDUE_LOCKED : NORMAL`（**不得清除 `overdue_locked`**）。
- 逾期锁定：`overdue_locked=1`，`status='OVERDUE_LOCKED'`（保留 `manual_frozen`）。
- 逾期解封（还款/退货冲抵后已无逾期未结账单）：
  `UPDATE biz_credit_account SET status = CASE WHEN manual_frozen = 1 THEN 'FROZEN' ELSE 'NORMAL' END, overdue_locked = 0, version = version + 1 WHERE id = ? AND status = 'OVERDUE_LOCKED'`。
  即只解封 `OVERDUE_LOCKED`，存在人工冻结时恢复 `FROZEN`，否则恢复 `NORMAL`。
- 可用额度恒等式：`available_amount = total_credit - used_amount - frozen_amount`；所有额度变更均以 `SELECT ... FOR UPDATE` 锁账户行 + 条件 `UPDATE ... AND affected == 1` 完成。
- 逾期判定统一 SQL（**只用数据库日期**，禁止应用服务器日期替代）：
  `EXISTS (SELECT 1 FROM biz_credit_bill b WHERE b.account_id = ? AND b.deleted = 0 AND b.status <> 'SETTLED' AND DATE_ADD(b.due_date, INTERVAL #{graceDays} DAY) < CURDATE())`；
  `graceDays` 读 `sys_config.credit_grace_days`（默认 3）。

### 2.2 后台接口

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/v1/admin/credit/accounts` | 开户：`{ "storeId": 9301, "totalCredit": "1000.00", "remark": "..." }`；门店须存在（否则 `COMMON_404_001`）；同门店已存在账户时幂等返回既有账户（不重复调额）；初始 `available_amount=total_credit`、`status=NORMAL`、`manual_frozen=0`、`overdue_locked=0`；写 `biz_credit_ledger`（`CREDIT_ADJUST`，`change_amount=total_credit`，`idempotent_key=credit:adjust:open:{accountId}`） |
| `GET` | `/api/v1/admin/credit/accounts` | 账户列表（可选 `status` 过滤） |
| `GET` | `/api/v1/admin/credit/accounts/{storeId}` | 按门店查询账户，不存在 `404 CREDIT_404_001` |
| `POST` | `/api/v1/admin/credit/accounts/{storeId}/adjust-limit` | 调额：`{ "totalCredit": "1200.00", "requestNo": "ADJ-001", "remark": "..." }`；`requestNo` 必填 `<=64` 且仅允许 `[A-Za-z0-9_-]`（防止与开户键 `credit:adjust:open:{accountId}` 命名空间冲突）；`totalCredit >= 0` 且调整后 `available_amount >= 0`（否则 `409 CREDIT_409_003`）；条件更新 `WHERE id=? AND version=?`，失败 `409 CREDIT_409_006`；写 `CREDIT_ADJUST`（`change_amount=新总额-旧总额`，`idempotent_key=credit:adjust:{requestNo}`，重复 `requestNo` 幂等返回当前账户） |
| `POST` | `/api/v1/admin/credit/accounts/{storeId}/freeze` | 人工冻结：`{ "reason": "..." }`；置 `manual_frozen=1` 并按投影刷新 `status`；幂等 |
| `POST` | `/api/v1/admin/credit/accounts/{storeId}/unfreeze` | 人工解冻：`{ "reason": "..." }`；置 `manual_frozen=0` 并按投影刷新 `status`；不解除 `overdue_locked` |
| `GET` | `/api/v1/admin/credit/bills` | 账单列表（可选 `storeId`、`status`） |
| `GET` | `/api/v1/admin/credit/repayments` | 还款单列表（可选 `storeId`、`status`、`channel`），按 `id DESC` |
| `POST` | `/api/v1/admin/credit/repayments/{id}/approve` | 线下回单财务核销：`{ "remark": "...", "allocations": [{"billId": 1, "amount": "20.00"}] }`；`allocations` 可选（省略=默认最早到期优先）；重复审批幂等返回既有还款单（不重复核销/不重复触发钩子） |
| `POST` | `/api/v1/admin/credit/repayments/{id}/reject` | 线下回单驳回：`{ "reason": "..." }`，`reason` 必填（空白 `400 COMMON_400_001`）；仅 `PENDING + OFFLINE_TRANSFER` 可驳回；置 `status=FAILED`、`reject_reason`、`verify_by/verify_time`；重复驳回同一状态幂等返回；已 `SUCCESS` 驳回 `409 CREDIT_409_004` |
| `GET` | `/api/v1/admin/credit/ledgers?storeId=&bizType=&startTime=&endTime=&page=1&size=20` | 后台授信流水分页（只读，`SUPER_ADMIN / FINANCE`）：`bizType ∈ CreditLedgerBizType`（非法 400 `COMMON_400_001`），`startTime/endTime` 为 `yyyy-MM-dd HH:mm:ss`（匹配 `create_time`，起止倒置 400），`page ≥1`、`size 1~100`，按 `id DESC`，返回 `PageResultVo<CreditLedgerVo>`：`{ records, total, page, size }`，`CreditLedgerVo` 字段同门店端流水 `{ id, accountId, storeId, billId, orderId, repaymentId, bizType, changeAmount, usedAmountAfter, frozenAmountAfter, availableAmountAfter, bizNo, bizId, operatorId, remark, idempotentKey, createTime }` |
| `GET` | `/api/v1/admin/credit/prepay-ledgers?storeId=&bizType=&startTime=&endTime=&page=1&size=20` | 后台预存款流水分页（只读，`SUPER_ADMIN / FINANCE`）：`bizType ∈ PrepayLedgerBizType`（非法 400），其余参数/分页同授信流水，按 `id DESC`，返回 `PageResultVo<PrepayLedgerVo>`：`{ records, total, page, size }`，`PrepayLedgerVo` = `{ id, accountId, storeId, bizType, changeAmount, balanceAfter, bizId, bizNo, operatorId, remark, idempotentKey, createTime }` |

- **仅人工冻结/解冻不改额度，不写金额账本**；开户/调额及全部额度/欠款变动必须写 `biz_credit_ledger`（只增，`idempotent_key` 唯一）。
- `CreditAccountVo`：`{ id, accountNo, storeId, totalCredit, usedAmount, frozenAmount, availableAmount, status, manualFrozen, overdueLocked, lastOverdueCheck, version, createTime, updateTime }`。

## 3. 门店端接口（`/api/v1/store/credit/**`，`@RequireStoreOwner`）

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/account` | 当前门店授信账户；无额度（其中 `status` 为投影值） |
| `GET` | `/bills?status=` | 本店月结账单列表，按 `due_date ASC, id ASC` |
| `GET` | `/bills/{id}` | 账单详情（含关联订单 `orders:[{id,billId,orderId,orderNo,storeId,amount,isPaidOff}]`）；跨店 `403 AUTH_403_001` |
| `GET` | `/ledger` | 本店授信流水（`biz_credit_ledger`），按 `id DESC`，最多 200 条 |
| `GET` | `/prepay` | 本店预存款账户（无账户返回 `balance=0.00,totalIn=0.00,totalOut=0.00`） |
| `GET` | `/prepay/ledger` | 预存款流水，按 `id DESC`，最多 200 条 |
| `GET` | `/repayments?status=` | 本店还款单列表，按 `id DESC` |
| `GET` | `/repayments/{id}` | 还款单详情；跨店 `403 AUTH_403_001` |
| `POST` | `/repayments/online` | 线上还款发起：`{ "amount": "100.00", "channel": "WECHAT_JSAPI|WECHAT_APP|ALIPAY_APP", "requestNo": "REPAY-001", "openid": "..." }`；`amount > 0`（否则 `400 COMMON_400_001`）；`requestNo` 必填 `<=64`；渠道非线上/非法 `400 COMMON_400_001`；返回 `OnlineRepaymentVo`（含支付调起参数）；**严禁 `@Transactional` 内发起支付网关 HTTP** |
| `POST` | `/repayments/offline` | 线下对公回单提交：`{ "amount": "100.00", "requestNo": "REPAY-002", "receiptUrls": ["https://..."], "remark": "..." }`；`receiptUrls` 非空（最多 9 张）；创建 `channel=OFFLINE_TRANSFER`、`status=PENDING` 还款单，等待财务核销 |

- 请求幂等：`biz_credit_repayment.idempotent_key = repay:{requestNo}`（唯一）；同 `requestNo` 重复提交且 `storeId/channel/amount` 一致时返回既有还款单（不重复创建）；若 `storeId` 不同或金额/渠道不一致 → `409 CREDIT_409_004` 或 `422 CREDIT_422_001`（不得泄露他店数据）；线下驳回后需使用新 `requestNo` 重新提交。
- 账户不存在时发起还款 → `404 CREDIT_404_001`。
- `CreditRepaymentVo`：`{ id, repaymentNo, accountId, storeId, amount, channel, status, transactionId, receiptUrls, allocatedAmount, surplusAmount, requestNo, paymentId, operatorId, successTime, remark, rejectReason, verifyBy, verifyTime, createTime, updateTime }`。
- `OnlineRepaymentVo`：`{ repaymentId, repaymentNo, channel, amount, status, paymentId, paymentNo, prepayId, payParams }`。

### 3.1 线上还款支付单（payment 模块边界）

- `credit` 通过 `payment.facade.CreditRepayPaymentFacade.createPayment(CreditRepayPaymentCommand)` 发起支付：
  - `biz_payment_record.biz_type = 'CREDIT_REPAY'`；`order_id = repaymentId`；`order_no = repaymentNo`；`channel` 仅 `WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP`（严禁 `CREDIT`/`OFFLINE_TRANSFER`）；`amount` 取服务端还款单金额；`idempotent_key = pay:{repaymentNo}:{channel}:{attemptNo}`（`attemptNo = 该还款单同渠道支付单计数 + 1`）；创建支付单前必须先 `SELECT ... FOR UPDATE` 锁定 `biz_credit_repayment` 并强校验 `status == 'PENDING'`（非 `PENDING` 抛 `409 CREDIT_409_004`，防并发生成第二笔支付单）；同还款单存在 `PAYING` 支付单时复用同渠道、拒绝其他渠道（`409 PAY_409_001`）。
- 支付成功回调/主动查单补偿均经 `PaymentNotifyTxService.settlePaymentSuccess`：`casPaid` 成功且 `biz_type=CREDIT_REPAY` 时路由 `CreditRepaymentRouter` → `CreditRepaymentSpi.onRepaymentSuccess(CreditRepaymentNotify(...))` 返回 `CreditRepaymentProcessResult`（`APPLIED` / `ALREADY_SETTLED`），**同一数据库事务**内完成还款单 `SUCCESS` 与核销；`CreditRepaymentSpi` 缺失时 fail-closed `COMMON_400_003`。
- 回调幂等与重复扣款兜底：同一支付单重复回调由 `biz_notify_log` 唯一键与支付单 CAS 幂等；若某笔 `CREDIT_REPAY` 支付单扣款成功但还款单此前已 `SUCCESS`（`ALREADY_SETTLED`），严禁静默吞掉，必须在同一事务内幂等落 `PENDING` 自动退款单（`refund:late-pay:{paymentId}`、`out_refund_no={paymentNo}:late`、`biz_type=CREDIT_REPAY`）并在事务外触发原路退款+ERROR 告警；自动退款 `FAILED` 时由补偿服务先 `queryRefund` 确认旧尝试未退成功，再受控派生 `refund:late-pay:{paymentId}:{seq}` / `{paymentNo}:late:{seq}`（`seq` 从 2 起，`retry_count >= 5` 停止并 ALERT）；`PaymentRecordMapper.selectSuccessOrderPaymentsWithoutRefund` 兜底扫描仅把“同 repayment_id 更早且仍为 `SUCCESS` 且未被原路全额退回的支付单”视为异常重复（已 `REFUNDED` 的旧单绝不作为退还主支付的理由），且排除 `biz_credit_repayment.payment_id = p.id` 的实际核销主支付。
  - 短事务落 `PAYING` 支付单 → 事务外调用渠道网关 `createPay` → 短事务 CAS 回写 `prepay_id` / `markPayFailed`（与 `PaymentService` 同一事务边界原则，禁止事务内 HTTP）。

## 4. 账期切账与到期日计算

- 账单生成时机：`CreditOrderSpi.onOrderShipped(orderId, storeId, amount, shippedAt)`（订单出库发货事务内同步调用，同一事务原子完成：账户冻结转欠款 + 账单归集 + 订单绑定账单）。
- 切账基准：`sys_config.bill_cutoff_basis`，默认 `SHIPPED_AT`（Sprint 2.1 生效）：归属期 `bill_month = YearMonth.from(shippedAt)`（`YYYY-MM`）；`RECEIVED_AT` 为预留扩展（当前无收货钩子，配置为 `RECEIVED_AT` 时降级按 `shipped_at` 切账并记录 WARN，待后续接入收货事件后切换）。
- 到期日：`due_date = bill_month 的次月第 min(repay_day_of_month, 次月天数) 日`，`repay_day_of_month` 读 `sys_config.repay_day_of_month`（默认 15；非法/越界回退 15）。
  - 例：`shippedAt=2027-01-28` → `bill_month=2027-01`，`due_date=2027-02-15`；
  - 例：`shippedAt=2026-12-31` → `bill_month=2026-12`，`due_date=2027-01-15`；
  - 例：`repay_day_of_month=31` 且次月 2 月（平年）→ `due_date=次月 28 日`（月末裁剪）。
- 账单归集（幂等键 `bill:{accountId}:{billMonth}` 语义由 `UNIQUE(account_id, bill_month)` + `biz_credit_bill_order UNIQUE(order_id)` 保证）：
  1. 锁账户行 `SELECT ... FOR UPDATE`；
  2. 查 `biz_credit_bill(account_id, bill_month)` 不存在则插入（`bill_no=BILL{IdWorker}`、`status=WAIT_REPAYMENT`、`overdue_flag=0`、`due_date` 如上），存在则复用；
  3. 插入 `biz_credit_bill_order(bill_id, order_id, order_no, store_id, amount, is_paid_off=0)`；若 `order_id` 已存在则幂等返回；
  4. 更新账单 `total_amount += amount`、`unpaid_amount`（条件 `status <> 'SETTLED'`，或 `status = 'SETTLED' AND due_date >= CURDATE()`：`unpaid_amount = total_amount - paid_amount`、状态回落 `PART_PAID/WAIT_REPAYMENT`、清空 `settled_time`）；
  5. 调用 `OrderPaymentFacade.bindCreditBill(orderId, billId, billMonth)` 写 `biz_order.bill_id/bill_month`（仅 `bill_id IS NULL`，重复同值幂等）。
- 出库记账：`biz_credit_account.frozen_amount -= amount`、`used_amount += amount`、`available_amount` 不变，条件 `WHERE id=? AND frozen_amount >= amount AND deleted=0` 校验 `affected == 1`；写 `biz_credit_ledger`（`CREDIT_SHIP_DEDUCT`，`change_amount=+amount`，`order_id=orderId`，`idempotent_key=credit:ship:{orderId}`）。
- `onOrderShipped` 幂等：同一 `orderId` 重复调用检测到 `credit:ship:{orderId}` 账本直接返回，不重复扣减/不重复累加账单；当月账单若已提前 `SETTLED` 且尚未到期（`due_date >= CURDATE()`），同月后续出库单仍可追加：`total_amount += amount`，`unpaid_amount = total_amount - paid_amount`，状态回落 `PART_PAID`（`paid>0`）或 `WAIT_REPAYMENT`（`paid=0`），清空 `settled_time`，新关联行 `is_paid_off=0`，绝不动此前已结清订单的 `is_paid_off` 与已解锁佣金；已到期账单（`due_date < CURDATE()`）仍拒绝追加。

## 5. `CreditOrderSpi` 行为与错误码

| 方法 | 行为 |
|---|---|
| `freezeForConfirm(orderId, storeId, amount, confirmUserId)` | 锁账户行（`SELECT ... FROM biz_credit_account WHERE store_id=? AND deleted=0 FOR UPDATE`）；幂等键 `credit:freeze:{orderId}` 已存在直接返回 `CreditFreezeResult(existing.accountId, existing.changeAmount)`；按 §2.1 统一 SQL 在事务内重新判定逾期（命中直接抛 `409 CREDIT_409_002`，异常回滚整笔确认事务；逾期锁定标记由每日扫描/其他已提交事务持久化，绝不依赖缓存 status 放行）；`status=OVERDUE_LOCKED` → `409 CREDIT_409_002`；`status=FROZEN`/`manual_frozen=1` → `409 CREDIT_409_001`；`available_amount < amount` → `409 CREDIT_409_003`；条件 `UPDATE biz_credit_account SET frozen_amount=frozen_amount+?, available_amount=available_amount-?, version=version+1 WHERE id=? AND status='NORMAL' AND manual_frozen=0 AND overdue_locked=0 AND available_amount>=?` 校验 `affected==1`（否则 `409 CREDIT_409_006`）；写 `CREDIT_FREEZE` 账本（`change_amount=+amount`，`used/frozen/available_after` 快照，`order_id=orderId`，`operator_id=confirmUserId`，`idempotent_key=credit:freeze:{orderId}`）；返回 `CreditFreezeResult(accountId, amount)`。 |
| `releaseFrozen(orderId, reason)` | 查冻结账本 `credit:freeze:{orderId}`；若不存在（无冻结）幂等 no-op；若 `credit:unfreeze:{orderId}` 已存在幂等返回；锁账户行；条件 `UPDATE ... SET frozen_amount=frozen_amount-?, available_amount=available_amount+?, version=version+1 WHERE id=? AND frozen_amount>=?` 校验 `affected==1`；写 `CREDIT_UNFREEZE`（`change_amount=-amount`，`remark=reason`，`idempotent_key=credit:unfreeze:{orderId}`）。 |
| `onOrderShipped(orderId, storeId, amount, shippedAt)` | 幂等键 `credit:ship:{orderId}` 已存在直接返回；校验订单快照（归属门店、`settlementType=CREDIT`、`totalAmount==amount`）；锁账户行 → 冻结转欠款条件更新（`frozen_amount>=amount`）→ 写 `CREDIT_SHIP_DEDUCT` → 按 §4 生成/归集账单 → 绑定订单账单。 |

- 错误码：`CREDIT_404_001` 账户不存在；`CREDIT_409_001` 冻结；`CREDIT_409_002` 逾期锁定；`CREDIT_409_003` 额度不足；`CREDIT_409_006` 并发额度变更冲突（CAS 影响行数 != 1）。
- 仅使用 `BigDecimal`，所有金额 `setScale(2, RoundingMode.HALF_UP)`；入参金额来自订单后端 `biz_order.total_amount`，不信任任何前端金额。
- 订单侧 `OrderFulfillmentService`/`OrderCancelTxProcessor` 继续通过 `ObjectProvider<CreditOrderSpi>` 获取；`credit` 模块注册真实实现后替换测试替身，缺失 fail-closed 仍由纯单元测试覆盖。

## 6. 还款核销算法（`confirmRepayment` / 溢缴款 / 解锁 / 钩子）

适用入口：① 线下回单财务 `approve`；② 线上还款支付成功回调/主动查单补偿（`CreditRepaymentSpi`）。均在**同一数据库事务**内执行（回调路径由 `PaymentNotifyTxService` 事务传播加入）。

1. **锁还款单**：`SELECT * FROM biz_credit_repayment WHERE id=? FOR UPDATE`。
   - 已 `SUCCESS`：幂等返回（不再核销、不再写账本、不再触发钩子/预存）；
   - 非 `PENDING`（`FAILED/CLOSED`）→ `409 CREDIT_409_004`。
   - 线上回调校验 `channel == repayment.channel`、`amount == repayment.amount`、`storeId == repayment.storeId`（不符 `422 CREDIT_422_001`）；`payment_id` 为空则回填。
2. **锁账户**：`SELECT * FROM biz_credit_account WHERE id=repayment.account_id AND deleted=0 FOR UPDATE`（不存在 `404 CREDIT_404_001`）。
3. **确定冲抵顺序**：
   - 默认（无手工计划）：`SELECT * FROM biz_credit_bill WHERE account_id=? AND deleted=0 AND status <> 'SETTLED' AND unpaid_amount > 0 ORDER BY due_date ASC, id ASC FOR UPDATE`（**最早到期优先**，同到期日按 `id ASC`）；
   - 财务指定 `allocations`：`billId` 必须归属该账户（否则 `422 CREDIT_422_001`）、不得重复（`422 CREDIT_422_001`）、`amount > 0`（否则 `422 CREDIT_422_001`）、账单未结清（`409 CREDIT_409_004`）、`amount <= bill.unpaid_amount`（否则 `409 CREDIT_409_005`）、计划合计 `<= repayment.amount`（否则 `422 CREDIT_422_001`）；按财务给定顺序冲抵；未指定部分不自动追加（剩余金额全部转溢缴款）；给定 `allocations` 时仅冲抵这些账单。
4. **逐账单冲抵**（`remaining = repayment.amount`，默认模式循环至 `remaining <= 0`）：
   - `offset = min(remaining, bill.unpaid_amount)`；
   - 账户：`UPDATE biz_credit_account SET used_amount=used_amount-?, available_amount=available_amount+?, version=version+1 WHERE id=? AND deleted=0 AND used_amount>=?` 校验 `affected==1`（否则 `409 CREDIT_409_006`）；
   - 账单：`UPDATE biz_credit_bill SET paid_amount=paid_amount+?, unpaid_amount=?, status=?, settled_time=?, version=version+1, update_time=NOW() WHERE id=? AND deleted=0 AND status<>'SETTLED' AND unpaid_amount=?` 校验 `affected==1`（`newUnpaid==0` → `SETTLED` + `settled_time=NOW()`；否则 `PART_PAID`）；
   - 写 `biz_credit_ledger`：`biz_type=CREDIT_BILL_REPAY`，`change_amount=-offset`，`bill_id`、`repayment_id`、`used_amount_after/frozen_amount_after/available_amount_after`、`biz_no=repaymentNo`、`biz_id=repaymentId`、`operator_id`、`remark`，**`idempotent_key=credit:repay:{repaymentId}:{billId}`**（唯一）；
   - 仅当账单本次进入 `SETTLED`：
     - `UPDATE biz_credit_bill_order SET is_paid_off=1 WHERE bill_id=? AND is_paid_off=0`；
     - 调用 `common.spi.CreditBillSettledHook.onBillSettled(CreditBillSettledEvent(billId, accountId, storeId, billMonth, orderIds))`（`orderIds` 取自 `biz_credit_bill_order`；无实现时跳过；**`PART_PAID` 不置 `is_paid_off`、不触发钩子**）。
   - `remaining -= offset`；`allocated += offset`。
5. **溢缴款转预存款**：`surplus = remaining`（`>0` 时）：
   - `UPDATE/INSERT biz_prepay_account`（`balance += surplus`、`total_in += surplus`、`version+1`，缺失则创建）；
   - 写 `biz_prepay_ledger`：`biz_type=RECHARGE`、`change_amount=+surplus`、`balance_after`、`biz_id=repaymentId`、`biz_no=repaymentNo`、`idempotent_key=prepay:in:REPAY_OVERPAY:{repaymentId}`（唯一）。
6. **更新还款单**：`status=SUCCESS`、`allocated_amount=allocated`、`surplus_amount=surplus`、`success_time`、`transaction_id`（线上）、`payment_id`（线上）、`verify_by/verify_time`（线下）、`remark`（线下），条件 `WHERE id=? AND status='PENDING'` 校验 `affected==1`。
7. **逾期解封**：按 §2.1 统一 SQL 查询该账户是否仍有逾期未结账单；若无，在 `status='OVERDUE_LOCKED'` 时执行投影解封 SQL（存在 `manual_frozen=1` → `FROZEN`，否则 `NORMAL`；`overdue_locked=0`）。
8. 事务提交后（回调路径随支付事务提交）方可对外体现成功；任何一步失败整体回滚。

### 6.1 线下还款单审核细节
- 提交：仅 `@RequireStoreOwner`；`channel=OFFLINE_TRANSFER`、`status=PENDING`；`receipt_urls` 存 JSON 数组；同一 `requestNo` 幂等返回既有单。
- 财务审核角色 `SUPER_ADMIN/FINANCE`；`approve` 只接受 `channel=OFFLINE_TRANSFER AND status=PENDING`（`SUCCESS` 幂等返回；其他状态 `409 CREDIT_409_004`）；`reject` 必填 `reason`，置 `status=FAILED`、`reject_reason`、`verify_by`、`verify_time`。
- 并发重复审批：`SELECT ... FOR UPDATE` 串行化，后到请求看到 `SUCCESS` 幂等返回，核销账本/预存/钩子仅执行一次。

## 7. 预存款与 `CreditFacade`（供后续 return / dist / 后台模块调用）

`credit.facade.CreditFacade` 接口：

```java
PrepayAccountSnapshot depositToPrepay(PrepayDepositCommand command);
PrepayAccountSnapshot getPrepayAccount(Long storeId);
List<PrepayLedgerSnapshot> listPrepayLedgers(Long storeId);
ReturnOffsetResult offsetReturnAgainstOrderBill(ReturnOffsetCommand command);
```

- `PrepayDepositCommand(storeId, amount, bizType(PrepayLedgerBizType), bizId, bizNo, operatorId, remark, idempotentKey)`：
  - `amount > 0`；幂等键 `idempotentKey` 必填且唯一（重复键幂等返回当前账户，不重复入账）；
  - 锁/创建 `biz_prepay_account`（`SELECT ... FOR UPDATE`；缺失时先 `INSERT IGNORE` 再锁），`balance += amount`、`total_in += amount`、`version+1`；写 `biz_prepay_ledger`（正数 `change_amount`，`balance_after`）。仅允许正向入账类型（`RECHARGE/OFFLINE_VERIFY_REFUND/ADJUST`）。
- `offsetReturnAgainstOrderBill(ReturnOffsetCommand(returnId, orderId, storeId, amount, operatorId, remark))`：
  - 用途：赊销退货审核完成后冲抵原订单所属账单欠款，**严禁出现负欠款**；已结清或超出部分转入门店预存款。
  - 幂等键 `credit:return:{returnId}`（`CREDIT_RETURN_OFFSET` 账本；重复调用返回既有结果）；`amount > 0`。
  - 算法：
    1. 锁账户行（按 `storeId`，缺失则直接全额转预存款？无账户时无赊销欠款 → `offset=0`，全额转预存；若 `orderId` 无 `biz_credit_bill_order` 关联同样 `offset=0`）；
    2. 查 `biz_credit_bill_order(order_id=orderId)`；若存在则锁 `biz_credit_bill` 行 `FOR UPDATE`；
    3. 订单剩余可冲抵本金 = `max(0, bill_order.amount - SUM(-change_amount WHERE order_id=? AND biz_type='CREDIT_RETURN_OFFSET'))`；
    4. 若账单 `status == 'SETTLED'` → `offset=0`（已结清部分全额转预存）；
       否则 `offset = min(amount, 订单剩余可冲抵本金, bill.unpaid_amount)`（`unpaid_amount` 不足部分不产生负欠款，超出部分转预存）；
    5. `offset > 0`：账户 `used_amount -= offset`、`available_amount += offset`（条件 `used_amount >= offset`，`affected==1`）；账单 `total_amount -= offset`、`unpaid_amount -= offset`（若 `newUnpaid==0` → `SETTLED` + `settled_time`；否则保持 `PART_PAID`/`WAIT_REPAYMENT`）；写 `CREDIT_RETURN_OFFSET`（`change_amount=-offset`，`order_id`、`bill_id`、`biz_id=returnId`、`idempotent_key=credit:return:{returnId}`）；若账单结清则置 `is_paid_off=1` 并触发 `CreditBillSettledHook`；执行逾期解封判断；
    6. `prepayAmount = amount - offset`（`>0` 时）调用 `depositToPrepay`：`bizType=RECHARGE`、`bizId=returnId`、`bizNo="RETURN:"+returnId`、`idempotent_key=prepay:in:CREDIT_RETURN_OVERPAY:{returnId}`、`remark="赊销退货冲抵后剩余转预存款"`；
    7. 返回 `ReturnOffsetResult(returnId, orderId, storeId, billId, offsetAmount, prepayAmount, billUnpaidAfter)`。
- `PrepayAccountSnapshot(id, storeId, balance, totalIn, totalOut, version)`；`PrepayLedgerSnapshot(...)` 对应 `biz_prepay_ledger` 字段。

## 8. SPI / 事件边界与调度

### 8.1 SPI / 事件
| 接口 | 实现方 | 说明 |
|---|---|---|
| `common.spi.CreditOrderSpi` | `credit`（`CreditOrderSpiImpl`） | 见 §5；由 order 模块 `ObjectProvider` 获取 |
| `common.spi.CreditRepaymentSpi` | `credit`（`CreditRepaymentSpiImpl`） | `onRepaymentSuccess(CreditRepaymentNotify)`；`CreditRepaymentNotify` 追加 `bizId`（=repaymentId）与 `storeId` 字段 |
| `common.spi.CreditBillSettledHook` | 由后续 `dist` 模块实现（当前可选，无实现跳过） | `onBillSettled(CreditBillSettledEvent bill event)`：账单进入 `SETTLED` 时在核销事务内同步调用；`PART_PAID` 不触发 |
| `payment.facade.CreditRepayPaymentFacade` | `payment` | `createPayment(CreditRepayPaymentCommand)` 供 credit 发起 `CREDIT_REPAY` 支付（见 §3.1） |
| `credit.facade.CreditFacade` | `credit` | 见 §7 |
| `credit.facade.CreditMaintenanceFacade` | `credit` | 供 `job` 调度：`int scanOverdueAccounts()`、`int sendRepaymentReminders()` |

- 依赖方向新增 `credit -> payment`（仅依赖 `payment.facade`，禁止 `payment.service/mapper/entity`）；同步更新 `docs/02-ARCHITECTURE.md §2.1` 与 `ArchitectureGuardTest` 允许依赖表。
- `credit` 不依赖 `return`/`dist`/`sfa` 内部实现；`job` 只调用 `credit.facade.CreditMaintenanceFacade`。

### 8.2 调度任务（`PlatformMaintenanceScheduler`，GET_LOCK + finally RELEASE_LOCK）
| 任务 | 锁名 | 触发 | 行为 |
|---|---|---|---|
| `runCreditOverdueScan()` | `job:credit-overdue-scan` | 每日 00:05 `cron = "0 5 0 * * ?"`（Asia/Shanghai） | ① 标记 `biz_credit_bill.overdue_flag=1`（`status <> 'SETTLED' AND DATE_ADD(due_date, INTERVAL grace_days DAY) < CURDATE()`）；② 对存在逾期未结账单且 `overdue_locked=0` 的账户条件更新 `overdue_locked=1, status='OVERDUE_LOCKED', last_overdue_check=NOW()`（保留 `manual_frozen`）；③ 新锁定账户写 `biz_notify_log` 通知门店老板与归属业务员（脱敏）|
| `runCreditRepayRemind()` | `job:credit-repay-remind` | 每日 08:00 `cron = "0 10 8 * * ?"`（Asia/Shanghai） | 扫描未结清且 `unpaid_amount > 0` 账单：`DATEDIFF(due_date, CURDATE()) = 3` → `T-3`；`DATEDIFF = 0` → `T-0`；`DATE_ADD(due_date, INTERVAL grace_days DAY) < CURDATE()` → `OVERDUE`；每个账单同时通知门店老板 + 归属业务员（`salesman_id` 非空时）|

- 提醒/锁定通知均写 `biz_notify_log`：`biz_type='CREDIT'`、`biz_id=bill.id`（锁定通知为 `accountId`）、`channel='IN_APP'`、`status='PENDING'`；`receiver_type='STORE_OWNER'|'SALESMAN'`、`receiver_id` 为对应用户ID、`receiver_phone_mask` 为 `MaskUtils.maskPhone` 脱敏值（无手机号则 NULL，**严禁存明文手机号**）；`content` 仅含脱敏账单摘要（账单号/账期/金额/到期日，不含手机号/密钥）。
- 幂等键：
  - 催收提醒 owner：`credit:remind:{billId}:{stage}:{YYYY-MM-DD}`（`stage ∈ T-3|T-0|OVERDUE`，日期取数据库 `CURDATE()`）；
  - 催收提醒 salesman：`credit:remind:{billId}:{stage}:{YYYY-MM-DD}:SALESMAN`；
  - 逾期锁定通知 owner：`credit:overdue:{accountId}:{YYYY-MM-DD}`，salesman 追加 `:SALESMAN`。
  唯一键冲突幂等忽略，同一账单同阶段同日仅通知一次。

## 9. 错误码汇总（全部复用 `docs/03`）

| 错误码 | 场景 |
|---|---|
| `CREDIT_404_001` | 授信账户不存在（开户查询/调额/冻结/解冻/还款发起/出库记账等） |
| `CREDIT_409_001` | 授信账户已冻结，无法赊销下单（`status=FROZEN`/`manual_frozen=1` 且未逾期） |
| `CREDIT_409_002` | 授信账户已逾期锁定（`status=OVERDUE_LOCKED` 或确认瞬间重新判定逾期） |
| `CREDIT_409_003` | 可用授信额度不足（冻结额度不足/调额后可用额度为负） |
| `CREDIT_409_004` | 账单已结清或状态不允许该操作（非 PENDING 还款审批/驳回、已结清账单指定冲抵、还款单重复参数冲突） |
| `CREDIT_409_005` | 还款金额超过待还金额（财务指定冲抵金额 > 账单 `unpaid_amount`） |
| `CREDIT_409_006` | 并发额度变更冲突，请重试（条件 UPDATE 影响行数 != 1） |
| `CREDIT_422_001` | 还款冲抵计划无效（账单归属不符/重复账单/金额非法/计划合计超还款金额/线上回调信息与还款单不一致） |
| `COMMON_400_001` | 请求参数非法（金额<=0、渠道不支持、requestNo 空白等） |
| `COMMON_404_001` | 资源不存在（门店不存在、还款单不存在） |
| `AUTH_403_001` | 后台角色不足或跨门店越权（IDOR） |
| `AUTH_403_002` | 门店 `STAFF` 访问仅 `OWNER` 可用的赊销/账单/还款接口（`@RequireStoreOwner`） |
| `PAY_*` | 线上还款支付单创建/回调沿用 payment 域错误码（如 `PAY_422_001`、`PAY_409_001`、`PAY_404_001`） |

## 10. 幂等键 / 账本汇总

| 表/动作 | `idempotent_key` | 说明 |
|---|---|---|
| 授信账本-冻结 | `credit:freeze:{orderId}` | `CREDIT_FREEZE` |
| 授信账本-释放冻结 | `credit:unfreeze:{orderId}` | `CREDIT_UNFREEZE` |
| 授信账本-出库转欠款 | `credit:ship:{orderId}` | `CREDIT_SHIP_DEDUCT` |
| 授信账本-账单还款核销 | `credit:repay:{repaymentId}:{billId}` | `CREDIT_BILL_REPAY`（负数） |
| 授信账本-退货冲抵 | `credit:return:{returnId}` | `CREDIT_RETURN_OFFSET`（负数，一退货单一次） |
| 授信账本-开户初始额度 | `credit:adjust:open:{accountId}` | `CREDIT_ADJUST` |
| 授信账本-人工调额 | `credit:adjust:{requestNo}` | `CREDIT_ADJUST` |
| 预存款账本-还款溢缴款 | `prepay:in:REPAY_OVERPAY:{repaymentId}` | `RECHARGE` |
| 预存款账本-退货冲抵剩余 | `prepay:in:CREDIT_RETURN_OVERPAY:{returnId}` | `RECHARGE` |
| 预存款账本-通用入账 | 调用方传入（`prepay:in:{bizType}:{bizId}` 风格） | `depositToPrepay` |
| 还款单-请求幂等 | `repay:{requestNo}` | `UNIQUE(idempotent_key)` + `UNIQUE(request_no)` |
| 还款支付单 | `pay:{repaymentNo}:{channel}:{attemptNo}` | `biz_payment_record.idempotent_key` |
| 催收提醒/逾期通知 | 见 §8.2 | `biz_notify_log.idempotent_key` |
