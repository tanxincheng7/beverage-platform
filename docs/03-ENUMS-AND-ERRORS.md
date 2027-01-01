# 03-ENUMS-AND-ERRORS.md — 枚举字典、错误码与幂等键规范（V1.1）

> 状态：已冻结（V1.1，2026-12-30）。全系统所有状态值、渠道、角色、错误码**必须引用本文件定义**，严禁散落魔法字符串。
> Java 侧枚举放在 `com.beverage.platform.common.enums`（或所属模块 `enums` 包），数据库 `VARCHAR` 存大写枚举名。

## 1. 全局常量

| 常量 | 值 | 说明 |
|---|---|---|
| `MAX_COMMISSION_LEVEL` | `2` | 佣金派发层级硬上限（1=直推，2=间推）；组织关系树深度不限，但佣金只派发到 2 级；配置值 > 2 视为非法 |
| 金额类型 | `DECIMAL(12,2)` / `BigDecimal` | 全库全后端一致；除法比例必须 `RoundingMode.HALF_UP` 且 `setScale(2, HALF_UP)` |
| 金额序列化 | `BigDecimal → JSON 字符串（toPlainString）` | 避免 JS 精度丢失；Jackson 3 全局配置 |
| 时间序列化 | `LocalDateTime → "yyyy-MM-dd HH:mm:ss"` | Jackson 3 全局配置；时区 `Asia/Shanghai` |
| 坐标体系 | `gcj02` | 门店坐标与拜访打卡统一 `gcj02` |
| 接口前缀 | `/api/v1` | 除 `/actuator/**`、`/v3/api-docs/**`、`/swagger-ui/**` 外 |

## 2. 枚举字典

### 2.1 账号 / 角色 / 权限

**RoleCode**（`sys_role.code`）

| 值 | 说明 |
|---|---|
| `SUPER_ADMIN` | 超级管理员（全部权限） |
| `ADMIN` | 后台管理员（基础资料、门店审核、代下单改派） |
| `FINANCE` | 财务（对公核销、还款确认、佣金打款审批、开票） |
| `WAREHOUSE` | 仓库（配货、出库、打印送货单、退货入库） |
| `SALES_MANAGER` | 销售经理（归属分配、离职交接、拜访审核） |
| `SALESMAN` | 业务员（内部销售，代下单、拜访打卡、查看名下门店） |
| `PROMOTER` | 推广员（外部推广，佣金受益人） |
| `STORE_OWNER` | 门店老板（`biz_store_member.member_role = OWNER` 对应角色标识） |
| `STORE_STAFF` | 门店店员/家属（`STAFF` 对应角色标识） |

**StoreMemberRole**：`OWNER`、`STAFF`
**StoreStaffPermission**（`biz_store_member.permissions`，逗号分隔，仅 `STAFF` 生效）：`ORDER_VIEW`（查看订单）、`ORDER_PLACE`（下单）
**UserStatus**（`sys_user.status`）：`ENABLED`（正常）、`DISABLED`（禁用）、`DELETED`（账号注销）
**StoreAuthStatus**（`biz_store.auth_status`）：`PENDING`（待审核/未认证，价格脱敏）、`APPROVED`、`REJECTED`
**StoreStatus**（`biz_store.status`）：`ACTIVE`、`DISABLED`
**StoreMemberStatus**（`biz_store_member.status`）：`ENABLED`、`DISABLED`
**CustomerLevel**（`biz_store.customer_level`）：`STANDARD`（默认，预留 VIP/区域等级扩展）
**NotifyChannel**：`SMS`、`WECHAT_TEMPLATE`、`IN_APP`
> 说明：`biz_notify_log` 同时承载支付渠道回调接收日志（`biz_type=PAYMENT/REFUND`，Task 1.5）：此类日志的 `channel` 列存 `PaymentChannel` 枚举名（`WECHAT_JSAPI`/`WECHAT_APP`/`ALIPAY_APP`），幂等键见 §4 `pay:notify:{channel}:{transactionId}` 与 `pay:notify:{channel}:refund:{outRefundNo}`；通知发送类日志仍使用上述 `NotifyChannel`。
**NotifyStatus**（`biz_notify_log.status`）：`PENDING`、`SUCCESS`、`FAILED`
**HandoverBizType**（`biz_handover_log.biz_type`）：`STORE`、`ASSISTED_ORDER`、`COMMISSION`、`CREDIT_DEBT`、`ALL`
**HandoverMode**（Sprint 2 红队修复，交接请求显式模式）：`RESIGNATION`（整人离职交接，可迁移组织子树并停用离职节点）、`PARTIAL_STORE_TRANSFER`（部分门店划转，仅迁移门店归属，严禁修改组织树与人员节点状态）
**CustomerAuditBizType**（`biz_customer_audit_log.biz_type`）：`RECLAIM_PUBLIC_SEA`（公海回收）、`STORE_AUDIT`（认证审核）、`ASSIGN_SALESMAN`（认领/后台分配归属）、`MEMBER_ADD`（新增子账号）、`MEMBER_UPDATE`（子账号禁用启用/权限位变更）

