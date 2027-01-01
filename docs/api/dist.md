# docs/api/dist.md — dist 分销组织树 / 推广奖励与业务提成 / 提现滚动接口契约（Sprint 2 / Task 2.3）

> 状态：滚动契约（Sprint 2 Task 2.3，2026-12-31）。表名/列名以 `V1__init.sql` + `V8__s2_dist_extension.sql` 为准；`V1`~`V7` 未改动。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串（`setScale(2, HALF_UP)`）；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`；请求头 `satoken`。对外文案统一使用“推广奖励 / 业务提成”。
> 范围：`biz_dist_relation` 物化路径组织树（不限深度、防环、子树前缀重写）、佣金规则 CRUD 与三模式双层级计提、`OrderShippedCommissionHook` 出库快照提成、`CreditBillSettledHook` 回款结清 + 售后期双条件解锁、定时任务解锁、`OrderReturnCompletedHook` 双策略退货追回、`biz_commission_account` 汇总账户（允许负余额挂账）、提现申请/驳回/线下打款审核、`HandoverDomainHook` 离职组织迁移与负余额审计。**不包含** SFA 拜访打卡、发票。

## 0. V8 增量（纯追加，不改 V1~V7）

| 变更 | 原因 |
|---|---|
| `biz_order.after_sale_expire_at DATETIME NULL` + 索引 `idx_order_after_sale_expire (after_sale_expire_at)` | Task 2.3 解锁任务按 `order.after_sale_expire_at < NOW()` 判定售后期满；V1 订单表缺失该列 |
| `biz_dist_commission_ledger` 索引 `idx_commission_ledger_unlock (status, after_sale_expire_at)` | 定时任务扫描 `WAIT_AFTER_SALE` 到期流水（游标分批） |
| `biz_commission_withdraw.payout_voucher_no VARCHAR(64) NULL` | 财务线下打款凭证号/流水号与回单图 `receipt_url` 分离留痕 |

> `biz_dist_relation`、`biz_dist_commission_rule`、`biz_dist_commission_ledger`、`biz_commission_account`、`biz_commission_withdraw`、`biz_handover_log` 其余列沿用 V1（含 `ledger_ids`/`bank_card_no`/`review_*`/`paid_*`/`receipt_url` 等）。

## 1. 鉴权与合规

| 范围 | 路径前缀 | 鉴权 |
|---|---|---|
| 后台管理（配置/组织树/佣金规则） | `/api/v1/admin/dist/**` | `@SaCheckRole({"SUPER_ADMIN","ADMIN"})` |
| 后台财务提现审核 | `/api/v1/admin/dist/withdraws/**` | `@SaCheckRole({"SUPER_ADMIN","FINANCE"})` |
| 个人视图与提现申请 | `/api/v1/dist/me/**` | `@SaCheckRole({"PROMOTER","SALESMAN"})`；`userId` 一律取 `StpUtil.getLoginIdAsLong()`，只查本人，防 IDOR |
| 离职交接 Hook | 由 `customer.HandoverService` 在交接事务内调用 `HandoverDomainHook` | 无需外部入口，与门店交接共用 `POST /api/v1/admin/customers/handover` |

- 合规文案统一为“推广奖励 / 业务提成”，禁止“拉人头/入门费/囤货返利”等表述。
- 银行卡号仅持久化脱敏值（前 4 后 4 掩码，如 `6222********1234`），接口不返回完整卡号，日志不打印任何卡号/手机号/密钥。
- 错误码全部复用 `docs/03-ENUMS-AND-ERRORS.md` DIST 段（`DIST_404_001`、`DIST_409_001`~`005`、`DIST_422_001`、`DIST_422_002`、`DIST_422_003`）。
- **V10 增量（Sprint 2 红队修复）**：`biz_dist_relation.ancestor_path` 扩为 `VARCHAR(2048) NOT NULL`；`createNode`/`reparent` 前置校验目标路径长度 <=2048，超长抛 `422 DIST_422_003`（不再落到 SQL 500）。

## 2. 物化路径组织树（`biz_dist_relation`）

### 2.1 路径约定
- 根节点：`parent_id = NULL`、`ancestor_path = '/'`、`depth = 0`；
- 子节点（父 `P`）：`ancestor_path = CONCAT(P.ancestor_path, P.id, '/')`、`depth = P.depth + 1`；
- 节点自身完整路径（供子树匹配）= `CONCAT(ancestor_path, id, '/')`；
- **树深度不限**（允许 `A → B → C → D → ...`，`depth` 仅记录层级；佣金派发才受 `MAX_COMMISSION_LEVEL = 2` 限制）。

### 2.2 变更锁与子树迁移
- 所有树结构变更（创建子节点、节点迁移）使用**同一 JDBC 连接**执行 `SELECT GET_LOCK('dist:relation:tree', 10)`，抢锁失败抛 `409 DIST_409_002`；操作在 `try { ... } finally { SELECT RELEASE_LOCK('dist:relation:tree') }` 中执行，严禁泄漏连接/锁。
- 防成环校验：新父 `NP` 不得等于 `B` 自身（`NP.id == B.id`），也不得满足
  `NP.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%')`（即 `NP` 位于 `B` 的子树内），否则 `409 DIST_409_001`。
- **子树前缀重写（先后代、后自身；顺序不可颠倒）**：
  - `newParentId != null`：
    1. 后代 `C`：`ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/', B.id, '/', SUBSTRING(C.ancestor_path, CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1))`，`depth = C.depth + (NP.depth + 1 - B.depth)`，条件 `C.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%')`；
    2. 节点 `B` 自身：`parent_id = NP.id`、`ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/')`、`depth = NP.depth + 1`。
  - `newParentId == null`（迁为根）：
    1. 后代 `C`：`ancestor_path = CONCAT('/', B.id, '/', SUBSTRING(C.ancestor_path, CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1))`，`depth = C.depth - B.depth`；
    2. 节点 `B` 自身：`parent_id = NULL`、`ancestor_path = '/'`、`depth = 0`。
- 迁移完成后所有后代与自身路径/深度精确一致，不得出现孤儿节点（`parent_id` 指向不存在的节点）。

### 2.3 后台接口
| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/v1/admin/dist/relations` | 创建节点：`{ "userId": 9105, "parentId": 7001, "nodeType": "USER" }`；`parentId` 为父**关系节点ID**（`null` 创建根节点）；同 `user_id` 唯一（重复 → `409 COMMON_409_001`）；父不存在 → `404 DIST_404_001`；返回 `RelationVo` |
| `GET` | `/api/v1/admin/dist/relations` | 节点列表（按 `depth ASC, id ASC`） |
| `POST` | `/api/v1/admin/dist/relations/{id}/reparent` | 迁移节点子树：`{ "newParentId": 7002 }`（`null` 迁为根）；节点/新父不存在 `404 DIST_404_001`；成环 `409 DIST_409_001`；抢锁超时 `409 DIST_409_002`；返回迁移后的 `RelationVo` |

`RelationVo`：`{ id, userId, parentId, ancestorPath, depth, nodeType, status }`（`nodeType` 默认 `USER`，`status` 默认 `ACTIVE`）。

## 3. 配置与佣金规则

### 3.1 `MAX_COMMISSION_LEVEL` 硬上限
- 读取 `sys_config.MAX_COMMISSION_LEVEL`（默认 `2`）：值必须为 `1` 或 `2`；若 **`> 2`** 立即抛 `422 DIST_422_001`（配置读取/修改/计提入口均校验）。
- 计提代码硬编码最多沿 `parent_id` 向上取 **1 级（直推）与 2 级（间推）**，**绝不向 3 级及以上派发**；`MAX_COMMISSION_LEVEL` 仅可在此硬上限内收紧（1 或 2）。
- `GET /api/v1/admin/dist/config` → `{ maxCommissionLevel, commissionClawbackPolicy }`；
- `PUT /api/v1/admin/dist/config` → 请求 `{ "maxCommissionLevel": 2, "commissionClawbackPolicy": "PROPORTIONAL" }`（字段可选，至少一项）；`maxCommissionLevel > 2`/非法 → `422 DIST_422_001`；`commissionClawbackPolicy ∈ PROPORTIONAL|FULL_ORDER`（非法 `400 COMMON_400_001`）；更新 `sys_config` 并返回最新配置。

### 3.2 佣金规则 CRUD（`SUPER_ADMIN/ADMIN`）
| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/v1/admin/dist/commission-rules` | 新增规则（字段见下）；`level` 必须为 `1` 或 `2`（`>2` → `422 DIST_422_001`）；默认 `status=ENABLED` |
| `GET` | `/api/v1/admin/dist/commission-rules?level=&skuId=&status=` | 规则列表（未删除，按 `level ASC, priority DESC, id ASC`） |
| `PUT` | `/api/v1/admin/dist/commission-rules/{id}` | 修改规则全部可编辑字段（不影响已生成历史流水/快照） |
| `DELETE` | `/api/v1/admin/dist/commission-rules/{id}` | 逻辑删除（MyBatis-Plus `@TableLogic deleted=1`） |

`CommissionRuleRequest`：
`{ name, scope: "GLOBAL"|"SKU", skuId: Long|null, level: 1|2, ruleType: "FIXED_PER_BOX"|"FIXED_PER_ORDER"|"PERCENT_OF_NET_AMOUNT", amount: BigDecimal|null, rate: BigDecimal|null, clawbackPolicy: "PROPORTIONAL"|"FULL_ORDER"|null, effectiveStart: LocalDateTime|null, effectiveEnd: LocalDateTime|null, priority: Integer|null, status: "ENABLED"|"DISABLED"|null, remark: String|null }`
- `scope=GLOBAL` 时 `skuId` 必须为空；`scope=SKU` 时 `skuId` 必填；非法 → `400 COMMON_400_001`。
- `FIXED_PER_BOX` / `FIXED_PER_ORDER`：`amount` 必填且 `>= 0.00`（`DECIMAL(12,2)`）；`PERCENT_OF_NET_AMOUNT`：`rate` 必填且 `0 < rate <= 1`（`DECIMAL(8,4)`，`0.0500 = 5%`）。
- `clawbackPolicy` 为空表示跟随全局 `sys_config.commission_clawback_policy`（下单/出库时快照）；`effectiveStart/effectiveEnd` 为空表示不限；`start > end` → `400`。
- `CommissionRuleVo`：`{ id, name, scope, skuId, level, ruleType, amount, rate, clawbackPolicy, effectiveStart, effectiveEnd, priority, status, remark, createTime, updateTime }`。

## 4. 出库计提（`common.spi.OrderShippedCommissionHook`）

- order 模块在 `PICKING → SHIPPED` 出库事务内，将 `biz_order.after_sale_expire_at` 写为 `shipped_at + auto_receive_days`（默认 15 天，与 `auto_receive_at` 同值），随后调用 `ObjectProvider<OrderShippedCommissionHook>`（存在实现时同一事务执行；无实现跳过）。
- 事件 `OrderShippedCommissionEvent(orderId, orderNo, storeId, storeOwnerUserId, buyerUserId, salesmanId, settlementType, payChannel, goodsAmount, freightAmount, totalAmount, shippedAt, afterSaleExpireAt, items)`；`OrderShippedCommissionItem(itemType, skuId, skuName, qty, unitPrice, lineAmount)`。
- 计提规则：
  1. 读取并校验 `MAX_COMMISSION_LEVEL`（`>2` → `422 DIST_422_001`）；`levels = min(value, 2)`。
  2. 从 `biz_dist_relation WHERE user_id = buyerUserId` 出发沿 `parent_id` 向上：**1 级 = 直接父节点**，**2 级 = 祖父节点**；不按 `ancestor_path` 批量扩散，**绝不读取第 3 级**。
  3. 仅 `status='ACTIVE'` 的节点为用户受益人；`status='DISABLED'` 跳过该受益人（仍继续向上计算层级）；关系节点缺失/父链中断停止。
  4. **不自购返佣**：若受益人 `== buyerUserId`（下单人）或 `== storeOwnerUserId`（门店 OWNER），静默跳过该受益人并记 `INFO` 日志（不含敏感明文），**绝不影响/不阻断订单出货**；其他层级受益人照常计算。
  5. 规则匹配：在 `level` 下取 `status='ENABLED'` 且 `(effective_start IS NULL OR effective_start <= shippedAt) AND (effective_end IS NULL OR effective_end >= shippedAt)` 的规则，按 `priority DESC, id ASC`；每条主品明细（仅 `itemType='NORMAL'`，**赠品行 `GIFT` 不计箱数/金额**）优先取 `scope='SKU' AND sku_id=skuId`，否则回退 `scope='GLOBAL'`；无适用规则跳过该行。
  6. 三种模式（对同一受益人同一订单的适用规则合计为一条 EARN 流水）：
     - `FIXED_PER_BOX`：`commission = amount × 主品箱数`，`base_amount = 主品箱数`；
     - `FIXED_PER_ORDER`：同一规则对订单仅计一次 `commission = amount`，`base_amount = 1.00`；
     - `PERCENT_OF_NET_AMOUNT`：`commission = round(主品实付净额合计 × rate, 2, HALF_UP)`（仅 `line_amount` 合计，**严格剔除运费 `freight_amount`**），`base_amount = 主品实付净额合计`。
  7. 快照：`biz_dist_commission_ledger` 写 `entry_type='EARN'`，`order_id/order_no/store_id/buyer_user_id/level/rule_id/rule_type/rule_snapshot(JSON：主规则字段 + components 分项)/base_amount/commission_amount/clawback_policy(规则非空取规则，否则取全局 `sys_config.commission_clawback_policy` 快照)/after_sale_expire_at`；`status = settlementType=='CREDIT' ? 'WAIT_REPAYMENT' : 'WAIT_AFTER_SALE'`；`idempotent_key='commission:earn:{orderId}:{level}:{userId}'`（唯一键冲突幂等忽略）。
  8. 计提金额 `<= 0.00` 或未匹配规则不落流水；修改规则/扣回策略只影响后续新出库订单，历史流水/快照不变。

## 5. 双条件解锁（回款结清 + 售后期满 + 无在途退货）

### 5.1 `CreditBillSettledHook`（账单首次 `SETTLED` 时在信用核销事务内调用）
- 仅针对 `event.orderIds()` 中各订单的 `entry_type='EARN' AND status='WAIT_REPAYMENT'` 流水（`PART_PAID` 不发布事件、不解锁）。
- 逐单判断：
  - 售后期满：`biz_order.after_sale_expire_at IS NOT NULL AND after_sale_expire_at < NOW()`（数据库时间）；
  - 无在途未完结退货：`biz_return_order` 中该订单无 `status IN ('PENDING','APPROVED','GOODS_RECEIVED')` 且 `deleted=0` 的记录；
  - 若两者同时满足 → 流水 `WAIT_REPAYMENT → AVAILABLE`（`available_time=NOW()`），并按「剩余净额」原子增加 `biz_commission_account.available_balance`；
  - 否则（未过售后期或有在途退货）→ 流水 `WAIT_REPAYMENT → WAIT_AFTER_SALE`，账户不变，留待定时任务在条件满足时解锁。
- 剩余净额 = `EARN.commission_amount - Σ(-REVERSAL.commission_amount WHERE related_ledger_id = EARN.id)`（见 §6 未解锁 partial 扣回）；剩余净额 `<= 0` 时直接 `WAIT_REPAYMENT/WAIT_AFTER_SALE → INVALID`，不入账。

### 5.2 定时解锁任务（`DistMaintenanceFacade.unlockAvailableCommissions()`，接入 `PlatformMaintenanceScheduler`）
- `PlatformMaintenanceScheduler` 新增 `runUnlockCommissions()`，锁名 `job:dist-commission-unlock`，沿用同连接 `GET_LOCK(...,0)` + `finally RELEASE_LOCK`；每日 00:15 `cron = "0 15 0 * * *"`（Asia/Shanghai）。
- 游标分批 `l.id > lastId ORDER BY l.id ASC LIMIT 100`（单笔独立短事务、单笔异常不拖垮后续批次，防饥饿）：
  `entry_type='EARN' AND status='WAIT_AFTER_SALE'` 且关联订单 `after_sale_expire_at < NOW()` 且无在途退货（同上）。
- 单笔事务：`SELECT ... FOR UPDATE` 锁流水 → 复核条件 → `status='AVAILABLE', available_time=NOW()`（条件 UPDATE `affected==1`）→ 锁/建 `biz_commission_account` 行并 `available_balance += 剩余净额, version+=1`。流水若剩余净额 `<=0` → `INVALID` 不入账。

## 6. 双策略退货追回（`OrderReturnCompletedHook`）

`order` 在退货单首次进入 `COMPLETED` 的完成事务内调用 `onReturnCompleted(event)`；事件字段：`orderId, returnId, returnMainAmount(本次 goods_refund_amount), orderMainPaidAmount(order.goods_amount), fullOrderReturn, completedAt`。

- 锁该订单全部 `EARN` 流水（`WHERE order_id=? AND entry_type='EARN' ORDER BY id FOR UPDATE`）；`INVALID` 跳过；幂等键 `commission:reversal:{returnId}:{earnLedgerId}` 已存在跳过。
- `alreadyClawed = Σ(-REVERSAL.commission_amount WHERE related_ledger_id = earn.id)`；`remaining = earn.commission_amount - alreadyClawed`。
- 严格按原 EARN 流水快照 `clawback_policy`（不读退货时当前配置）：
  - `PROPORTIONAL`：
    - 若 `fullOrderReturn=true`：`target = earn.commission_amount`（整单全退取剩余全额 `claw = remaining`，零误差）；
    - 否则 `cumulativeReturnMain = Σ(该订单其他 COMPLETED 退货 goods_refund_amount) + event.returnMainAmount`；新流水若 `rule_snapshot` 含 `commissionBaseGoodsAmount`（实际出库主品净额）与 `preShipReturnedMain`（出库前已完结未出库主品退货净额）：分母用 `commissionBaseGoodsAmount`、分子用 `max(0, cumulativeReturnMain - preShipReturnedMain)`，分子 `>= commissionBaseGoodsAmount` 时直接 `claw = remaining` 封顶防 1 分漂移；旧流水缺该快照字段时回退原 `orderMainPaidAmount` 与 `cumulativeReturnMain`（`orderMainPaidAmount <= 0` 或基数 `<= 0` 时 target=0）；`target = min(earn.commission_amount, round(earn.commission_amount × 分子 / 分母, 2, HALF_UP))`；`claw = max(0, target - alreadyClawed) = min(..., remaining)`。
  - `FULL_ORDER`：`claw = remaining`（任意部分退货也一次性扣回剩余全额）。
- `claw <= 0` 不落流水；否则插入负数 `REVERSAL` 流水：`entry_type='REVERSAL'`、`commission_amount = -claw`、`status='REVERSAL'`、`related_ledger_id = earn.id`、`return_id = returnId`、`order_id/order_no/store_id/buyer_user_id/level/clawback_policy/after_sale_expire_at` 继承原 EARN、`idempotent_key='commission:reversal:{returnId}:{earnLedgerId}'`；**EARN 原行金额永不改写**。
- 状态分流：
  | EARN 原状态 | 处理 |
  |---|---|
  | `WAIT_REPAYMENT` / `WAIT_AFTER_SALE` | 插负数 REVERSAL；若 `remaining - claw == 0` → 条件 `UPDATE` 置 `INVALID`；**部分比例扣回（剩余 >0）保持原 `WAIT_*` 状态不抹掉整笔 EARN**，后续解锁仅把剩余净额计入账户 |
  | `AVAILABLE` | 条件 `UPDATE ... SET status='LOCKED_CLAWBACK' WHERE id=? AND status='AVAILABLE'`（`affected==1`）+ 插负数 REVERSAL + 行锁账户 `available_balance -= claw`（**允许为负**） |
  | `LOCKED_CLAWBACK` | 状态保持，插负数 REVERSAL + 行锁账户 `available_balance -= claw`（允许继续部分追回） |
  | `WITHDRAWN` | **原行状态保持 `WITHDRAWN` 绝不改写**，插负数 REVERSAL + 行锁账户 `available_balance -= claw`（负余额挂账，未来解锁佣金自动抵扣） |

## 7. 账户与提现（`biz_commission_account` / `biz_commission_withdraw`）

- 账户 `user_id UNIQUE`；`available_balance` **允许为负**（挂账追偿）；所有余额变更必须事务内 `SELECT ... FOR UPDATE` 锁账户行 + 条件 `UPDATE ... AND version=?` 校验 `affected==1`；`updated_at` 刷新。
- 提现状态：`PENDING_REVIEW → PAID | REJECTED`（`APPROVED/CANCELLED` 预留）。
- 个人接口（`/api/v1/dist/me/**`，`PROMOTER/SALESMAN`）：
  - `GET /team`：`{ direct: [TeamNodeVo], indirect: [TeamNodeVo] }`，`direct` 为本人节点直接子节点，`indirect` 为孙节点（`TeamNodeVo { relationId,userId,depth,status }`）；无关系节点返回空数组。
  - `GET /commission-account`：`{ id, userId, availableBalance, frozenWithdrawAmount, totalWithdrawn, version, negativeBalance, debtWarning }`；无账户返回全 0；`available_balance < 0` 时 `negativeBalance=true` 且 `debtWarning="当前存在待追偿的推广奖励/业务提成欠款，后续推广奖励/业务提成将优先抵扣"`。
  - `GET /commission-ledger?status=&entryType=`：本人流水（`userId = 当前登录用户`，`id DESC`，最多 200 条）；`CommissionLedgerVo` 含 `id,userId,orderId,orderNo,storeId,buyerUserId,level,entryType,ruleId,ruleType,ruleSnapshot,baseAmount,commissionAmount,clawbackPolicy,status,afterSaleExpireAt,relatedLedgerId,returnId,withdrawId,availableTime,remark,idempotentKey,createTime,updateTime`。
  - `POST /withdraws`：`{ amount, bankAccountName, bankName, bankCardNo, requestNo }`；`amount > 0` 精确 2 位（否则 `400 COMMON_400_001`），银行三字段必填；幂等键 `withdraw:{userId}:{requestNo}`：同用户同 `requestNo` 且金额/户名/开户行/银行卡脱敏值一致幂等返回既有申请，不一致 `409 DIST_409_003`；
    事务：锁账户行 `FOR UPDATE` → **锁内重查幂等键**（并发同 `requestNo` 后来者在账户锁释放后可见既有申请并幂等返回）→ 校验 `available_balance >= amount`（否则 `409 DIST_409_004`）→ 条件更新 `available_balance -= amount, frozen_withdraw_amount += amount, version+=1` → 插入 `PENDING_REVIEW` 申请（`withdraw_no='WD'+id`，`bank_card_no` 仅存脱敏掩码）。
  - `GET /withdraws`：本人提现记录（`id DESC`）。
- 后台财务接口（`SUPER_ADMIN/FINANCE`）：
  - `GET /api/v1/admin/dist/withdraws?status=&userId=`：列表。
  - `POST /api/v1/admin/dist/withdraws/{id}/reject`：`{ reason }`（`@NotBlank`，空白 `400`）；锁提现单 `FOR UPDATE`：`REJECTED` 幂等返回既有；非 `PENDING_REVIEW` → `409 DIST_409_003`；锁账户行条件 `available_balance += amount, frozen_withdraw_amount -= amount, version+=1`（`frozen_withdraw_amount >= amount` 校验）→ 置 `REJECTED`、`review_by/review_time/review_remark`。
  - `POST /api/v1/admin/dist/withdraws/{id}/pay`：`{ receiptUrl?, payoutVoucherNo?, remark? }`，`receiptUrl` 与 `payoutVoucherNo` 至少一项非空（否则 `400 COMMON_400_001`）；锁提现单 `FOR UPDATE`：`PAID` 幂等返回既有（不重复出款/不重复写 PAYOUT）；非 `PENDING_REVIEW` → `409 DIST_409_003`；
    统一锁顺序为「提现单 → 该用户 `AVAILABLE` EARN 流水 → 佣金账户」（与退货追回「流水 → 账户」一致，避免死锁）：锁账户行 `FOR UPDATE` → **风控：`available_balance < 0`（退货冲销挂账欠款）→ `409 DIST_409_005`（提示先驳回调整）**；校验 `frozen_withdraw_amount >= amount`（否则 `409 DIST_409_004`）→ 条件更新 `frozen_withdraw_amount -= amount, total_withdrawn += amount, version+=1` → **新插负数 `PAYOUT` 流水**（`entry_type='PAYOUT'`, `commission_amount=-amount`, `status='PAID'`, `withdraw_id=id`, `idempotent_key='commission:payout:{withdrawId}'`, 不改写/不拆分原 `EARN` 行）→ 按订单顺序将足额覆盖本次提现的 `AVAILABLE` EARN 行置兼容标记 `WITHDRAWN`（仅状态位，金额字段不动；回填 `withdraw.ledger_ids`）→ 提现单置 `PAID`、`paid_by/paid_time/receipt_url/payout_voucher_no/review_remark`。
    - 风控口径（Sprint 2 红队修复）：除 `available_balance < 0` 外，打款事务内还必须校验该用户名下参与计提佣金的订单**不存在 `PENDING`/`APPROVED`/`GOODS_RECEIVED` 在途退货单**，且**不存在未完结 `LOCKED_CLAWBACK` EARN 流水**（仅当该流水所属订单仍有在途退货，或其关联 `REVERSAL` 对应退货单未 `COMPLETED` 时计为未完结；已终态收敛的历史锁回行不再拦截），命中任一即 `409 DIST_409_005`。
- 退货审核准入锁回（Sprint 2 红队修复）：`OrderReturnApprovedHook` 在退货审核通过事务内对订单全部 `AVAILABLE` EARN 执行条件 `UPDATE ... SET status='LOCKED_CLAWBACK' WHERE id=? AND status='AVAILABLE'`（`affected==1`），不等待线上退款完成；后续退货驳回/撤回且无其他在途退货时由 `OrderReturnRejectedOrCancelledHook` 将 `LOCKED_CLAWBACK` 恢复 `AVAILABLE`（既有冲销已覆盖全部佣金则保持终态）；`OrderReturnCompletedHook` 幂等生成最终负数 `REVERSAL` 并扣减账户，并在订单无其他在途退货时做终态收敛：`LOCKED_CLAWBACK` 冲销后仍有剩余净额（含 0 元退款/比例冲销舍入为 0.00 未生成 `REVERSAL` 的情形）恢复 `AVAILABLE`，全额冲销保持 `LOCKED_CLAWBACK` 终态但不拦截后续提现。
  - 实现与装配：`dist.service.CommissionReturnLockService`（`@Service` Spring Bean）实现 `OrderReturnApprovedHook` 与 `OrderReturnRejectedOrCancelledHook`；`ReturnTxService.approve` 在审核通过事务内同步发布 `OrderReturnApprovedEvent`，`reject` 与门店 `cancel/withdraw` 在状态 CAS 成功后同步发布 `OrderReturnRejectedOrCancelledEvent`（均经 `ObjectProvider.orderedStream()` 调用真实 Spring Bean）。
- `WithdrawVo`：`{ id, withdrawNo, userId, amount, bankAccountName, bankName, bankCardNoMask, status, requestNo, ledgerIds, reviewBy, reviewTime, reviewRemark, paidBy, paidTime, receiptUrl, payoutVoucherNo, createTime, updateTime }`。

## 8. 离职交接 Hook（`HandoverDomainHook`，`domain()="COMMISSION"`）

在 `HandoverService.handover` 同一事务内被调用（`HandoverContext(handoverLogId, fromUserId, toUserId, operatorId, storeIds, regionBypass, mode)`）：
- **交接模式 `HandoverMode`（Sprint 2 红队修复）**：`RESIGNATION`（整人离职，可迁移组织子树并停用离职节点）vs `PARTIAL_STORE_TRANSFER`（部分门店划转，仅迁移门店归属）；传入非空 `storeIds` 且未显式声明 `RESIGNATION` 时归为 `PARTIAL_STORE_TRANSFER`；显式 `RESIGNATION` 但仍有未划转门店时拒绝 `422 STORE_422_001`。
- `DistHandoverHook` **仅在 `mode == RESIGNATION` 时执行子树迁移与停用 `fromUserId` 节点**；`PARTIAL_STORE_TRANSFER` 严禁修改组织树与任何人员节点状态（不写 COMMISSION 交接日志）。
1. 读取 `fromUserId` 的关系节点 `A` 与 `toUserId` 的关系节点 `B`：
   - 若 `A` 存在：若 `B` 不存在则先为 `toUserId` 创建根节点（`parent_id=NULL, ancestor_path='/', depth=0`）；
   - 防环：若 `B` 位于 `A` 子树内（`B.id==A.id` 或 `B.ancestor_path LIKE CONCAT(A.ancestor_path, A.id, '/%')`）→ 拒绝 `409 DIST_409_001`（整体回滚交接）；
   - 将 `A` 的整棵子树迁移为 `B` 的子节点（沿用 §2.2 子树前缀重写 SQL 与 `dist:relation:tree` 锁，后代先更新、`A` 自身后更新：`A.parent_id=B.id, A.ancestor_path=CONCAT(B.ancestor_path,B.id,'/'), A.depth=B.depth+1`），迁移后**所有后代保持连通、无孤儿节点**；
   - 将 `A` 节点 `status='DISABLED'`（离职人员不再作为受益人，但子树结构保留连通）。
2. 读取 `biz_commission_account WHERE user_id = fromUserId`：
   - 若 `available_balance < 0`：**严禁清零/删除/修改该账户**，保留负数账户继续挂账；记录 `negativeBalance`（绝对值/带符号原值均写入摘要）。
   - 若 `available_balance >= 0` 或账户不存在：negativeBalance=0。
3. 审计摘要：更新 `biz_handover_log`（`id=handoverLogId`）`snapshot` JSON 增加 `commission` 节点：
   `{ "fromUserId", "toUserId", "relationNodeId", "movedNodeIds": [...], "relationStatus": "DISABLED", "negativeBalance": -30.50, "retainedNegativeBalance": true, "note": "负数待追偿余额已保留并挂账" }`；
   同时插入一条 `biz_handover_log`（`biz_type='COMMISSION'`、`from_user_id/to_user_id/operator_id` 同上下文、`transfer_count` = 本次迁移关系节点数、`biz_ids` = 迁移节点ID JSON、`snapshot` = 佣金域摘要 JSON、`remark` 含负余额金额提示）。
4. 若 `A` 不存在且无负数账户，跳过写摘要（不产生空佣金审计行）。

## 9. 幂等键与事件汇总

| 场景 | 幂等键 |
|---|---|
| 佣金计提 EARN | `commission:earn:{orderId}:{level}:{userId}`（`biz_dist_commission_ledger.idempotent_key`） |
| 退货追回 REVERSAL | `commission:reversal:{returnId}:{earnLedgerId}` |
| 提现打款 PAYOUT | `commission:payout:{withdrawId}` |
| 提现申请 | `withdraw:{userId}:{requestNo}` |
| 组织树变更锁 | MySQL `GET_LOCK('dist:relation:tree', 10)` + `finally RELEASE_LOCK` |
| 定时解锁任务锁 | `GET_LOCK('job:dist-commission-unlock', 0)` + `finally RELEASE_LOCK` |

事件/SPI：`OrderShippedCommissionHook`（order → dist）、`CreditBillSettledHook`（credit → dist）、`OrderReturnCompletedHook`（order → dist）、`HandoverDomainHook`（customer → dist）；均为 `common.spi`，`dist` 仅依赖 `common` + 既有允许模块（`order/credit`），不新增反向依赖。

## 10. 错误码（复用 `docs/03` DIST 段）

| 错误码 | 场景 |
|---|---|
| `DIST_404_001` | 分销关系节点不存在（创建子节点父节点/迁移节点/新父节点不存在） |
| `DIST_409_001` | 不能将节点挂到自身或自身子树下（含离职交接防环） |
| `DIST_409_002` | 组织树变更锁获取超时（`GET_LOCK` 10s 未获取） |
| `DIST_409_003` | 提现申请状态不允许该操作（非 `PENDING_REVIEW` 审批/驳回、幂等键载荷冲突） |
| `DIST_409_004` | 可提现佣金余额不足（申请/冻结不足） |
| `DIST_409_005` | 存在待处理退货冲销，暂不可打款（打款前 `available_balance < 0` 或存在在途退货 / `LOCKED_CLAWBACK`） |
| `DIST_422_001` | 佣金层级超过硬上限 `MAX_COMMISSION_LEVEL=2`（配置读取/修改或规则 `level > 2`） |
| `DIST_422_002` | 禁用自购返佣（代码/配置语义；运行时对自购受益人静默跳过并记 INFO，不阻断订单） |
| `DIST_422_003` | 组织树路径长度超过上限 2048（V10） |
| `COMMON_400_001` | 参数非法（规则金额/比例/作用域、提现银行字段、打款凭证缺失等） |
| `COMMON_409_001` | 用户关系节点已存在 |
