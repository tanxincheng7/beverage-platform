# docs/api/return.md — 售后退货 / 破损仅退款滚动接口契约（Sprint 2 / Task 2.2）

> 状态：滚动契约（Sprint 2 Task 2.2，2026-12-31）。表名/列名以 `V1__init.sql` + `V7__s2_return_extension.sql` 为准；`V1`~`V6` 未改动。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串（`setScale(2, HALF_UP)`）；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`；请求头 `satoken`。
> 范围：整箱退货（`RETURN_GOODS`）、破损仅退款（`DAMAGE_REFUND`）、买赠累计差分扣减与赠品欠款、良品/报损分流入仓、四路退款结算、`OrderReturnCompletedHook` / `CreditReturnOffsetSpi` / `ReturnRefundCompletedHook` 边界。**不包含**佣金扣回具体策略（Task 2.3 `dist` 通过 `OrderReturnCompletedHook` 接入）、SFA 打卡。

## 0. V7 增量（纯追加，不改 V1~V6）

| 变更 | 原因 |
|---|---|
| `biz_return_order.gift_refund_mode VARCHAR(24) NULL` | 文档契约所需的买赠退货处理方式：`RETURN_GIFT` / `DEDUCT_REFUND`（V1 表缺失该列） |
| `biz_return_order.manual_refund_voucher_no VARCHAR(64) NULL` | 线下人工退回（`MANUAL_REFUND`）财务录入的网银退款回单号/流水号 |
| `biz_return_item.refund_deduct_type VARCHAR(24) NULL` | 赠品行处理标记：`GIFT_RETURNED`（退回赠品不扣钱）；普通主品行可空 |
| `biz_return_gift_debt.operator_id BIGINT NULL` | 赠品欠款手动标记 `PAID/OFFSET` 的操作人审计字段 |
| 索引 `idx_return_order_order_status (order_id, status)` | 按订单聚合历史/占用退货箱数（防超退与累计差分） |

> `biz_return_order.version`、`biz_return_order.refund_type/refund_id/audit_*/received_*/complete_time`、`biz_return_item.dispose_type`、`biz_return_gift_debt.idempotent_key/paid_amount/status/offset_ref` 等 V1 既有列直接复用，不重复添加。

## 1. 鉴权矩阵

| 动作 / 接口 | 登录 / 角色 | 说明 |
|---|---|---|
| 门店提交售后、查询本店售后、撤回 `PENDING` | `@RequireStoreMember`（当前门店 `StoreContext.currentStoreId`） | 跨店订单/售后单 `403 ORDER_403_001`（提交他店订单）或 `403 RETURN_403_001`（查询/撤回他店退货单）；`WAIT_PAY`/`WAIT_OWNER_CONFIRM`/`CANCELLED`/`REFUNDED` 等不允许状态 → `409 RETURN_409_001` |
| 后台售后列表/详情 | `SUPER_ADMIN` / `ADMIN` / `WAREHOUSE` / `FINANCE` | 只读 |
| 审核通过 / 驳回 | `SUPER_ADMIN` / `ADMIN` | 驳回原因必填（`audit_remark`） |
| `RETURN_GOODS` 仓库确认收货分流入库 | `SUPER_ADMIN` / `WAREHOUSE` | **普通 `ADMIN` 不可执行**（职责分离，`403 AUTH_403_001`） |
| 线下对公已核销单售后结算（`PREPAY` / `MANUAL_REFUND`） | `SUPER_ADMIN` / `FINANCE` | 普通 `ADMIN`/`WAREHOUSE`/门店不可执行（`403 AUTH_403_001`） |
| 赠品欠款列表 / 标记 `PAID` / `OFFSET` | `SUPER_ADMIN` / `FINANCE` | 留 `operator_id`、`offset_ref`、`remark` 审计 |

- 所有门店归属一律取服务端 `StoreContext`；`storeId`/`userId` 不得由请求体传入或信任。
- 后台操作人取 `StpUtil.getLoginIdAsLong()`。

## 2. 售后退货单状态机

```mermaid
stateDiagram-v2
    [*] --> PENDING: 门店提交售后申请（锁订单行防超退）
    PENDING --> APPROVED: 后台审核通过（后端重算金额/累计赠品差分）
    PENDING --> REJECTED: 后台驳回（驳回原因必填）
    PENDING --> CANCELLED: 门店撤回（释放占用箱数）
    APPROVED --> GOODS_RECEIVED: RETURN_GOODS 仓库确认收货（逐项 GOOD_STOCK/SCRAP_STOCK）
    APPROVED --> COMPLETED: DAMAGE_REFUND 无需收货，进入四路退款结算完成
    GOODS_RECEIVED --> COMPLETED: RETURN_GOODS 四路退款结算完成
    COMPLETED --> [*]
    REJECTED --> [*]
    CANCELLED --> [*]