### 2.2 商品 / 价格 / 买赠

**ProductStatus**：`ON_SHELF`、`OFF_SHELF`（SPU 与 SKU 共用）
**CategoryStatus**（`biz_category.status`）：`ENABLED`、`DISABLED`
**AreaTargetType**（`biz_sku_area_rule.target_type`）：`SKU`、`SPU`
**AreaRuleType**（`biz_sku_area_rule.rule_type`）：`ALLOW`、`DENY`（按省/市配置可见可售白/黑名单）
**PromoRuleStatus**（`biz_promo_gift_rule.status`）：`ENABLED`、`DISABLED`
**PriceType**（订单快照 `biz_order_item.price_type`，对应 4 级优先价）：
`STORE_SPECIFIC`（单店专属价）> `TIER_REGION`（客户等级/区域价）> `LADDER`（整箱阶梯价）> `BASE`（整箱基础价）
**GiftRuleType**（`biz_promo_gift_rule.rule_type`）：`BUY_X_GIFT_Y`（买 X 送 Y）、`FULL_AMOUNT_GIFT`（满额送）

### 2.3 仓库 / 库存

**WarehouseType**（`biz_warehouse.type`）：`FACTORY`（总厂）、`REGION`（区域仓）
**WarehouseStatus**（`biz_warehouse.status`）：`ENABLED`、`DISABLED`
**StockLogType**（`biz_stock_log.log_type`）：
`PURCHASE_IN`、`ORDER_LOCK`、`ORDER_RELEASE`、`ORDER_OUT`、`RETURN_GOOD_IN`、`RETURN_SCRAP_IN`、`TRANSFER_OUT`、`TRANSFER_IN`、`ADJUST`
**TransferStatus**（`biz_stock_transfer.status`）：`WAIT_SHIP`（待调出）、`IN_TRANSIT`（在途）、`COMPLETED`、`CANCELLED`
**StockDisposeType**（退货入库处置）：`GOOD_STOCK`（良品入库）、`SCRAP_STOCK`（报损隔离库）
**FreightChargeType**（`biz_freight_template`）：`FIXED`（固定运费）、`FREE`（免运费）、`BY_AMOUNT`（满额包邮/按金额）

### 2.4 订单 / 售后 / 支付

**OrderStatus**（`biz_order.status`）

| 值 | 说明 |
|---|---|
| `WAIT_OWNER_CONFIRM` | 业务员代下单（赊销）待老板确认；确认瞬间二次校验授信 `status == 'NORMAL'` |
| `WAIT_PAY` | 待支付（线上/对公回单待财务核销） |
| `PAID_WAIT_PICK` | 已付款/授信已冻结待配货；允许 `OWNER` 自助秒退（对公已核销单除外） |
| `PICKING` | 配货中（仓库已锁单/打送货单，禁止自助秒退） |
| `SHIPPED` | 已发货/配送中/待自提 |
| `RECEIVED` | 已签收/自提/满 15 天自动收货 |
| `COMPLETED` | 已完成（售后期满且无售后） |
| `CANCELLED` | 已取消（含自助秒退、超时取消） |
| `REFUNDING` | 售后处理中 |
| `REFUNDED` | 已退款/已全退完结 |

**OrderSource**（`biz_order.source`）：`SELF`（用户自助下单）、`ASSISTED`（业务员代下单 模式 A）
**OrderItemType**（`biz_order_item.item_type`）：`NORMAL`（主品）、`GIFT`（赠品 0 元行）
**DeliveryType**（`biz_order.delivery_type`）：`THIRD_PARTY_LOGISTICS`（第三方物流）、`OWN_DELIVERY`（自有货车配送）、`STORE_PICKUP`（门店到仓自提）
**PaymentChannel**（`biz_payment_record.channel`，**仅存真实资金渠道**）：

| 值 | 说明 |
|---|---|
| `WECHAT_JSAPI` | 微信支付 JSAPI（小程序） |
| `WECHAT_APP` | 微信支付 App |
| `ALIPAY_APP` | 支付宝 App（及沙箱） |
| `OFFLINE_TRANSFER` | 线下对公转账（上传回单，财务人工核销） |

> `CREDIT` **不是**支付渠道：它仅作为**订单结算标识**出现在 `biz_order.pay_channel` / `biz_order.settlement_type = 'CREDIT'`（以及 `biz_credit_ledger` 幂等键语义），**严禁写入 `biz_payment_record.channel`**（赊销不产生资金支付单）。`biz_order.pay_channel` 取值集合 = `PaymentChannel` ∪ `{CREDIT}`。

