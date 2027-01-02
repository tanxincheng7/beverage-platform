# docs/api/order.md — order 订单域滚动接口契约（Sprint 1 / Task 1.4）

> 状态：滚动契约（Sprint 1 Task 1.4，2026-12-30）。表名/列名以 `V1__init.sql` + `V3__s1_order_extension.sql` 为准；`V1`/`V2` 未改动。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串（`setScale(2, HALF_UP)`）；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`；请求头 `satoken`。
> 范围：购物车/一键再来一单、自助下单、模式 A 业务员代下单、`PAID_WAIT_PICK` vs `PICKING` 并发互斥、自助秒退、人工改派换仓、三种配送出库、三联送货单数据、15 天自动收货与超时关单、`OrderPaymentFacade`。**不包含**真实支付渠道（Task 1.5）、赊销账本（Sprint 2）、售后退货/赠品欠款（Sprint 2）、佣金（Sprint 2）。

## 0. V3 增量列（仅追加，不改 V1/V2）

| 变更 | 说明 |
|---|---|
| `biz_order.reassign_seq INT NOT NULL DEFAULT 0` | 改派序号；改派幂等单号 `bizNo = orderNo + ":reassign:" + nextSeq` |
| `biz_order.auto_receive_at DATETIME NULL` | 自动收货时间 = `shipped_at + auto_receive_days`（默认 15 天） |
| `biz_order.print_count INT NOT NULL DEFAULT 0` | 三联送货单打印次数（`PICKING/SHIPPED` 状态下原子 +1） |
| `biz_order.pick_by BIGINT NULL` | 开始配货操作人（同操作人重复点击视为幂等） |
| `biz_order.logistics_no VARCHAR(64) NULL` | 第三方物流单号（`THIRD_PARTY_LOGISTICS` 必填） |
| `biz_order.driver_name VARCHAR(64) NULL` / `driver_plate VARCHAR(32) NULL` | 自有货车司机/车牌（可选） |
| `biz_order.delivery_proof_url VARCHAR(255) NULL` | 自有货车签收单回传凭证 |
| `biz_order.share_token VARCHAR(64) NULL` | 模式 A 代下单分享确认令牌 |
| 索引 `idx_order_auto_receive (status, auto_receive_at)` | 自动收货任务扫描 |

## 1. 订单状态机转换表（全部条件 UPDATE 校验 `affected == 1`）

| 当前状态 | 动作 / 接口 | 目标状态 | 副作用与约束 |
|---|---|---|---|
| — | 自助下单（现结）`POST /api/v1/store/orders` | `WAIT_PAY` | 后端重算价格/赠品/运费；原子锁库（主品+赠品）；`lock_expire_time = now + assisted_order_lock_hours` |
| — | 模式 A 代下单（现结）`POST /api/v1/sfa/orders/assisted` | `WAIT_PAY` | 同上，`source=ASSISTED`，`salesman_id=当前业务员` |
| — | 模式 A 代下单（赊销）`POST /api/v1/sfa/orders/assisted` | `WAIT_OWNER_CONFIRM` | 锁库 + 生成 `share_token` 与小程序确认载荷；不冻结额度 |
| `WAIT_PAY` | `OrderPaymentFacade.markPaid`（线上支付成功，Task 1.5 调用） | `PAID_WAIT_PICK` | 写 `pay_time`/`paid_amount`/`pay_channel`；更新门店 `last_order_at` |
| `WAIT_PAY` | `OrderPaymentFacade.markOfflineVerifying` | `WAIT_PAY`（`offline_verify_status=WAIT_VERIFY`） | 对公回单待财务核销；**超时关单必须跳过此状态** |
| `WAIT_PAY` | `OrderPaymentFacade.markOfflineVerified`（财务核销） | `PAID_WAIT_PICK` | 写 `offline_verify_status=VERIFIED/offline_verify_time/offline_verify_by/pay_time/paid_amount`；更新 `last_order_at`；此后禁止自助秒退 |
| `WAIT_OWNER_CONFIRM` | 老板确认赊销 `POST /api/v1/store/orders/{id}/confirm-credit`（仅 `OWNER` + 分享令牌） | `PAID_WAIT_PICK`（**直达，不经 `WAIT_PAY`**） | 记录 `owner_confirm_user_id/time/ip`；事务内调用 `CreditOrderSpi.freezeForConfirm` 二次校验 `status=='NORMAL'` 且额度足额并原子冻结；写 `credit_account_id/credit_frozen_amount`；更新 `last_order_at`；SPI 未实现 → `COMMON_400_003` |
| `WAIT_PAY` / `WAIT_OWNER_CONFIRM` | 老板取消 / 超时关单 `cancelExpiredOrders` | `CANCELLED` | `cancel_type = USER_CANCEL / TIMEOUT_CANCEL`；释放锁定库存（主品+赠品）；不涉及资金退款；超时关单跳过 `OFFLINE_TRANSFER + WAIT_VERIFY`；**`OFFLINE_TRANSFER + WAIT_VERIFY` 待财务核销期间老板主动取消返回 `409 ORDER_409_001`**（待核销/核销后不可取消，财务驳回 `REJECTED` 后恢复可取消/可超时关单）；取消事务提交后经 `OrderPaymentCancellationHook` 尽力调用渠道 `closeOrder`，若客户仍用既有 prepay 完成支付则由 payment 自动原路退款（订单保持 `CANCELLED`） |
| `WAIT_OWNER_CONFIRM` | 老板拒绝（同取消接口） | `CANCELLED` | 释放锁定库存 |
| `PAID_WAIT_PICK` | 仓库开始配货 `POST /api/v1/admin/orders/{id}/start-picking` | `PICKING` | CAS `WHERE status='PAID_WAIT_PICK' AND version=?`，写 `pick_time`/`pick_by`；同操作人重复点击已 `PICKING` 幂等返回 |
| `PAID_WAIT_PICK` | 老板自助秒退 `POST /api/v1/store/orders/{id}/cancel`（仅 `OWNER`） | 线上支付 → `REFUNDING`；赊销 → `CANCELLED` | 存在 `PENDING/APPROVED/GOODS_RECEIVED` 在途售后退货单 → `409 ORDER_409_001` 拦截；`OFFLINE_TRANSFER + VERIFIED` → `409 ORDER_409_003` 硬拦截；线上支付事务内释放锁定库存并**事务外**调用 `OrderRefundTriggerSpi`（无实现则保持 `REFUNDING` 待退款，**禁止自动回滚成 `PAID_WAIT_PICK`/`PICKING`**）；赊销事务内释放库存 + `CreditOrderSpi.releaseFrozen`（无需资金退款） |
| `PAID_WAIT_PICK` | 人工改派换仓 `POST /api/v1/admin/orders/{id}/reassign-warehouse` | `PAID_WAIT_PICK` | `reassign_seq + 1` 生成唯一 `bizNo=orderNo:reassign:{seq}`；`WarehouseStockFacade.reassignOrderStock` 释放原仓锁定 + 新仓锁库（任一不足整体回滚）；更新 `warehouse_id` |
| `PICKING` | 出库发货 `POST /api/v1/admin/orders/{id}/ship` | `SHIPPED` | 校验配送信息；`deductOutStocks`（主品+赠品）；写 `shipped_time`、`auto_receive_at=shipped_at+auto_receive_days`、物流/司机字段；赊销单调用 `CreditOrderSpi.onOrderShipped` |
| `SHIPPED` | 门店确认收货 `POST /api/v1/store/orders/{id}/confirm-receive` | `RECEIVED` | 写 `received_time` |
| `SHIPPED` | 自有货车签收回传 `POST /api/v1/admin/orders/{id}/confirm-delivery` | `RECEIVED` | 仅 `OWN_DELIVERY`；写 `delivery_proof_url`、`received_time` |
| `SHIPPED` | `autoReceiveExpiredOrders(now)` | `RECEIVED` | 扫描 `auto_receive_at <= now`，逐单 CAS |
| `REFUNDING` | `OrderPaymentFacade.markRefundCompleted` | `REFUNDED` | 写 `refunded_amount` |
| `PICKING` 及之后 | 老板取消（秒退） | 拒绝 | `409 ORDER_409_002`（引导走售后） |
| 任意其他非法动作 | — | 拒绝 | `409 ORDER_409_001` 订单状态不允许该操作 |

- **`PAID_WAIT_PICK` vs `PICKING` 并发互斥**：`start-picking` 与 `cancel`（秒退）均以 `WHERE status='PAID_WAIT_PICK' AND version=?` 的单调 CAS 更新竞争，恰好一方 `affected==1` 成功，另一方 `affected==0` 后在 `READ_COMMITTED` 下复查最新状态：配货胜出时秒退返回 `ORDER_409_002`，秒退胜出时配货返回 `ORDER_409_001`。

## 2. 跨模块 SPI（`common.spi`，严禁循环依赖）

| 接口 | 实现方 | 用途 |
|---|---|---|
| `StoreLastOrderUpdater.updateLastOrderAt(storeId, orderTime)` | `customer`（`StoreLastOrderUpdaterImpl`） | 支付成功/赊销确认后更新 `biz_store.last_order_at`（仅当大于原值），供 90 天公海判断 |
| `CreditOrderSpi`（`freezeForConfirm` / `releaseFrozen` / `onOrderShipped`） | Sprint 2 `credit` 模块真实实现（`CreditOrderSpiImpl`，契约见 `docs/api/credit.md` §5） | 赊销确认时事务内锁账户并重新执行逾期判定（统一 DB SQL），二次校验 `status=='NORMAL'` 且可用额度足额并条件 CAS 冻结，返回 `CreditFreezeResult(creditAccountId, frozenAmount)`；取消时释放冻结（幂等）；出库时冻结转欠款并按 `shipped_at` 切账生成/归集月结账单与绑定订单。order 通过 `ObjectProvider` 获取：**无实现时 fail-closed 抛 `COMMON_400_003`，严禁静默伪造通过**（纯单元测试 `OrderSpiAbsenceUnitTest` 覆盖） |
| `OrderPaymentCancellationHook.onOrderCancelled(orderId)` | Task 1.5 `payment` 模块 | 订单取消事务提交后调用，尽力对仍 `PAYING` 的线上支付单调用渠道 `closeOrder`；严禁在事务内调用，迟到支付由 payment 自动原路退款 |
| `OrderRefundTriggerSpi.triggerRefund(OrderRefundRequest)` + `resolvePaidPaymentId(orderId, payChannel)` | Task 1.5 `payment` 模块 | 线上支付订单在 `PAID_WAIT_PICK` 自助秒退后，事务提交后触发原路退款；无实现时订单保持 `REFUNDING` 待退款。Sprint 2 Task 2.2 扩展 `OrderRefundRequest`（可选 `paymentId/returnId/bizType/idempotentKey`）供售后退货/破损理赔复用，并新增 `resolvePaidPaymentId` 供 order 显式解析原支付单ID。**禁止在事务内发起任何 HTTP 调用** |
| `StoreOwnershipProvider.getSalesmanId(storeId)` | `customer`（`StoreOwnershipProviderImpl`） | 模式 A 代下单校验门店归属当前业务员 |
| `ProductSkuQueryFacade`（扩展最小只读） | `product`（`ProductSkuQueryFacadeImpl`） | `getSkuBasic(skuId)` 商品基础快照；`isAreaAllowed(skuId, provinceCode, cityCode)` 区域可售判定（供购物车/再来一单过滤） |

### `OrderPaymentFacade`（`order.facade`，供 Task 1.5 `payment` 回调）
- `OrderPaymentSnapshot getOrderForPayment(Long orderId)` — 订单支付快照（`orderId, orderNo, storeId, status, settlementType, payChannel, offlineVerifyStatus, goodsAmount, freightAmount, totalAmount, paidAmount, lockExpireTime`）；不存在 `404 ORDER_404_001`。
- `OrderPaymentSnapshot lockOrderForPayment(Long orderId)` — Task 1.5 追加：事务内 `SELECT ... FROM biz_order WHERE id=? FOR UPDATE` 锁定订单行并返回最新快照（不存在 `404 ORDER_404_001`），用于支付发起/回调入账/取消互斥。
- `void markPaid(Long orderId, String payChannel, BigDecimal paidAmount, String thirdTxnNo)` — 仅 `WAIT_PAY`；金额必须等于 `total_amount`（否则 `409 ORDER_409_005`）；CAS → `PAID_WAIT_PICK`，写 `pay_time/paid_amount/pay_channel`，更新 `last_order_at`；重复调用同状态幂等返回。
- `void markOfflineVerifying(Long orderId)` — 仅 `WAIT_PAY` 且 `pay_channel=OFFLINE_TRANSFER`；置 `offline_verify_status=WAIT_VERIFY`（幂等）。
- `void markOfflineVerified(Long orderId, Long operatorId)` — 仅 `WAIT_PAY` 且 `offline_verify_status=WAIT_VERIFY`；CAS → `PAID_WAIT_PICK`，写 `offline_verify_status=VERIFIED/offline_verify_time/offline_verify_by/pay_time/paid_amount`，更新 `last_order_at`。
- `void markRefundCompleted(Long orderId, BigDecimal refundAmount)` — 仅 `REFUNDING`；CAS → `REFUNDED`，写 `refunded_amount`。
- `void markOfflineRejected(Long orderId)` — Task 1.5 追加：仅 `WAIT_PAY` 且 `offline_verify_status=WAIT_VERIFY`；CAS 置 `offline_verify_status=REJECTED`（订单仍为 `WAIT_PAY`，可重新提交回单或改用线上支付，恢复可被超时关单/主动取消处理）。
- `void bindCreditBill(Long orderId, Long billId, String billMonth)` — Sprint 2 Task 2.1 追加：赊销出库切账后绑定订单所属月结账单（仅 `bill_id IS NULL` 时 CAS 写入；同账单重复调用幂等，已绑定其他账单 → `409 ORDER_409_001`）。

## 3. 购物车（Redis Hash `cart:{storeId}`，TTL 30 天，归属取服务端当前门店，忽略任何请求中 storeId）

- 存储：Hash field=`skuId`，value=`qty`；所有写操作刷新 TTL 30 天；门店来自 `StoreContext.currentStoreId`，跨门店互不可见（防 IDOR）。
- `GET /api/v1/store/cart` — 实时过滤（SKU/SPU `ON_SHELF` + 区域可售 + 非赠品专用 `is_gift_only=0`）并调用 `ProductPricingFacade.calculatePrice` 重算：响应 `CartVo { items: [CartItemVo], goodsAmount, wholesalePriceVisible }`；`CartItemVo(skuId, skuName, boxQty, qty, unitPrice, priceType, lineAmount)`；不可售/下架/赠品专用 SKU 不出现在列表（但仍保留在 Redis）；门店 `auth_status != APPROVED` 时 `unitPrice/lineAmount/goodsAmount = null`（防扒价后端脱敏），`wholesalePriceVisible=false`。
- `POST /api/v1/store/cart/items` — `{ "skuId": 8001, "qty": 2 }`：`qty >= 1`（否则 `400 COMMON_400_001`）；校验 SKU 存在/上架/非赠品专用/区域可售（赠品专用 `is_gift_only=1` → `422 PRODUCT_422_004`、不可售 `422 PRODUCT_422_001`、下架 `409 PRODUCT_409_001`、不存在 `404 PRODUCT_404_001`）；同 SKU 数量以 Redis **`HINCRBY` 原子累加**（并发不丢箱数），单 SKU 购物车总箱数上限 `9999`，超限原子回滚后返回 `400 COMMON_400_001`。
- `PUT /api/v1/store/cart/items/{skuId}` — `{ "qty": 5 }`：直接设置数量（`1 <= qty <= 9999`，否则 `400 COMMON_400_001`）；不在购物车 `404 ORDER_404_002`（购物车项不存在）；写入前复用加购校验（存在/上架/非 `is_gift_only=1`/区域可售），防止写入会被 `GET /cart` 静默丢弃或不可售的脏项。
- `DELETE /api/v1/store/cart/items/{skuId}` — 删除单项；`DELETE /api/v1/store/cart` — 清空。
- 鉴权：`@RequireStoreMember`。购物车项不存在错误码：`ORDER_404_002`（购物车项不存在）。

## 4. 门店端订单接口（`/api/v1/store/orders/**`，`@RequireStoreMember`；门店归属一律取 `StoreContext.currentStoreId`）

### 4.1 `POST /api/v1/store/orders`（自助下单：现结 / 门店 OWNER 自助赊销）
- 请求体：`{ "items": [{"skuId":8001,"qty":2}], "deliveryType": "OWN_DELIVERY", "settlementType": "CASH|CREDIT", "payChannel": "OFFLINE_TRANSFER", "freightTemplateId": 123, "expectedPayableAmount": "120.00", "receiverName": "...", "receiverPhone": "...", "receiverAddress": "...", "remark": "..." }`
  - `items` 不能为空；`deliveryType ∈ THIRD_PARTY_LOGISTICS|OWN_DELIVERY|STORE_PICKUP`；`settlementType` 可选，缺省 `CASH`；
  - `settlementType=CASH`（缺省）：`payChannel` 必填且 `∈ WECHAT_JSAPI|WECHAT_APP|ALIPAY_APP|OFFLINE_TRANSFER`（禁止 `CREDIT`）；`freightTemplateId` 可选（缺省运费 `0.00`，传入时由 `FreightFacade` 计算，`STORE_PICKUP` 固定 `0.00`）；收货人字段缺省用门店联系信息；订单进入 `WAIT_PAY`；
  - `settlementType=CREDIT`（**仅当前门店成员 `OWNER` 可用**）：`STAFF` 调用返回 `403 AUTH_403_002`；`payChannel` 忽略并服务端强制写 `CREDIT`；其余价格/赠品/运费/锁库/`expectedPayableAmount` 校验与现结一致；
    - 事务内调用 `CreditOrderSpi.freezeForConfirm(orderId, storeId, totalAmount, userId)`（二次校验授信账户 `status=NORMAL`、`manual_frozen=0`、`overdue_locked=0`、无逾期未结清账单且可用额度足额并原子冻结，写 `CREDIT_FREEZE` 只增账本）；
    - 成功后订单**直接为 `PAID_WAIT_PICK`（不经过 `WAIT_PAY`）**：回写 `credit_account_id`、`credit_frozen_amount`、`paid_amount=totalAmount`、`pay_time`、`owner_confirm_user_id`、`owner_confirm_time`，并更新 `biz_store.last_order_at`；
    - 授信冻结失败（`409 CREDIT_409_002` 逾期锁定 / `409 CREDIT_409_001` 人工冻结 / `409 CREDIT_409_003` 额度不足等）→ 抛错触发**整事务回滚**：刚生成的订单/明细/锁库记录/授信流水全部撤销，库存不泄漏；
    - `CreditOrderSpi` 缺失时 fail-closed `400 COMMON_400_003`；快速失败不落单。
- 处理（全部后端重算，绝不信任前端金额/单价/运费）：
  1. 门店 `auth_status != APPROVED` → `400 STORE_400_001`；
  2. `ProductPricingFacade.validatePurchaseRules`（上架/区域/MOQ/混批/赠品不可单卖）；
  3. 逐行 4 级价格重算 `calculatePrices` + 赠品 `PromoGiftFacade.calculateGifts`（赠品行 `unit_price=0`、`gift_ref_price` 快照）；
  4. `WarehouseFacade.matchWarehouse(store.province, store.city)` 默认选仓；
  5. `totalAmount = goodsAmount + freightAmount`（无折扣，折扣=0；`HALF_UP` 2 位）；若传 `expectedPayableAmount` 且与后端 `totalAmount` 不等 → `409 ORDER_409_005`；
  6. 生成 `orderNo = "ORD" + id`；原子锁库 `WarehouseStockFacade.lockStocks(warehouseId, 主品+赠品合并, orderNo, userId)`，任一库存不足整体回滚（`409 WAREHOUSE_409_002`）；
  7. 写 `biz_order`（`source=SELF`, `offline_verify_status=NOT_REQUIRED`, 价格/赠品/门店/收货人快照, `lock_expire_time = now + assisted_order_lock_hours`）与 `biz_order_item`（主品行 + GIFT 行）：
     - 现结：`settlement_type=CASH`, `pay_channel` 为请求真实渠道, `status=WAIT_PAY`；
     - 赊销（仅 OWNER）：`settlement_type=CREDIT`, `pay_channel=CREDIT`, `status=PAID_WAIT_PICK`，随后 `CreditOrderSpi.freezeForConfirm` 冻结并回写 `credit_account_id/credit_frozen_amount/paid_amount/pay_time/owner_confirm_user_id/owner_confirm_time` 与 `biz_store.last_order_at`；冻结失败整事务回滚（订单、明细、锁库、账本均撤销）。
- 响应 `data`：`StoreOrderDetailVo`。
- 错误码：`STORE_400_001`、`PRODUCT_404_001/409_001/422_001~004`、`WAREHOUSE_409_002`、`ORDER_409_005`、`COMMON_400_001`、`COMMON_400_003`、`AUTH_403_002`（非 OWNER 自助赊销）、`CREDIT_404_001/409_001/409_002/409_003`（授信账户不存在/冻结/逾期锁定/额度不足，整单回滚）。

### 4.2 查询
- `GET /api/v1/store/orders?status=` — 当前门店订单列表（`source` 不限），`StoreOrderSummaryVo[]`（`id, orderNo, status, source, settlementType, deliveryType, warehouseId, goodsAmount, freightAmount, totalAmount, paidAmount, giftRefAmount, gross? , payChannel, offlineVerifyStatus, createTime, shippedTime, autoReceiveAt, lockExpireTime, cancelType`）。
- `GET /api/v1/store/orders/page?status=&page=1&size=20` — 当前门店订单**分页**列表（`@RequireStoreMember`，严格按服务端 `currentStoreId` 过滤，跨门店不可见；支持 `status` 筛选，非法 `status` → 400 `COMMON_400_001`；`page ≥ 1`、`size 1~100` 默认 20），按 `id DESC`，返回 `PageResultVo<StoreOrderSummaryVo>`：`{ records, total, page, size }`。
- `GET /api/v1/store/orders/{id}` — 详情（含 `items` 主品与 GIFT 行全部快照字段、`deliverySlip` 元信息中的物流/司机字段、`ownerConfirm*`）；非本店订单 → `403 ORDER_403_001`（IDOR）。
- `POST /api/v1/store/orders/preview-freight` — 门店端运费试算预览（`@RequireStoreMember`；门店须 `APPROVED` 否则 `400 STORE_400_001`）：
  - 请求体：`{ "items": [{"skuId": 8001, "qty": 2}], "deliveryType": "STORE_PICKUP|OWN_DELIVERY|THIRD_PARTY_LOGISTICS", "freightTemplateId": 123 }`（仅接受 `skuId+qty`，忽略任何前端金额字段；`freightTemplateId` 可选，缺省与下单口径一致运费 `0.00`）；
  - 后端按 4 级价重算 `goodsAmount`，并调用 `FreightFacade` 使用门店档案省/市与配送方式计算 `freightAmount`：**`STORE_PICKUP` 固定 `0.00`**；`OWN_DELIVERY`/`THIRD_PARTY_LOGISTICS` 传入 `freightTemplateId` 时按模板（FIXED/FREE/BY_AMOUNT + region_rules 省/市覆盖）计算；
  - 响应 `data`：`FreightPreviewVo { goodsAmount, freightAmount, totalAmount, deliveryType }`（`totalAmount = goodsAmount + freightAmount`，HALF_UP 2 位；不落库、不锁库）。

### 4.3 `POST /api/v1/store/orders/{id}/cancel`（仅 `OWNER`，`@RequireStoreOwner`）
- 非本店 → `403 ORDER_403_001`。
- `WAIT_PAY` / `WAIT_OWNER_CONFIRM`：CAS → `CANCELLED`（`cancel_type=USER_CANCEL`）+ 释放锁定库存（主品+赠品）。
- `PAID_WAIT_PICK`：
  - `OFFLINE_TRANSFER` 且 `offline_verify_status=VERIFIED` → **`409 ORDER_409_003`**；
  - `settlement_type=CREDIT`：CAS → `CANCELLED`（`cancel_type=SELF_INSTANT_REFUND`）+ 释放库存 + `CreditOrderSpi.releaseFrozen`（SPI 缺失则 `COMMON_400_003` 且不改变状态）；
  - 线上支付（`WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP`）：CAS → `REFUNDING`（`cancel_type=SELF_INSTANT_REFUND`）+ 事务内释放锁定库存（按 orderNo 生成释放幂等单号 `orderNo + ":cancel"`）；事务提交后调用 `OrderRefundTriggerSpi.triggerRefund`（`refundBizNo = orderNo + ":cancel"`，无实现则保持 `REFUNDING` 待退款）。**严禁回滚为 `PAID_WAIT_PICK`/`PICKING`**。
- `PICKING` 及之后状态：`409 ORDER_409_002`。
- 其他非法状态：`409 ORDER_409_001`。

### 4.4 `POST /api/v1/store/orders/{id}/confirm-receive`
- 仅 `SHIPPED` → CAS → `RECEIVED`（写 `received_time`）；非本店 `403 ORDER_403_001`；其他状态 `ORDER_409_001`。

### 4.5 `POST /api/v1/store/orders/{id}/reorder`（一键再来一单）
- 门店认证防御：当前门店（服务端上下文/门店档案）`auth_status != APPROVED` 时直接返回 `400 STORE_400_001`（不泄露实时批发价）；`is_gift_only=1` 的赠品专用 SKU 视为不可售进入 `skippedSkuIds`。
- 仅本店（否则 `403 ORDER_403_001`）；读取原订单 **主品（NORMAL）行**（不照抄旧价/旧赠品），按当前 SKU/SPU 上架状态、区域限售规则、最新 4 级价与当前买赠规则重算；不再可售的 SKU 进入 `skippedSkuIds`；可售 SKU 合并数量后写回当前门店购物车（Redis `cart:{storeId}` 同 SKU 数量累加，TTL 刷新）。
- 响应 `data`：`ReorderResultVo { items: [PriceQuoteSnapshot], goodsAmount, gifts: [GiftSnapshot], skippedSkuIds: [Long], cartSkuIds: [Long] }`。

### 4.6 `POST /api/v1/sfa/orders/assisted`（模式 A 业务员代下单）
- 鉴权：登录 + 当前用户须具备角色 `SALESMAN` 且为请求门店 `storeId` 的归属业务员（`StoreOwnershipProvider.getSalesmanId(storeId) == userId`），否则 `403 SFA_403_001`。
- 请求体：`{ "storeId": 9101, "items": [...], "deliveryType": "...", "settlementType": "CASH|CREDIT", "payChannel": "OFFLINE_TRANSFER", "freightTemplateId": 1, "expectedPayableAmount": "...", "receiverName": "...", "receiverPhone": "...", "receiverAddress": "...", "remark": "..." }`
  - `settlementType=CASH`：`payChannel` 必填为真实资金渠道；订单 `status=WAIT_PAY`。
  - `settlementType=CREDIT`：`payChannel=CREDIT`（服务端强制写入，不读请求）；订单 `status=WAIT_OWNER_CONFIRM`；不调用授信冻结。
- 共同处理：门店须存在且 `auth_status == APPROVED`（`400 STORE_400_001`）；重算价格/赠品/运费、`expectedPayableAmount` 校验、`matchWarehouse`、锁库（`bizNo=orderNo`）、写订单与明细；`source=ASSISTED`，`salesman_id=当前业务员 userId`，`lock_expire_time = now + assisted_order_lock_hours`，`user_id=当前业务员`。
- 响应 `data`：`AssistedOrderVo { orderId, orderNo, status, settlementType, totalAmount, lockExpireTime, shareToken, miniProgramPath }`；
  - `shareToken`：随机 UUID（无横线），落 `biz_order.share_token`；
  - `miniProgramPath`：`pages/order/confirm/index?orderNo={orderNo}&shareToken={shareToken}`。

### 4.7 `POST /api/v1/store/orders/{id}/confirm-credit`（老板确认赊销，仅 `OWNER`，`@RequireStoreOwner`）
- 请求体：`{ "shareToken": "..." }`（须与 `biz_order.share_token` 一致，否则 `403 ORDER_403_002`）。
- 校验：订单 `source=ASSISTED`、`settlement_type=CREDIT`、`status=WAIT_OWNER_CONFIRM`（否则 `ORDER_409_001`）；未超过 `lock_expire_time`（否则 `ORDER_422_001`）；订单 `store_id == 当前门店`（否则 `ORDER_403_001`）。
- 事务：`CreditOrderSpi.freezeForConfirm(orderId, storeId, totalAmount, userId)`（**必须二次校验授信账户 `status=='NORMAL'` 且可用额度足额并原子冻结**，不满足由 SPI 抛出如 `CREDIT_409_002` 等错误码；SPI 无实现 → `COMMON_400_003`）→ CAS `WAIT_OWNER_CONFIRM → PAID_WAIT_PICK`（**不经 `WAIT_PAY`**），写 `owner_confirm_user_id / owner_confirm_time / owner_confirm_ip`（服务端取 `X-Forwarded-For` 首段或 remoteAddr）、`credit_account_id`、`credit_frozen_amount`、`credit_frozen_amount` 与 `paid_amount`（=totalAmount）、`pay_time`；更新门店 `last_order_at`。
- 响应 `data`：`StoreOrderDetailVo`。

## 5. 后台订单接口（`/api/v1/admin/orders/**`，`SUPER_ADMIN` / `ADMIN` / `WAREHOUSE`；分页列表额外允许 `FINANCE`）

- `GET /api/v1/admin/orders?orderNo=&storeId=&status=&deliveryType=&settlementType=&isProxyOrder=&startTime=&endTime=&page=1&size=20` — 只读分页查询，角色 `SUPER_ADMIN` / `ADMIN` / `WAREHOUSE` / `FINANCE`（其他角色 403 `AUTH_403_001`）：
  - `orderNo` 模糊匹配；`status`（`OrderStatus`）、`deliveryType`（`DeliveryType`）、`settlementType`（`SettlementType`）非法值 → `400 COMMON_400_001`；`isProxyOrder=true` 仅 `source=ASSISTED`（模式 A 代下单），`false` 为 `source <> ASSISTED`；
  - `startTime` / `endTime`（`yyyy-MM-dd HH:mm:ss`，匹配 `create_time`，同时提供时 `startTime <= endTime`，否则 400）；`page` 默认 1 且 ≥1，`size` 默认 20 且 1~100；
  - 按 `create_time DESC, id DESC` 排序，返回 `PageResultVo<AdminOrderSummaryVo>`：`{ records, total, page, size }`；`AdminOrderSummaryVo` = `{ id, orderNo, source, proxyOrder, status, settlementType, deliveryType, payChannel, offlineVerifyStatus, storeId, storeName, warehouseId, salesmanId, receiverName, receiverPhoneMasked, goodsAmount, freightAmount, totalAmount, paidAmount, refundedAmount, giftRefAmount, lockExpireTime, shippedTime, createTime }`；**收货手机号统一脱敏**（`receiverPhoneMasked`，如 `138****5678`），响应不含任何明文手机号。
- `GET /api/v1/admin/orders/{id}` — 详情（含明细，后台角色可看全部）。
- `POST /api/v1/admin/orders/{id}/start-picking` — 仅 `PAID_WAIT_PICK`；CAS `status='PICKING', pick_time=now, pick_by=operator, version=version+1 WHERE id=? AND status='PAID_WAIT_PICK' AND version=?`；同操作人重复点击且已 `PICKING` → 幂等返回当前订单；已被他人配货/状态变化 → `409 ORDER_409_001`。
- `POST /api/v1/admin/orders/{id}/reassign-warehouse` — 请求体 `{ "warehouseId": 7002 }`：
  - 仅 `PAID_WAIT_PICK`（否则 `ORDER_409_001`）；存在在途售后单（`PENDING/APPROVED/GOODS_RECEIVED`）→ `409 ORDER_409_001`；目标仓须存在且未停用（`WAREHOUSE_404_001`）；目标仓与原仓相同 → `422 WAREHOUSE_422_002`；
  - 事务内先 `SELECT ... FOR UPDATE` 锁订单行：`reassign_seq = reassign_seq + 1`，`bizNo = orderNo + ":reassign:" + reassign_seq`；调用 `WarehouseStockFacade.reassignOrderStock(原仓, 新仓, 剩余可发明细(主品+赠品按 qty - refunded_qty 合并), bizNo, operator)`；成功后更新 `biz_order.warehouse_id`、`version+1`；任一步失败整体回滚（库存与 `warehouse_id` 不变，`reassign_seq` 回滚）。
- `POST /api/v1/admin/orders/{id}/ship` — 请求体 `{ "logisticsNo": "...", "driverName": "...", "driverPlate": "..." }`（均可选，按配送方式校验）：
  - 仅 `PICKING`（否则 `ORDER_409_001`）；
  - `THIRD_PARTY_LOGISTICS` 必须提供 `logisticsNo`，否则 `422 ORDER_422_003`；`OWN_DELIVERY` 可填写司机/车牌；`STORE_PICKUP` 无需物流单号；
  - CAS `PICKING → SHIPPED`，`shipped_at=now`，`auto_receive_at = shipped_at + auto_receive_days`（读 `sys_config.auto_receive_days`，默认 15），写物流/司机字段；
  - 同事务调用 `WarehouseStockFacade.deductOutStocks(warehouseId, 剩余可发明细(主品+赠品按 qty - refunded_qty 合并), orderNo, operator)`（未出库已退数量不再扣减，锁定库存已由售后退款释放）；剩余可发数量为 0 且有发货仓 → `409 ORDER_409_001`；失败整体回滚；
  - 若 `settlement_type=CREDIT`：调用 `CreditOrderSpi.onOrderShipped(orderId, storeId, totalAmount, shippedAt)`（SPI 缺失 → `COMMON_400_003` 回滚）；
  - 佣金出库事件（`OrderShippedCommissionHook.onOrderShipped`）仅携带实际出库主品行：排除赠品行与剩余可发箱数 `<= 0` 的行，`qty = qty - refunded_qty`，`lineAmount = round(line_amount * shippedQty / qty, 2, HALF_UP)`，事件 `goodsAmount` 为实际出库主品行金额之和，并透传 `preShipReturnedMain`（出库前已完结未出库主品退货净额 = 原行金额 - 实际出库行金额）供佣金按比例追回对齐（未出库已退箱数不多计佣金）。
- `GET /api/v1/admin/orders/{id}/delivery-slip` — 三联送货单数据（`241mm × 140mm` 模板）：仅 `PICKING`/`SHIPPED` 可打印，原子 `UPDATE biz_order SET print_count = print_count + 1 WHERE id=? AND status IN ('PICKING','SHIPPED')`（`affected==1` 否则 `ORDER_409_001`）；
  - 响应 `data`：`DeliverySlipVo { orderId, orderNo, printCount, printedAt, storeName, receiverName, receiverPhone, receiverAddress, deliveryType, warehouseId, warehouseName, items: [DeliverySlipItemVo { itemType, skuName, spec, qty, unitPrice, lineAmount }], goodsAmount, freightAmount, giftRefAmount, totalAmount, salesmanId, driverName, driverPlate, logisticsNo, remark, shippedAt, createTime }`（`createTime` 映射 `biz_order.create_time` 即真实下单时间；仅主品行按实际可发折算：`qty = qty - refunded_qty`、`lineAmount` 按比例重算；赠品行 `itemType=GIFT, unitPrice="0.00", lineAmount="0.00"` 且 `qty` 保持原发货数量，不受出库后 `RETURN_GIFT` 归还影响；头金额按展示行重算：`goodsAmount` = 展示主品行金额之和、`giftRefAmount` = 展示赠品行参考正价 `gift_ref_price × qty` 之和、`totalAmount = goodsAmount + freightAmount`，保证明细行合计与头金额一致）。
- `POST /api/v1/admin/orders/{id}/confirm-delivery` — 请求体 `{ "deliveryProofUrl": "..." }`：仅 `OWN_DELIVERY` 且 `SHIPPED`；`deliveryProofUrl` 必填否则 `ORDER_422_003`；CAS → `RECEIVED` 写 `received_time`、`delivery_proof_url`。

## 6. 定时维护服务（供后续 `job` 调度）
- `OrderMaintenanceService.autoReceiveExpiredOrders(LocalDateTime now)` — 扫描 `status='SHIPPED' AND auto_receive_at IS NOT NULL AND auto_receive_at <= now`，逐单 CAS `SHIPPED → RECEIVED`（`received_time=now`）并返回成功数。
- `OrderMaintenanceService.cancelExpiredOrders(LocalDateTime now)` — 扫描 `status IN ('WAIT_PAY','WAIT_OWNER_CONFIRM') AND lock_expire_time IS NOT NULL AND lock_expire_time <= now` 且 **排除 `pay_channel='OFFLINE_TRANSFER' AND offline_verify_status='WAIT_VERIFY'`**；逐单 CAS → `CANCELLED`（`cancel_type=TIMEOUT_CANCEL`、`cancel_time=now`）并释放锁定库存；返回成功数。

## 7. 错误码（ORDER/SFA 段，同步 docs/03）

| 错误码 | HTTP | 消息 | 场景 |
|---|---|---|---|
| `ORDER_404_001` | 404 | 订单不存在 | 详情/操作/支付 Facade |
| `ORDER_404_002` | 404 | 购物车项不存在 | 修改不存在的购物车 SKU |
| `ORDER_403_001` | 403 | 无权操作该订单 | 跨门店/跨归属 IDOR |
| `ORDER_403_002` | 403 | 代下单分享令牌无效 | 确认赊销 shareToken 不匹配 |
| `ORDER_409_001` | 409 | 订单状态不允许该操作 | 非法状态流转 / 并发竞争失败 / 重复配货 |
| `ORDER_409_002` | 409 | 订单已进入配货，禁止自助秒退，请走售后 | `PICKING` 及之后取消 |
| `ORDER_409_003` | 409 | 对公转账已核销订单禁止自助秒退，请走售后退预存款或线下退回 | `OFFLINE_TRANSFER + VERIFIED` 取消 |
| `ORDER_409_005` | 409 | 结算时价格或库存已变动，请重新确认 | `expectedPayableAmount` 不一致 / 支付金额不符 |
| `ORDER_422_001` | 422 | 代下单待确认订单已过期 | 锁库过期后确认/支付 |
| `ORDER_422_002` | 422 | 该订单类型不支持当前操作 | 非自有货车确认送达等 |
| `ORDER_422_003` | 422 | 配送信息不合法（物流单号/签收凭证等） | 发货/签收字段校验 |
| `SFA_403_001` | 403 | 非该门店归属业务员，不可代下单/打卡 | 非归属业务员代下单 |
| `STORE_400_001` | 400 | 门店认证未通过，价格暂不展示 | 未认证门店下单/代下单（复用 STORE 段） |
| `AUTH_403_002` | 403 | 仅门店主账号（OWNER）可执行该操作 | `STAFF` 调秒退/赊销确认（`@RequireStoreOwner`） |
| `COMMON_400_003` | 400 | 暂不支持该操作 | `CreditOrderSpi` 未实现时赊销确认/释放/出库通知 |
| `PRODUCT_422_001/002/004`、`WAREHOUSE_409_002`、`CREDIT_409_*` | — | 透传 | 区域限售 / MOQ / 赠品单卖 / 库存不足 / 授信锁定（由对应模块或 SPI 抛出） |