```

- 允许提交售后的订单状态：`PAID_WAIT_PICK`、`PICKING`、`SHIPPED`、`RECEIVED`、`COMPLETED`；其余状态 `409 RETURN_409_001`。
- **未出库订单限制**：`RETURN_GOODS` 仅允许 `SHIPPED`/`RECEIVED`/`COMPLETED`（已实际出库）订单提交，`PAID_WAIT_PICK`/`PICKING` 未出库订单提交 `RETURN_GOODS` → `409 RETURN_409_001`；未出库订单仅支持 `DAMAGE_REFUND` 等仅退款售后，且完结时**严禁调用 `returnGoodIn`/`returnScrapIn`**，必须按本次退回数量（全单退清按全部明细剩余锁库，含赠品）调用 `WarehouseStockFacade.releaseStocks` 将 `locked_qty` 释放回 `available_qty`。
- **开票反向保护**：订单存在 `SUBMITTED`/`PROCESSING`/`ISSUED` 有效开票申请时，提交或审核通过退货均 `409 RETURN_409_001`（提示：`SUBMITTED/PROCESSING` 请财务驳回开票申请；`ISSUED` 请财务先录入红字发票执行红冲 `POST /api/v1/admin/invoices/{id}/red-flush` 后再申请售后）。
- **在途售后拦截履约**：订单存在 `PENDING`/`APPROVED`/`GOODS_RECEIVED` 在途售后单时，`startPicking`/`ship` 均 `409 ORDER_409_001`；出库仅按明细剩余可发数量 `qty - refunded_qty` 扣减锁定库存，若剩余可发为 0 阻断出库。
- 审核通过 / 仓库收货 / 财务结算 / 线上退款回调完成等后续状态流转入口，均在锁定订单行后重新校验订单状态仍处于上述允许集合（且排除 `CANCELLED/REFUNDING/REFUNDED`），否则 `409 RETURN_409_001`，防止订单在退货 `PENDING` 期间被取消后凭空退款/入预存。
- 反向保护：订单存在 `PENDING/APPROVED/GOODS_RECEIVED` 在途退货，或存在 `COMPLETED` 售后单/已发生售后退款（`refunded_amount > 0`）时，`PAID_WAIT_PICK` 订单禁止门店自助取消/秒退（`OrderCancelTxProcessor` 锁订单行后校验 → `409 ORDER_409_001`，引导走后台售后处理）；仅在售后退货处于 `PENDING` 且被门店撤回（`CANCELLED`）/被驳回（`REJECTED`）、占用释放且无其他售后记录时，方可恢复自助取消。
- 赊销订单售后范围：仅 `SHIPPED/RECEIVED/COMPLETED`（已完成出库并生成月结账单 `biz_credit_bill_order`）允许提交售后与赊销账单冲抵；`PAID_WAIT_PICK/PICKING` 未出库赊销单不允许提交售后（`409 RETURN_409_001`），应通过老板取消释放冻结额度，避免未出库先入预存又重复扣减冻结额度的双重记账。
  - 对公已核销 `PAID_WAIT_PICK` 单（`OFFLINE_TRANSFER + VERIFIED`）禁止自助秒退（Sprint 1 铁律），只能走本售后流程，由财务选择 `PREPAY` 或 `MANUAL_REFUND` 完结。
- 订单主状态保护：
  - 售后期间**不修改订单主状态为 `REFUNDING`**（避免触发 Sprint 1 条件 (c) 误退全额），也**绝不写入 `cancel_type='SELF_INSTANT_REFUND'`**。
  - 部分退货/破损部分退款完成后保留原履约状态（如 `PAID_WAIT_PICK/PICKING/SHIPPED/RECEIVED/COMPLETED`），**严禁改成 `REFUNDED`**。
  - 仅当「整单全部主品明细累计退货箱数 == 原下单箱数」且「订单无其他 `PENDING/APPROVED/GOODS_RECEIVED` 在途退货」时，在最后一笔退货完成事务内将订单推进为 `REFUNDED`，并写 `cancel_type='AFTER_SALE_REFUND'`、`cancel_time`、`completed_time`。
- 状态更新一律条件 `UPDATE ... WHERE id=? AND status=? AND version=?`（或 `WHERE id=? AND status=?`）并校验 `affected == 1`。

## 3. 接口清单

### 3.1 门店端（`/api/v1/store/returns`，`@RequireStoreMember`）

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/v1/store/returns` | 提交售后申请（明细/金额/运费/赠品扣减全部后端重算） |
| `GET` | `/api/v1/store/returns?status=` | 本店售后单列表（`id DESC`） |
| `GET` | `/api/v1/store/returns/{id}` | 售后单详情（含 `items`、`giftDebts`）；他店 `403 RETURN_403_001` |
| `POST` | `/api/v1/store/returns/{id}/cancel` | 门店撤回 `PENDING` 申请 → `CANCELLED`（释放占用箱数）；非 `PENDING` `409 RETURN_409_001` |