**SettlementType**（`biz_order.settlement_type`）：`CASH`（现结）、`CREDIT`（赊销）
**PaymentStatus**（`biz_payment_record.status`）：`WAIT_PAY`、`PAYING`、`SUCCESS`、`FAILED`、`CLOSED`、`REFUNDED`
**PaymentBizType**（`biz_payment_record.biz_type`，V4 新增）：`ORDER`（订单支付）、`CREDIT_REPAY`（Sprint 2 赊销还款回调路由，预留）
**RefundBizType**（`biz_refund_record.biz_type`）：`ORDER_CANCEL`、`RETURN_GOODS`、`DAMAGE_REFUND`、`FREIGHT`、`CREDIT_REPAY`（Sprint 2 红队修复：赊销还款重复扣款自动原路退款）
**OfflineVerifyStatus**（`biz_payment_record.offline_verify_status` / `biz_order.offline_verify_status`）：`NOT_REQUIRED`、`WAIT_VERIFY`（待财务核销）、`VERIFIED`（已核销）、`REJECTED`
**RefundType**（`biz_refund_record.refund_type`）：

| 值 | 说明 |
|---|---|
| `ORIGINAL` | 原路退回（微信/支付宝） |
| `PREPAY` | 退回门店预存款账户（`biz_prepay_ledger` 入账） |
| `MANUAL_REFUND` | 线下人工退回（财务线下打款/转账）；线下对公已核销单禁止自助秒退，走后台售后时即退预存款（`PREPAY`）或线下退回（`MANUAL_REFUND`） |
| `CREDIT_RELEASE` | 赊销冲抵/释放冻结额度（非资金退款） |

**RefundStatus**（`biz_refund_record.status`）：`PENDING`、`PROCESSING`、`SUCCESS`、`FAILED`、`CLOSED`
**CancelType**（订单取消方式/原因 `biz_order.cancel_type`）：`SELF_INSTANT_REFUND`（自助秒退）、`USER_CANCEL`（未支付用户取消）、`TIMEOUT_CANCEL`（超时自动取消）、`ADMIN_CANCEL`（后台取消）、`AFTER_SALE_REFUND`（后台售后退款）

**ReturnType**（`biz_return_order.return_type`）：`RETURN_GOODS`（整箱退货，需退回入库）、`DAMAGE_REFUND`（破损仅退款，需拍照，无需退货）
**ReturnStatus**（`biz_return_order.status`）：`PENDING`（待审核）、`APPROVED`（已通过待退货）、`REJECTED`（已驳回）、`GOODS_RECEIVED`（仓库已收货）、`COMPLETED`（退款完成）、`CANCELLED`（用户撤回）
**GiftRefundMode**（`biz_return_item`/`biz_return_order.gift_refund_mode`，V7 显式列）：`RETURN_GIFT`（退回赠品）、`DEDUCT_REFUND`（保留赠品按 `gift_ref_price` 扣减）
**ReturnItemRefundDeductType**（`biz_return_item.refund_deduct_type`，V7 新增）：`GIFT_RETURNED`（退回赠品不扣钱）；普通主品行可空。V7 另新增 `biz_return_order.manual_refund_voucher_no`（线下人工退款回单号）与 `biz_return_gift_debt.operator_id`（欠款标记操作人）。
**ReturnGiftDebtStatus**（`biz_return_gift_debt.status`）：`UNPAID`（未结）、`OFFSET`（已冲抵）、`PAID`（已还清）

### 2.5 赊销 / 预存款

**CreditAccountStatus**（`biz_credit_account.status`）：`NORMAL`、`FROZEN`（人工/风控冻结）、`OVERDUE_LOCKED`（逾期锁单，由系统自动置位）
> 账户同时保留 `manual_frozen`(0/1) 与 `overdue_locked`(0/1) 两个布尔标记：逾期只置 `overdue_locked`，全部结清后只清 `overdue_locked`，不覆盖 `manual_frozen`；`status` 为二者的投影：`overdue_locked=1 → OVERDUE_LOCKED`，否则 `manual_frozen=1 → FROZEN`，否则 `NORMAL`。

**CreditBillStatus**（`biz_credit_bill.status`）：`WAIT_REPAYMENT`（待还款）、`PART_PAID`（部分还款）、`SETTLED`（已结清）
**CreditLedgerBizType**（`biz_credit_ledger.biz_type`）：`CREDIT_FREEZE`（赊销下单冻结）、`CREDIT_UNFREEZE`（取消/秒退释放冻结）、`CREDIT_SHIP_DEDUCT`（出库转入已出库欠款）、`CREDIT_REPAY`（还款核销）、`CREDIT_RETURN_OFFSET`（赊销退货冲抵）、`CREDIT_ADJUST`（人工调整）、`CREDIT_BILL_REPAY`（账单核销，负数冲减欠款）
**RepaymentChannel**（`biz_credit_repayment.channel`）：`WECHAT_JSAPI`、`WECHAT_APP`、`ALIPAY_APP`、`OFFLINE_TRANSFER`（含财务手工核销）
**CreditRepaymentStatus**（`biz_credit_repayment.status`，Sprint 2 Task 2.1 补充枚举）：`PENDING`（待支付/待财务核销）、`SUCCESS`（已核销）、`FAILED`（线下回单已驳回）、`CLOSED`（已关闭）
**RepaymentStatus**：`PENDING`、`SUCCESS`、`FAILED`、`CLOSED`
**PrepayLedgerBizType**（`biz_prepay_ledger.biz_type`）：`RECHARGE`（充值/售后退入）、`REFUND_OUT`（退款转出）、`OFFLINE_VERIFY_REFUND`（对公已核销单售后退预存）、`REPAY_DEDUCT`（抵扣还款）、`ADJUST`（人工调整）
**BillCutoffBasis**（`sys_config.bill_cutoff_basis`）：`SHIPPED_AT`（默认，按出库日归月）、`RECEIVED_AT`