#### `POST /api/v1/store/returns` 请求体
```json
{
  "orderId": "810001",
  "returnType": "RETURN_GOODS",
  "reason": "滞销退货",
  "description": "整箱未开封",
  "evidenceImages": ["https://example.com/evidence-1.jpg"],
  "giftRefundMode": "DEDUCT_REFUND",
  "items": [{ "orderItemId": "820001", "qty": 2 }]
}
```
- `returnType ∈ RETURN_GOODS | DAMAGE_REFUND`；
- `items` 仅接受原订单 `item_type='NORMAL'` 明细行，`qty >= 1` 且 `orderItemId` 必须属于该订单（不存在/赠品行/重复行 → `400 COMMON_400_001`）；
- `DAMAGE_REFUND` 必须 `evidenceImages` 非空（否则 `422 RETURN_422_001`），且**无需退货入库**；
- `giftRefundMode` 可选：`RETURN_GIFT` | `DEDUCT_REFUND`；`DAMAGE_REFUND` 禁止搭配 `RETURN_GIFT`（`422 RETURN_422_002`，破损仅退款只能 `DEDUCT_REFUND`）；当本次退货导致买赠门槛被打破且需要新增赠品扣减时必填（否则 `422 RETURN_422_002`）；非法取值 `400 COMMON_400_001`；`RETURN_GOODS + RETURN_GIFT` 的 `biz_return_gift_deduct.deduct_amount` 延迟到仓库确认收货（`confirmGoodsReceived`）才累计，审核通过但未收货/驳回/撤回期间不得更新 `D0`；
- 并发防超退：事务内 `SELECT * FROM biz_order WHERE id=? AND deleted=0 FOR UPDATE` 锁订单行，在 `READ_COMMITTED` 下统计 `biz_return_item JOIN biz_return_order` 中该订单 `status IN ('PENDING','APPROVED','GOODS_RECEIVED','COMPLETED')` 的占用箱数，校验 `历史已通过/已完成箱数 + 占用箱数 + 本次申请箱数 <= 原订单明细 qty`，否则 `409 RETURN_409_002`。

#### 响应 `ReturnOrderVo`
`{ id, returnNo, orderId, storeId, userId, returnType, status, wholeOrder, reason, description, evidenceImages, goodsRefundAmount, freightRefundAmount, giftDeductAmount, actualRefundAmount, giftDebtAmount, refundType, refundId, giftRefundMode, manualRefundVoucherNo, auditBy, auditTime, auditRemark, receivedBy, receivedTime, completeTime, createTime, updateTime, items: [ReturnItemVo], giftDebts: [GiftDebtVo] }`
 `ReturnItemVo`：`{ id, returnId, orderItemId, skuId, itemType, qty, unitPrice, refundAmount, disposeType, refundDeductType, imageUrls }`
 `GiftDebtVo`：`{ id, orderId, returnId, returnNo, storeId, giftLineId, debtAmount, paidAmount, status, offsetRef, remark, operatorId, createTime, updateTime }`

### 3.2 后台售后（`/api/v1/admin/returns`）