### 2.6 分销 / 佣金 / 外勤 / 发票

**DistLevel**：`1`（直推 1 级）、`2`（间推 2 级）；**硬上限 `MAX_COMMISSION_LEVEL = 2`**
**CommissionRuleType**（`biz_dist_commission_rule.rule_type`）：`FIXED_PER_BOX`（按箱固定金额）、`FIXED_PER_ORDER`（按单固定金额）、`PERCENT_OF_NET_AMOUNT`（订单商品实付净额百分比，不含运费）
**CommissionClawbackPolicy**（`sys_config.commission_clawback_policy`）：`PROPORTIONAL`（按退货比例扣）、`FULL_ORDER`（整单全扣）
**CommissionLedgerType**（`biz_dist_commission_ledger.entry_type`）：`EARN`（正数佣金收入流水）、`REVERSAL`（负数冲销流水：退货追回）、`PAYOUT`（负数提现打款支出流水；不拆分/不改写原有正数 EARN 行）、`ADJUST`（人工调整）
**CommissionLedgerStatus**（`biz_dist_commission_ledger.status`）：`WAIT_REPAYMENT`（赊销待回款结清）、`WAIT_AFTER_SALE`（待过售后期；含账单已结清但尚未过售后期）、`AVAILABLE`（已解锁可提现，已计入佣金账户余额）、`LOCKED_CLAWBACK`（退货原子锁回待冲销）、`WITHDRAWN`（已打款覆盖的兼容终态：退货时保持 `WITHDRAWN` 不变并另插负数 `REVERSAL` 流水）、`INVALID`（未解锁作废）、`REVERSAL`（冲销流水终态）、`PAID`（`PAYOUT` 提现支出流水终态）
**CommissionAccount**（`biz_commission_account`，每用户一行 `UNIQUE(user_id)`）：`available_balance` 可提现余额（**允许为负**，已打款/已解锁后退货的挂账追偿，从未来可提现佣金抵扣）、`frozen_withdraw_amount` 提现审核中冻结、`total_withdrawn` 累计已打款、`version` 乐观锁；余额变更一律事务内 `SELECT ... FOR UPDATE` 行锁校验与扣减。
**WithdrawStatus**（`biz_commission_withdraw.status`）：`PENDING_REVIEW`（待财务审核）、`APPROVED`（已审待打款）、`PAID`（已打款）、`REJECTED`（驳回）、`CANCELLED`（撤回）
> **V8 增量（Sprint 2 Task 2.3，纯追加，不改 V1~V7）**：`biz_order.after_sale_expire_at DATETIME NULL`（售后期满时间，出库时与 `auto_receive_at` 同值写入，供赊销账单结清即时解锁与定时解锁判定）、`biz_commission_withdraw.payout_voucher_no VARCHAR(64) NULL`（财务线下打款凭证号/流水号，与回单图 `receipt_url` 分离留痕）、索引 `idx_order_after_sale_expire(after_sale_expire_at)` 与 `idx_commission_ledger_unlock(status, after_sale_expire_at)`；详见 `docs/api/dist.md §0`。
**VisitStatus**（`biz_visit_log.status`）：`NORMAL`（正常打卡在范围内）、`PENDING_REVIEW`（超距/降级待审）、`APPROVED`、`REJECTED`
**CoordinateSource**：`GPS`（原生定位 gcj02）、`MANUAL`（小程序 `chooseLocation` 手动选点降级）
**InvoiceTitleType**（`biz_invoice_title.title_type`）：`ENTERPRISE`（企业）、`PERSONAL`（个人）
**InvoiceRequestStatus**（`biz_invoice_request.status`）：`SUBMITTED`（已提交）、`PROCESSING`（财务处理中）、`ISSUED`（已开票）、`REJECTED`（驳回）、`RED_FLUSHED`（已录入红字发票红冲，终态并释放订单占用）
**InvoiceType**：`NORMAL`（电子普通发票）、`SPECIAL`（增值税专用发票）
> **V9 增量（Sprint 2 Task 2.4，纯追加，不改 V1~V8）**：新增 `biz_store_coordinate_submit`（门店首次坐标提报审核，状态 `PENDING`/`APPROVED`/`REJECTED`）、`biz_invoice_request_order`（开票申请-订单关联，`order_id` 唯一防重复开票，`invoiced_amount DECIMAL(12,2)`）、`biz_invoice_request.reject_reason VARCHAR(255)`；`biz_visit_log` 复用 V1 既有列不新增列。详见 `docs/api/sfa.md §0` 与 `docs/api/invoice-and-export.md §0`。
> **V10 增量（Sprint 2 红队修复，纯追加，不改 V1~V9）**：`biz_dist_relation.ancestor_path` 由 `VARCHAR(512)` 扩为 `VARCHAR(2048) NOT NULL`（不限深度组织树防路径溢出；应用层 `createNode`/`reparent` 前置校验超长抛 `422 DIST_422_003`）。`ancestor_path` 由应用层创建/迁移时显式赋值，不依赖 DDL `DEFAULT`。
> **V11 增量（Sprint 2 封板前 M4 修复，纯追加，不改 V1~V10）**：`biz_invoice_request` 新增 `title_snapshot JSON NULL`（提交时抬头完整快照）、`red_invoice_no VARCHAR(64) NULL`（红字发票号）及唯一索引 `uk_invoice_no (invoice_no)`、`uk_red_invoice_no (red_invoice_no)`；蓝票/红字发票号重复均复用 `409 INVOICE_409_001`。

### 2.7 系统配置键（`sys_config.config_key`，V1 种子值）

| 键 | 值 | 说明 |
|---|---|---|
| `MAX_COMMISSION_LEVEL` | `2` | 佣金派发硬上限 |
| `auto_receive_days` | `15` | 自动收货天数 |
| `customer_public_sea_days` | `90` | 公海回收天数 |
| `repay_day_of_month` | `15` | 次月结算日 |
| `bill_cutoff_basis` | `SHIPPED_AT` | 账单归属基准 |
| `commission_clawback_policy` | `PROPORTIONAL` | 退货佣金扣回策略 |
| `credit_grace_days` | `3` | 逾期宽限期 |
| `visit_distance_threshold_m` | `500` | 拜访距离阈值（米） |
| `assisted_order_lock_hours` | `24` | 代下单锁库小时 |

## 3. 错误码规范

### 3.1 编码格式
`{DOMAIN}_{HTTP}_{SEQ}`，三段下划线分隔，全大写：
- `DOMAIN`：`COMMON`、`AUTH`、`STORE`、`PRODUCT`、`WAREHOUSE`、`ORDER`、`RETURN`、`PAY`、`CREDIT`、`DIST`、`SFA`、`INVOICE`、`SYS`
- `HTTP`：对应建议 HTTP 状态码（400/401/403/404/409/422/429/500）
- `SEQ`：域内 3 位顺序号，从 `001` 起，不复用

响应包装 `ApiResult<T>`：`{ "code": "0", "message": "OK", "data": {...}, "timestamp": "2026-12-30 10:00:00" }`；成功 `code = "0"`；失败 `code` 为上表错误码，HTTP 状态码与中段一致（`COMMON_400_*` → 400，`AUTH_401_*` → 401，`AUTH_403_*` → 403，`*_404_*` → 404，`*_409_*` → 409，`*_422_*` → 422，`*_429_*` → 429，`SYS_500_*` → 500）。

### 3.2 错误码清单

#### COMMON
| 错误码 | 消息 |
|---|---|
| `COMMON_400_001` | 请求参数校验失败 |
| `COMMON_400_002` | 请求体格式错误 |
| `COMMON_400_003` | 暂不支持该操作 |
| `COMMON_404_001` | 资源不存在 |
| `COMMON_405_001` | 请求方法不支持 |
| `COMMON_409_001` | 数据状态已变更，请刷新重试 |
| `COMMON_429_001` | 请求过于频繁，请稍后再试 |
| `SYS_500_001` | 系统内部错误 |
| `SYS_500_002` | 外部支付渠道调用失败 |
| `SYS_500_003` | 分布式锁获取超时 |

#### AUTH
| 错误码 | 消息 |
|---|---|
| `AUTH_401_001` | 未登录或登录已过期 |
| `AUTH_401_002` | 账号或密码错误 |
| `AUTH_401_003` | 验证码错误或已过期 |
| `AUTH_403_001` | 无权限执行该操作 |
| `AUTH_403_002` | 仅门店主账号（OWNER）可执行该操作 |
| `AUTH_403_003` | 非本门店成员，禁止访问 |
| `AUTH_409_001` | 账号已被禁用 |
| `AUTH_409_002` | 手机号已注册 |