| 方法 | 路径 | 角色 | 说明 |
|---|---|---|---|
| `GET` | `/api/v1/admin/returns?status=&orderId=&storeId=` | `SUPER_ADMIN/ADMIN/WAREHOUSE/FINANCE` | 列表 |
| `GET` | `/api/v1/admin/returns/{id}` | 同上 | 详情 |
| `POST` | `/api/v1/admin/returns/{id}/approve` | `SUPER_ADMIN/ADMIN` | 审核通过：`{ "remark": "同意退货" }`；重新计算金额/赠品累计差分并落库；`RETURN_GOODS` 停留 `APPROVED`，`DAMAGE_REFUND` 进入四路退款结算（可能直接 `COMPLETED` 或等待财务/渠道回调） |
| `POST` | `/api/v1/admin/returns/{id}/reject` | `SUPER_ADMIN/ADMIN` | 驳回：`{ "reason": "超出售后期" }`（`reason` 必填，空白 `400 COMMON_400_001`）→ `REJECTED` |
| `POST` | `/api/v1/admin/returns/{id}/receive` | `SUPER_ADMIN/WAREHOUSE` | 仅 `RETURN_GOODS + APPROVED`：`{ "items": [{ "returnItemId": 1, "disposeType": "GOOD_STOCK" }, { "returnItemId": 2, "disposeType": "SCRAP_STOCK" }] }`；必须覆盖该退货单**每一条** `biz_return_item`（含退回赠品行）且 `disposeType ∈ GOOD_STOCK/SCRAP_STOCK`，否则 `400 COMMON_400_001`；逐项调用 `WarehouseStockFacade.returnGoodIn`（增加良品 `physical_qty/available_qty`）或 `returnScrapIn`（仅增加 `scrap_qty`，不污染可售库存），幂等 `bizNo = returnNo + ":" + returnItemId`（库存流水唯一键 `stock:{RETURN_GOOD_IN|RETURN_SCRAP_IN}:{bizNo}:{warehouseId}:{skuId}`）；→ `GOODS_RECEIVED`，随后进入四路退款结算 |
| `POST` | `/api/v1/admin/returns/{id}/offline-settle` | `SUPER_ADMIN/FINANCE` | 仅 `OFFLINE_TRANSFER` 订单且状态已就绪（`DAMAGE_REFUND=APPROVED` / `RETURN_GOODS=GOODS_RECEIVED`）且 `ActualRefund > 0`：`{ "refundType": "PREPAY" \| "MANUAL_REFUND", "manualRefundVoucherNo": "BANK-20261231-001", "remark": "已网银退回" }`；`MANUAL_REFUND` 必须提供 `manualRefundVoucherNo`（否则 `400 COMMON_400_001`）；重复结算幂等返回既有 `COMPLETED` 单 |
| `POST` | `/api/v1/admin/returns/{id}/retry-refund` | `SUPER_ADMIN/FINANCE` | 受控重试线上售后退款（旧 `FAILED` 行保留审计）：先调用渠道 `queryRefund` 查询旧失败尝试单号，若渠道实际已成功则直接收敛旧单为 `SUCCESS`（绝不再发新退款）；仅确认 `NOT_FOUND/CLOSED/ABNORMAL` 未成功后派生新尝试 `out_refund_no = returnNo + ":R" + attemptSeq`、`idempotent_key = refund:{returnId}:ORIGINAL:{attemptSeq}`（首次后续 attemptSeq 从 2 起）；累计已退上限仅统计 `PENDING/PROCESSING/SUCCESS`（排除 `FAILED/CLOSED`）；`approve`/`receive` 幂等重试同样走该派生逻辑 |
| `GET` | `/api/v1/admin/returns/gift-debts?status=&storeId=&orderId=` | `SUPER_ADMIN/FINANCE` | 赠品欠款列表（`UNPAID/OFFSET/PAID`） |
| `POST` | `/api/v1/admin/returns/gift-debts/{id}/settle` | `SUPER_ADMIN/FINANCE` | 手动标记：`{ "status": "PAID" \| "OFFSET", "offsetRef": "收款流水/冲抵单号", "remark": "..." }`；仅 `UNPAID` 可流转（`PAID/OFFSET`），`paid_amount=debt_amount`、记录 `offset_ref/remark/operator_id`；同状态重复幂等返回既有记录，其他状态 `409 RETURN_409_001` |

## 4. 后端重算金额与累计差分公式

所有金额只读取 `biz_order` / `biz_order_item` 后端快照，**绝不信任前端金额/单价/折扣/权限字段**。

### 4.1 主品累计差分（防舍入漂移）

对本次申请的每条主品 `biz_order_item`（`item_type='NORMAL'`，行金额 `P = line_amount`，原箱数 `Q = qty`）：
- `prevQty`、`prevRefunded`：该明细行在**历史已审核通过/已收货/已完成**（`APPROVED/GOODS_RECEIVED/COMPLETED`，排除当前退货单）退货明细中的累计箱数与累计 `refund_amount`；
- 本次申请 `deltaQty`（`prevQty + deltaQty <= Q`）：

```
targetRefund = round(P * (prevQty + deltaQty) / Q, 2, HALF_UP)
lineRefund   = targetRefund - prevRefunded
MainRefund   = Σ lineRefund
```

- 例：`P=100.00, Q=3`，分 3 次各退 1 箱：`33.33`、`33.34`、`33.33`，累计精确 `100.00`（零 1 分误差）；
- 申请/审核时金额写入 `biz_return_item.refund_amount` 与 `biz_return_order.goods_refund_amount`；驳回/撤回不计入历史。

### 4.2 运费退还铁律

```
wholeOrder = returnType == RETURN_GOODS
             AND 所有主品明细的 (历史已通过/完成 qty + 本次 qty) == 原下单 qty
FreightRefund = (wholeOrder AND 该订单历史退货从未退过运费(freight_refund_amount > 0 不存在))
                ? order.freight_amount : 0.00
```

- 任何**部分退货**与**`DAMAGE_REFUND`** 一律 `FreightRefund = 0.00`；同一订单运费最多退一次。

### 4.3 买赠累计差分与赠品欠款（docs/02 §6）

仅当订单存在 `biz_order_item.item_type='GIFT'` 且 `gift_rule_id` 非空时计算；规则参数读取 `biz_promo_gift_rule`（通过 `PromoGiftFacade.getRule(ruleId)`，不信任前端）：
- 赠品行 `giftLine`：原赠品箱数 `G0 = giftLine.qty`、参考正价 `giftRefPrice = giftLine.gift_ref_price`，`E0 = G0 * giftRefPrice`；
- 适用主品集合 `M`：规则 `main_sku_id IS NULL` → 全部 `NORMAL` 行；否则 `sku_id == main_sku_id` 的 `NORMAL` 行；
- `A0 = Σ line_amount(M)`、`Q0 = Σ qty(M)`；
- `A_n = max(0, A0 - Σ(历史已通过/完成主品退货 refund_amount + 本次主品 refund_amount))`；
- `Q_n = max(0, Q0 - Σ(历史已通过/完成主品退货 qty + 本次主品 qty))`；
- `Entitled_n`：
  - `FULL_AMOUNT_GIFT`（满额送）：`A_n >= threshold_amount ? E0 : 0`；
  - `BUY_X_GIFT_Y`（买X送Y）：`X=threshold_qty, Y=gift_qty`；`per_tier=1` → `units = floor(Q_n / X) * Y`，`per_tier=0` → `units = (Q_n >= X ? Y : 0)`；`max_gift_qty>0` 时封顶；`units = min(units, G0)`；`Entitled_n = units * giftRefPrice`；
- `CumulativeDeduct_n = max(0, E0 - Entitled_n)`（相对原下单应享额度的累计应扣，单调不减）；
- `D0 = biz_return_gift_deduct.deduct_amount WHERE order_id=? AND gift_line_id=?`（无记录为 `0.00`）；
- `NewDeductRaw = max(0, CumulativeDeduct_n - D0)`（本次新增应扣，保证同一赠品不重复扣）；
- 若 `NewDeductRaw > 0` 且 `giftRefundMode` 为空 → `422 RETURN_422_002`；
- 按 `giftRefundMode` 处理：
  - `RETURN_GIFT`：`CashDeduct = 0.00`；自动生成退回赠品行 `qty = min(ceil(NewDeductRaw / giftRefPrice), 剩余未退赠品箱数)`（`refund_amount=0.00`、`refund_deduct_type='GIFT_RETURNED'`），仓库收货时必须选择 `GOOD_STOCK`/`SCRAP_STOCK` 入仓；`RETURN_GOODS` 场景下仅在仓库确认收货后才更新 `biz_return_gift_deduct.deduct_amount = CumulativeDeduct_n, last_mode='RETURN_GIFT'`（审核通过未收货前不更新）；
  - `DEDUCT_REFUND`：`CashDeduct = NewDeductRaw`；更新 `biz_return_gift_deduct.deduct_amount = CumulativeDeduct_n, last_mode='DEDUCT_REFUND'`；
  - 未选模式且 `NewDeductRaw == 0`：`CashDeduct = 0`。
- 汇总：
  - `gift_deduct_amount = Σ CashDeduct`；
  - `available = MainRefund + FreightRefund`；
  - `ActualRefund = max(0, available - Σ CashDeduct)`（`setScale(2, HALF_UP)`，最低 `0.00`）；
  - `gift_debt_amount = max(0, Σ CashDeduct - available)`；
  - 按赠品行顺序以 `available` 依次覆盖 `CashDeduct`，超出部分为每行 `debt_i`，满足 `debt_i > 0` 时写 `biz_return_gift_debt`：`return_id/return_no/order_id/store_id/gift_line_id/debt_amount=debt_i/paid_amount=0.00/status='UNPAID'/idempotent_key='giftdebt:{returnId}:{giftLineId}'`（`UNIQUE(idempotent_key)`）；**绝不产生负退款**（`ActualRefund >= 0`）。