#### STORE
| 错误码 | 消息 |
|---|---|
| `STORE_400_001` | 门店认证未通过，价格暂不展示 |
| `STORE_403_001` | 门店归属校验失败 |
| `STORE_404_001` | 门店不存在 |
| `STORE_404_002` | 目标用户不存在或已禁用 |
| `STORE_404_003` | 门店成员不存在 |
| `STORE_409_001` | 该门店已绑定主账号 |
| `STORE_409_002` | 跨区域绑定被禁止 |
| `STORE_409_003` | 门店认证状态不允许该操作 |
| `STORE_409_004` | 该门店已有归属业务员，不可认领/分配 |
| `STORE_409_005` | 该用户已是本店成员 |
| `STORE_409_006` | 门店主账号（OWNER）成员不允许被禁用或修改权限 |
| `STORE_422_001` | 交接数据校验失败（存在在途订单/待结账单） |
| `STORE_422_002` | 坐标必须为 gcj02 且经纬度需在合法范围内 |
| `STORE_422_003` | STAFF 权限位不合法 |
| `STORE_422_004` | 成员状态值不合法（仅 ENABLED/DISABLED） |

#### PRODUCT
| 错误码 | 消息 |
|---|---|
| `PRODUCT_403_001` | 无权操作该门店资源（归属校验失败） |
| `PRODUCT_404_001` | 商品或 SKU 不存在 |
| `PRODUCT_404_002` | 商品分类不存在 |
| `PRODUCT_404_003` | 赠品规则不存在 |
| `PRODUCT_404_004` | 常购记录不存在 |
| `PRODUCT_409_001` | 商品已下架 |
| `PRODUCT_409_002` | 编码已存在 |
| `PRODUCT_409_003` | 存在关联子分类或商品，不可删除 |
| `PRODUCT_422_001` | 收货地区不支持销售该商品 |
| `PRODUCT_422_002` | 未达到起订量（MOQ） |
| `PRODUCT_422_003` | 不满足混批规则 |
| `PRODUCT_422_004` | 未满足买赠条件，赠品不可单独下单 |
| `PRODUCT_422_005` | 商品参数配置不合法 |

#### WAREHOUSE
| 错误码 | 消息 |
|---|---|
| `WAREHOUSE_404_001` | 仓库不存在 |
| `WAREHOUSE_404_002` | 库存记录不存在 |
| `WAREHOUSE_404_003` | 调拨单不存在 |
| `WAREHOUSE_404_004` | 运费模板不存在 |
| `WAREHOUSE_404_005` | 覆盖区域记录不存在 |
| `WAREHOUSE_409_001` | 该仓库不覆盖门店收货区域 |
| `WAREHOUSE_409_002` | 可用库存不足 |
| `WAREHOUSE_409_003` | 库存锁定已过期或已释放 |
| `WAREHOUSE_409_004` | 库存并发冲突，请重试 |
| `WAREHOUSE_409_005` | 调拨单状态不允许该操作 |
| `WAREHOUSE_409_006` | 仓库存在覆盖区域或库存记录，不可删除 |
| `WAREHOUSE_409_007` | 仓库编号或覆盖区域已存在 |
| `WAREHOUSE_409_008` | 运费模板已停用 |
| `WAREHOUSE_409_009` | 库存调整后不合法（physical < locked 或 available < 0） |
| `WAREHOUSE_422_001` | 数量或参数不合法（qty 必须大于 0 等） |
| `WAREHOUSE_422_002` | 调出仓与调入仓不能相同 |
| `WAREHOUSE_422_003` | 运费模板配置不合法 |
| `WAREHOUSE_422_004` | 仓库配置不合法 |

#### ORDER
| 错误码 | 消息 |
|---|---|
| `ORDER_403_001` | 无权操作该订单 |
| `ORDER_403_002` | 代下单分享令牌无效 |
| `ORDER_404_001` | 订单不存在 |
| `ORDER_404_002` | 购物车项不存在 |
| `ORDER_409_001` | 订单状态不允许该操作 |
| `ORDER_409_002` | 订单已进入配货，禁止自助秒退，请走售后 |
| `ORDER_409_003` | 对公转账已核销订单禁止自助秒退，请走售后退预存款或线下退回 |
| `ORDER_409_004` | 订单已超过支付时效或锁库已过期 |
| `ORDER_409_005` | 结算时价格或库存已变动，请重新确认 |
| `ORDER_422_001` | 代下单待确认订单已过期 |
| `ORDER_422_002` | 该订单类型不支持当前操作 |
| `ORDER_422_003` | 配送信息不合法（物流单号/签收凭证等） |

#### RETURN
| 错误码 | 消息 |
|---|---|
| `RETURN_404_001` | 售后退货单不存在 |
| `RETURN_403_001` | 无权操作该退货单 |
| `RETURN_409_001` | 退货单状态不允许该操作 |
| `RETURN_409_002` | 退货数量超过可退数量 |
| `RETURN_422_001` | 破损理赔必须上传凭证照片 |
| `RETURN_422_002` | 赠品退货处理方式未选择（退回赠品 / 扣减退款） |

#### PAY
| 错误码 | 消息 |
|---|---|
| `PAY_404_001` | 支付/退款记录不存在 |
| `PAY_409_001` | 支付单状态不允许该操作 |
| `PAY_409_002` | 重复支付回调（幂等忽略） |
| `PAY_409_003` | 支付金额与订单应付金额不一致 |
| `PAY_409_004` | 退款金额超过可退金额 |
| `PAY_422_001` | 当前渠道不支持该字符/参数 |
| `PAY_422_002` | 支付渠道签名或验签失败 |
| `PAY_409_005` | 对公转账凭证已被核销或已驳回 |

#### CREDIT
| 错误码 | 消息 |
|---|---|
| `CREDIT_404_001` | 授信账户不存在 |
| `CREDIT_409_001` | 授信账户已冻结，无法赊销下单 |
| `CREDIT_409_002` | 授信账户已逾期锁定，请先结清逾期账单 |
| `CREDIT_409_003` | 可用授信额度不足 |
| `CREDIT_409_004` | 账单已结清或状态不允许该操作 |
| `CREDIT_409_005` | 还款金额超过待还金额 |
| `CREDIT_409_006` | 并发额度变更冲突，请重试 |
| `CREDIT_422_001` | 还款冲抵计划无效（余额不足/账单归属不符） |

#### DIST
| 错误码 | 消息 |
|---|---|
| `DIST_404_001` | 分销关系不存在 |
| `DIST_409_001` | 不能将节点挂到自身或自身的子树下 |
| `DIST_409_002` | 组织树变更锁获取超时，请重试 |
| `DIST_409_003` | 提现申请状态不允许该操作 |
| `DIST_409_004` | 可提现佣金余额不足 |
| `DIST_409_005` | 存在待处理退货冲销，暂不可打款 |
| `DIST_422_001` | 佣金层级超过硬上限 MAX_COMMISSION_LEVEL=2 |
| `DIST_422_002` | 禁用自购返佣（下单人不得为佣金受益人本人） |
| `DIST_422_003` | 组织树路径长度超过上限 2048 |

#### SFA
| 错误码 | 消息 |
|---|---|
| `SFA_404_001` | 拜访记录不存在 |
| `SFA_409_001` | 打卡超出允许距离阈值 |
| `SFA_422_001` | 缺少定位权限或坐标（gcj02） |
| `SFA_422_002` | 未上传现场拍照凭证 |
| `SFA_403_001` | 非该门店归属业务员，不可代下单/打卡 |

#### INVOICE
| 错误码 | 消息 |
|---|---|
| `INVOICE_404_001` | 发票抬头不存在 |
| `INVOICE_409_001` | 订单已开票或开票申请状态不允许该操作 |
| `INVOICE_422_001` | 抬头信息与订单金额不匹配（专票校验） |

## 4. `idempotent_key` 唯一拼接格式规范

所有只增账本/关键动作表的 `idempotent_key` 为 `VARCHAR(128)` 且建 `UNIQUE KEY`。拼接规则（小写英文+冒号+业务主键，禁止时间戳/随机数）：