- 上述赠品扣减/欠款写入在**审核通过**时落库；`PENDING` 阶段仅预览不写欠款/不更新累计扣减；同一退货单幂等键防重。

**示例**
1. 未破门槛（`D=0`）：满 100 送 1（`gift_ref_price=10`，`per_tier=0`），原单主品 20 箱 × 10.00=200.00、赠品 1 箱；退 1 箱后 `A_n=190.00 >= 100` → `Entitled_n=10.00`，`CumulativeDeduct_n=0`，`NewDeduct=0`，无扣减。
2. 破门槛选 `RETURN_GIFT`：买 10 送 1（`gift_ref_price=10`），原单主品 10 箱×10.00、赠品 1 箱；退 1 箱 → `Q_n=9`，`Entitled_n=0`，`CumulativeDeduct_n=10.00`，`NewDeductRaw=10.00`；`RETURN_GIFT` → 自动增加赠品退回 1 箱、`CashDeduct=0`、`ActualRefund=MainRefund=10.00`、无欠款；`deduct_amount=10.00, last_mode=RETURN_GIFT`。
3. 破门槛选 `DEDUCT_REFUND` 后再次部分退货不二次扣：接上例改选 `DEDUCT_REFUND`，首单 `CashDeduct=10.00`、`ActualRefund=max(0,10-10)=0.00`、`deduct_amount=10.00`；紧接着第二次退 1 箱，历史已通过 `Q` 使 `GiftDeduct_n` 仍为 `10.00`，`D0=10.00` → `NewDeductRaw=0.00` → `ActualRefund=10.00`，同一赠品不二次扣。
4. 欠款保护：满 100 送 1（`gift_ref_price=20`），原单主品 10 箱×1.00=10.00、赠品 1 箱（`E0=20.00`）；退 1 箱 → `MainRefund=1.00`，`Q_n=9` 破门槛 `CumulativeDeduct=20.00`，选 `DEDUCT_REFUND` → `ActualRefund=max(0,1.00-20.00)=0.00`，`gift_debt_amount=19.00`，写 `biz_return_gift_debt(debt_amount=19.00, status='UNPAID')`；财务标记 `PAID/OFFSET` 后 `paid_amount=19.00`、记录 `operator_id`。

## 5. 四路退款结算分流

就绪状态：`DAMAGE_REFUND` 为 `APPROVED`；`RETURN_GOODS` 为 `GOODS_RECEIVED`。按以下优先级路由（同一事务完成状态流转，HTTP/外部调用严格在事务外）：

| 路由 | 条件 | 行为 | `refund_type` |
|---|---|---|---|
| 0 元完成 | `ActualRefund == 0.00`（全被赠品扣减吃完 / 主品本身 0 元） | 不调用任何支付/预存/赊销接口；直接 `COMPLETED` + 更新订单 `refunded_amount` 上限保护 + 触发 `OrderReturnCompletedHook` | `null` |
| 赊销冲抵 | `order.settlement_type='CREDIT'`（`pay_channel='CREDIT'`） | **事务内**调用 `CreditReturnOffsetSpi.offsetReturnAgainstOrderBill(returnId, orderId, storeId, ActualRefund, operatorId, remark)`（credit 委托 `CreditFacade.offsetReturnAgainstOrderBill`：未结清冲抵账单欠款并释放额度，已结清/超出自动转入 `biz_prepay_account`，绝不产生负欠款）→ `COMPLETED` + 订单 `refunded_amount` 累加（原子上限 `refunded_amount + ActualRefund <= paid_amount`，否则 `409 RETURN_409_002`）+ `OrderReturnCompletedHook` | `CREDIT_RELEASE` |
| 对公已核销 | `order.pay_channel='OFFLINE_TRANSFER'`（`offline_verify_status='VERIFIED'`） | 审核/收货后停留就绪状态等待财务；财务调用 `POST /api/v1/admin/returns/{id}/offline-settle`：`PREPAY` → 事务内调用 `CreditReturnOffsetSpi.depositToPrepay(storeId, ActualRefund, PrepayLedgerBizType.OFFLINE_VERIFY_REFUND, bizId=returnId, bizNo=returnNo, operatorId, remark, idempotentKey='prepay:in:OFFLINE_VERIFY_REFUND:{returnId}')`；`MANUAL_REFUND` → 校验并记录 `manual_refund_voucher_no`；两种均 → `COMPLETED` + 订单 `refunded_amount` 累加（原子上限）+ `OrderReturnCompletedHook` | `PREPAY` / `MANUAL_REFUND` |
| 线上原路 | `WECHAT_JSAPI` / `WECHAT_APP` / `ALIPAY_APP` | 就绪事务内：**先原子预占退款上限** `UPDATE biz_order SET refunded_amount = refunded_amount + ? WHERE id=? AND refunded_amount + ? <= paid_amount`（失败 `409 RETURN_409_002`），置 `refund_type='ORIGINAL'`，保持就绪状态；**事务提交后**由非事务编排层解析支付单并调用 `OrderRefundTriggerSpi.triggerRefund`（传入明确 `paymentId`、`returnId`、`bizType=RETURN_GOODS/DAMAGE_REFUND`、`idempotencyKey='refund:{returnId}:ORIGINAL'`、`refundBizNo=returnNo + ":R"`、精确部分退款金额 `ActualRefund`）；渠道同步成功或异步回调成功后由 `PaymentNotifyTxService.settleRefundSuccess` → `ReturnRefundCompletedHook` → 订单侧完成 `COMPLETED` + 触发 `OrderReturnCompletedHook`（**不再重复累加订单 `refunded_amount`**） | `ORIGINAL` |

- 订单 `refunded_amount` 原子上限：`UPDATE biz_order SET refunded_amount = refunded_amount + #{amount}, version = version + 1 WHERE id = #{id} AND deleted = 0 AND refunded_amount + #{amount} <= paid_amount`，影响行数必须 `== 1`，否则 `409 RETURN_409_002`。线上路由在就绪事务内预占，其他路由在完成事务内累加。
- 部分退款不得把订单状态改为 `REFUNDED`；`PaymentNotifyTxService.settleRefundSuccess` 仅在 `refund.returnId IS NULL AND order.status='REFUNDING'` 时调用 `markRefundCompleted`（整单自助秒退），售后退货退款（`returnId != null`，`biz_type IS RETURN_GOODS/DAMAGE_REFUND`）只调用 `ReturnRefundCompletedHook`。
- 线上就绪态重试：`approve`（`DAMAGE_REFUND + APPROVED + refund_type=ORIGINAL`）与 `receive`（`RETURN_GOODS + GOODS_RECEIVED + refund_type=ORIGINAL`）幂等重试时重新返回线上退款触发数据；`RefundService.triggerAfterSaleRefund` 对已存在 `SUCCESS` 退款直接返回，对 `PENDING/PROCESSING` 沿原尝试幂等推进；若旧尝试为 `FAILED`（`CLOSED` 为终态不再自动重试），先调用渠道 `queryRefund` 查询旧 `out_refund_no`，渠道实际 `SUCCESS` 则直接收敛旧单为 `SUCCESS`（绝不重复退款），`PROCESSING` 则标记处理中等补偿，仅确认 `NOT_FOUND/CLOSED/ABNORMAL` 才派生新尝试 `out_refund_no=returnNo+":R"+attemptSeq`、`idempotent_key=refund:{returnId}:ORIGINAL:{attemptSeq}` 并保留旧 `FAILED` 行审计；亦可通过后台 `POST /api/v1/admin/returns/{id}/retry-refund` 受控重试。
- 售后完成 `COMPLETED` 时若整单主品全部退清且无其他在途退货，订单置 `REFUNDED`（`cancel_type='AFTER_SALE_REFUND'`）；否则保留原履约状态。

## 6. 赠品欠款处置

- 新增欠款行仅在审核通过且 `Σ CashDeduct > MainRefund + FreightRefund` 时写入（`UNPAID`），`idempotent_key='giftdebt:{returnId}:{giftLineId}'`，绝不出现负退款金额。
- 后台 `SUPER_ADMIN/FINANCE` 可查询列表并手动标记：
  - `UNPAID → PAID`（已收款）或 `UNPAID → OFFSET`（已冲抵，`offsetRef` 记录来源单号）；
  - 条件更新 `WHERE id=? AND status='UNPAID'`，写 `paid_amount=debt_amount`、`operator_id`、`offset_ref`、`remark`；已为目标状态幂等返回，其他终态 `409 RETURN_409_001`。

## 7. SPI / 事件边界（防循环依赖）

- 依赖方向：`order` **不得导入 `credit` / `payment` / `dist`**；`credit` 已依赖 `order.facade`（`CreditOrderSpi` 等），故退货相关跨模块调用全部经 `common.spi`：