| 表（或动作） | 拼接格式 | 触发场景 |
|---|---|---|
| `biz_credit_ledger` 冻结 | `credit:freeze:{orderId}` | 下单/确认冻结授信（统一按订单，唯一） |
| `biz_credit_ledger` 释放冻结 | `credit:unfreeze:{orderId}` | 取消/秒退/超时释放 |
| `biz_credit_ledger` 出库转欠款 | `credit:ship:{orderId}` | 仓库出库 |
| `biz_credit_ledger` 退货冲抵 | `credit:return:{returnId}` | 赊销退货审核完成 |
| `biz_credit_ledger` 还款核销 | `credit:repay:{repaymentId}:{billId}` | 还款冲抵某账单 |
| `biz_credit_ledger` 人工调整 | `credit:adjust:{sourceId}` | 财务人工调整流水（sourceId 为调整单号） |
| `biz_commission_ledger` 佣金生效 | `commission:earn:{orderId}:{level}:{userId}` | 订单支付/出库生成 1/2 级佣金 |
| `biz_commission_ledger` 退货冲销 | `commission:reversal:{returnId}:{ledgerId}` | 退货完结事务幂等生成负数冲销（审核通过先锁回） |
| `biz_commission_ledger` 提现打款支出 | `commission:payout:{withdrawId}` | 财务审批打款通过，新插负数 `PAYOUT` 流水（不改写原正数 EARN 行） |
| `biz_commission_ledger` 人工调整 | `commission:adjust:{sourceId}` | 财务调整 |
| `biz_prepay_ledger` 入账 | `prepay:in:{bizType}:{bizId}` | 充值/对公售后退预存 |
| `biz_prepay_ledger` 出账 | `prepay:out:{bizType}:{bizId}` | 退款转出/抵扣还款 |
| `biz_payment_record`（支付单） | `pay:{orderNo}:{channel}:{attemptNo}` | 发起支付（同一订单同渠道同次尝试唯一） |
| `biz_payment_record` 回调处理 | `pay:notify:{channel}:{transactionId}` | 渠道回调/主动查单补偿幂等（`biz_notify_log.idempotent_key` 同格式；`channel` 为 `PaymentChannel` 枚举名） |
| 退款回调处理（Task 1.5） | `pay:notify:{channel}:refund:{outRefundNo}` | 微信退款回调幂等（`biz_notify_log.idempotent_key`；同一商户退款单号仅入账一次） |
| 迟到支付自动退款（Task 1.5） | `refund:late-pay:{paymentId}` | 订单已离开 `WAIT_PAY`（已取消/已由其他支付单成功支付/重复还款已结清）后线上扣款成功自动原路退款（`biz_refund_record.idempotent_key`；`out_refund_no={paymentNo}:late`；按 `payment_id` 核验上限，一支付单一次；旧 `FAILED` 尝试先查单确认未退成功后再派生新尝试 `refund:late-pay:{paymentId}:{seq}`、`out_refund_no={paymentNo}:late:{seq}`，`seq` 从 2 起，旧行保留审计，`retry_count >= 5` 停止并 ALERT） |
| `biz_refund_record`（退款单） | `refund:{returnId}:{refundType}` 或 `refund:{returnId}:freight`（FAILED 受控重试派生 `refund:{returnId}:ORIGINAL:{attemptSeq}`，attemptSeq 从 2 起，`out_refund_no=returnNo+":R"+attemptSeq`，旧 FAILED 行保留审计） | 退货退款 / 运费退款（一退货单同类型仅一次，重试新尝试独立幂等键） |
| 自助秒退 | `order:instant-refund:{orderId}` | 订单级幂等（订单状态流转为 CAS，二次防线） |
| 赠品扣减累计 | 表内 `UNIQUE(order_id, gift_line_id)` | 替代 idempotent_key，按行累计更新 |
| 赠品欠款 | `giftdebt:{returnId}:{giftLineId}` | 每次退货差额写入一行 |
| `biz_credit_bill` 账单 | `bill:{accountId}:{billMonth}`（`UNIQUE(account_id, bill_month)`） | 月度账单生成 |
| 还款单 | `repay:{requestNo}`（请求方幂等号） | 用户提交还款请求幂等 |
| 赊销还款溢缴款转预存（Sprint 2 Task 2.1） | `prepay:in:REPAY_OVERPAY:{repaymentId}` | 还款核销后剩余金额转入 `biz_prepay_account`（`biz_prepay_ledger` `RECHARGE`） |
| 赊销退货冲抵剩余转预存（Sprint 2 Task 2.1） | `prepay:in:CREDIT_RETURN_OVERPAY:{returnId}` | 账单已结清或超出欠款部分转预存款（`biz_prepay_ledger` `RECHARGE`） |
| 赊销催收提醒（Sprint 2 Task 2.1） | `credit:remind:{billId}:{stage}:{YYYY-MM-DD}`（业务员追加 `:SALESMAN`） | `biz_notify_log.idempotent_key`；`stage ∈ T-3/T-0/OVERDUE`，日期取数据库 `CURDATE()` |
| 赊销逾期锁定通知（Sprint 2 Task 2.1） | `credit:overdue:{accountId}:{YYYY-MM-DD}`（业务员追加 `:SALESMAN`） | `biz_notify_log.idempotent_key` |
| 提现申请 | `withdraw:{userId}:{requestNo}` | 提现防重复提交 |
| 门店首次坐标提报（V9） | `store-coord:{storeId}:{salesmanId}:{lng}:{lat}` | 门店坐标首次提报幂等 |
| 开票申请 | `invoice:{orderIdsHash}`（V9 起与 `biz_invoice_request_order(order_id UNIQUE)` 配合；驳回时 key 追加 `:R{requestId}`、红冲时追加 `:RED{requestId}` 释放） | 订单集合幂等/防重复开票 |
| 定时任务锁 | `job:{jobName}:{bizDate}` | 定时任务当天幂等（如自动收货、逾期锁定） |
| 拜访打卡 | `visit:{salesmanId}:{storeId}:{punchDate}`（同日同店一次，可配当天多次则加 `:{seq}`） | 打卡防重复 |
| `biz_stock_log` 库存流水 | `stock:{logType}:{bizNo}:{warehouseId}:{skuId}`；改派换仓专用 `stock:REASSIGN_RELEASE:{bizNo}:{fromWh}:{toWh}:{skuId}` / `stock:REASSIGN_LOCK:{bizNo}:{fromWh}:{toWh}:{skuId}` | 锁库/释放/出库/入库/报损隔离/调拨/盘点调整/改派；**logType 段为大写枚举名（如 `ORDER_LOCK`）**，`bizNo` 在改派场景须为单次改派动作唯一单号（如 `orderNo:reassignSeq`） |
| 发票申请 | `invoice:{orderIdsHash}` | 同批订单仅可提交一次有效申请 |

**约束**：
1. 唯一键冲突视作幂等成功（`DuplicateKeyException` → 查回既有记录返回），不得向上抛 500。
2. 拼接内容全部取自服务端数据库主键/单号，不得信任前端传来的 key。
3. 任一账本表禁止 `UPDATE` 金额字段与 `DELETE`，只允许插入新流水（冲正为负数行）与状态位流转（配合条件更新）。