| 接口（`common.spi`） | 实现方 | 说明 |
|---|---|---|
| `CreditReturnOffsetSpi` | `credit`（`CreditReturnOffsetSpiImpl`，内部委托 `CreditFacade.offsetReturnAgainstOrderBill` 与 `CreditFacade.depositToPrepay`） | `void offsetReturnAgainstOrderBill(CreditReturnOffsetCommand command)`；`void depositToPrepay(CreditPrepayDepositCommand command)`；`CreditPrepayDepositCommand` 复用 `PrepayLedgerBizType`（`OFFLINE_VERIFY_REFUND` / `RECHARGE`） |
| `OrderReturnCompletedHook` | 由 Task 2.3 `dist` 实现（当前可无实现） | `void onReturnCompleted(OrderReturnCompletedEvent event)`；事件字段：`orderId, returnId, returnMainAmount(=goods_refund_amount), orderMainPaidAmount(=order.goods_amount), fullOrderReturn(boolean), completedAt`；完成事务内同步按 `orderedStream()` 调用全部实现，无实现为空列表不报错，**不吞异常**（异常向上抛出回滚事务） |
| `ReturnRefundCompletedHook` | `order`（`ReturnRefundCompletedHookImpl`） | payment 在线上退款成功（同步或回调）同一事务内调用 `onReturnRefundCompleted(ReturnRefundCompletedEvent(returnId, orderId, refundId, bizType, refundAmount, successTime))`，订单侧幂等完成退货单 `COMPLETED` 并触发佣金钩子 |
| `OrderRefundTriggerSpi`（扩展） | `payment`（`RefundTriggerSpiImpl`） | `OrderRefundRequest` 追加可选字段 `paymentId/returnId/bizType/idempotentKey`（保留原 6 参构造兼容自助秒退）；新增 `Long resolvePaidPaymentId(Long orderId, String payChannel)` 供 order 显式解析支付单ID；`triggerRefund` 对售后请求要求明确 `paymentId` 并使用传入 `idempotentKey/bizType/returnId`；`RefundCreateCommand` 追加 `returnId` 落 `biz_refund_record.return_id` |

- `product.facade.PromoGiftFacade` 追加只读 `GiftRuleInfo getRule(Long ruleId)`，供 order 读取买赠规则参数用于累计差分计算（不跨模块直接访问 product mapper/entity）。
- ArchUnit：不新增 `order -> credit/payment/dist` 依赖边；`credit -> order` 与 `payment -> order` 方向保持不变。

## 8. 错误码（复用 `docs/03 §3.2 RETURN` + 通用码）

| 错误码 | 场景 |
|---|---|
| `RETURN_404_001` | 售后退货单不存在 |
| `RETURN_403_001` | 无权操作该退货单（跨门店查询/撤回） |
| `RETURN_409_001` | 退货单状态不允许该操作（撤回/审核/收货/结算状态不符） |
| `RETURN_409_002` | 退货数量超过可退数量 / 退款金额超过可退上限（原子 `refunded_amount + ActualRefund <= paid_amount` 失败） |
| `RETURN_422_001` | 破损理赔必须上传凭证照片（`DAMAGE_REFUND` 且 `evidenceImages` 为空） |
| `RETURN_422_002` | 赠品退货处理方式未选择（破门槛且 `giftRefundMode` 为空） |
| `ORDER_403_001` | 门店对非本店订单提交售后（IDOR） |
| `COMMON_400_001` | 参数非法（`items` 为空/重复/非本单主品行、`disposeType` 非法或未覆盖全部明细、`MANUAL_REFUND` 缺回单号等） |
| `AUTH_403_001` | 后台角色矩阵不允许（普通 ADMIN 仓库收货/财务打款等） |

## 9. 幂等键汇总

| 场景 | 幂等键 |
|---|---|
| 赠品欠款 | `giftdebt:{returnId}:{giftLineId}`（`biz_return_gift_debt.idempotent_key`） |
| 线上售后退款单 | `refund:{returnId}:ORIGINAL`（`biz_refund_record.idempotent_key`）；`out_refund_no = returnNo + ":R"` |
| 对公售后退预存 | `prepay:in:OFFLINE_VERIFY_REFUND:{returnId}`（`biz_prepay_ledger.idempotent_key`） |
| 赊销退货冲抵 | `credit:return:{returnId}` / 超额转预存 `prepay:in:CREDIT_RETURN_OVERPAY:{returnId}`（Task 2.1 已实现） |
| 退货入库库存流水 | `stock:{RETURN_GOOD_IN|RETURN_SCRAP_IN}:{returnNo}:{returnItemId}:{warehouseId}:{skuId}` |
