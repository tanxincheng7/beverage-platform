# review-checklist.md — 15 条机器级硬审稿规则（`code-reviewer` 逐条核对）

> 版本：v1（Sprint 0 固化）。任何修改本清单的行为本身即按反作弊铁律禁止（AGENTS.md §6.4）。
> 用法：`code-reviewer` 仅依据 `git diff <baseRef>...HEAD` 与必要的上下文文件，逐条给出
> `PASS` / `[BLOCKER|MAJOR|MINOR] 文件:行号 — 问题 — 修复建议`。`BLOCKER`/`MAJOR` ≥ 1 必须 `VERDICT: REQUEST_CHANGES`。

| 编号 | 检查点 | 判定 | 核对方法（grep / 读码要点） |
|---|---|---|---|
| R-01 | **金额类型与舍入**：业务金额禁止 `float`/`double`，必须 `BigDecimal`；除法/比例必须显式 `RoundingMode.HALF_UP` 且 `setScale(2, ...)`；DB 金额列必须 `DECIMAL(12,2)` | BLOCKER | diff 中新增字段/变量类型、`divide(` 调用是否带 `HALF_UP` 与 scale=2；新增 Flyway 中金额列定义 |
| R-02 | **后端重算**：下单/改单/退货/赠品扣减/佣金/运费必须以后端查询数据库后的重算结果为准；严禁信任前端传来的金额、单价、折扣、库存、权限字段 | BLOCKER | 请求 DTO 中的价格/金额/库存/角色字段是否被直接写入实体或参与计算；是否重新查库/规则计算 |
| R-03 | **只增账本 + 唯一幂等键**：`biz_credit_ledger` / `biz_commission_ledger` / `biz_prepay_ledger` 只允许 INSERT 新流水，禁止 UPDATE 金额或 DELETE；必须写唯一 `idempotent_key`，格式符合 `docs/03 §4`（如 `credit:freeze:{orderId}`、`commission:payout:{withdrawId}`）；冲正/追回/调整只插负数行 | BLOCKER | grep `UPDATE biz_credit_ledger` / `UPDATE biz_dist_commission_ledger` / `DELETE FROM biz_.*ledger`；检查 `idempotent_key` 拼接与唯一键冲突幂等处理 |
| R-04 | **事务边界**：`@Transactional` 禁止同类自调用（代理失效）；禁止在事务内发起远程 HTTP 调用（支付下单/查单/退款/短信/OSS）；资金状态变更与外部调用分离（先落库锁状态 → 外部调用 → 回调/查单补偿） | BLOCKER | 新增 `@Transactional` 方法内是否 `this.xxx()` 同类调用；事务方法内是否出现 HTTP client / 第三方 SDK 调用 |
| R-05 | **CAS 并发控制**：库存锁定/扣减、授信冻结/释放、状态流转必须使用条件 `UPDATE`（`WHERE status = ? / version = ? / available >= ?`）或乐观锁，并校验影响行数 `== 1`；禁止无保护的“先 SELECT 再 UPDATE” | BLOCKER | 新增的库存/额度/状态更新 SQL 是否带条件并检查返回值 |
| R-06 | **秒退与配货锁单互斥**：`PAID_WAIT_PICK → PICKING`（开始配货/打印送货单）与 `PAID_WAIT_PICK → CANCELLED`（自助秒退）必须原子互斥（条件 UPDATE 仅一方成功）；进入 `PICKING` 后禁止自助秒退 | BLOCKER | 事件/状态常量名；两侧更新是否都以 `status='PAID_WAIT_PICK'` 为条件并校验 affected == 1 |
| R-07 | **线下对公已核销禁止自助秒退**：`channel = OFFLINE_TRANSFER` 且 `offline_verify_status = VERIFIED` 的订单禁止自助秒退，必须走后台售后（退预存款 `PREPAY` 或线下退回 `MANUAL_REFUND`） | BLOCKER | 秒退入口是否显式拦截该组合并返回契约错误码；后台售后退款类型分支 |
| R-08 | **买赠退货累计差分**：`biz_return_gift_deduct` 以 `UNIQUE(order_id, gift_line_id)` 为幂等锚点；累计差分 `GiftDeduct_n = max(0, Entitled_0 - Entitled_n)`，`Entitled_0` 为原下单应享快照；本次扣减大于本次主品应退时**实退为 0**，差额写入 `biz_return_gift_debt`；同一赠品不得重复扣 | BLOCKER | 退货审核服务中赠品扣减公式、`ON DUPLICATE KEY`/条件更新、`biz_return_gift_debt` 写入分支 |
| R-09 | **运费退还规则**：仅**整单未配货取消**或**整单全退**才退运费；部分退货、破损仅退款一律不退运费 | BLOCKER | 退款计算中 `freight_refund_amount` 的判定条件是否严格为整单全退/整单未配货取消 |
| R-10 | **逾期锁单与解封**：逾期判定统一 SQL `DATE_ADD(due_date, INTERVAL grace_days DAY) < CURDATE()`（不得用应用服务器时间替代）；任意一张未结清账单逾期超宽限期即置 `OVERDUE_LOCKED`；结清只解封 `OVERDUE_LOCKED`，**不得覆盖人工 `FROZEN`**（`manual_frozen`） | BLOCKER | 逾期 SQL 文本与时间来源；解封 `UPDATE` 的 `SET status = CASE WHEN manual_frozen = 1 THEN 'FROZEN' ELSE 'NORMAL' END` |
| R-11 | **模式 A 赊销确认二次校验**：业务员代下单（`WAIT_OWNER_CONFIRM`）老板确认事务内必须二次校验授信账户 `status == 'NORMAL'`（含重新逾期判定）且可用额度充足，才冻结额度并直接流转 `PAID_WAIT_PICK`（不经过 `WAIT_PAY`）；留存确认人/时间/IP | BLOCKER | 确认服务是否 `SELECT ... FOR UPDATE`/条件事务重新读取账户状态；状态流转目标 |
| R-12 | **佣金账户与提现/退货**：余额变更必须事务内 `SELECT ... FOR UPDATE` 锁 `biz_commission_account` 校验并扣减；打款插负数 `PAYOUT` 流水（`commission:payout:{withdrawId}`），**不拆分/不改写原正数 EARN 行**；已解锁未打款期间退货必须原子锁回（条件 `AVAILABLE → LOCKED_CLAWBACK`）并插负数 `REVERSAL`，已打款行保持 `WITHDRAWN` 并插负数 `REVERSAL`；`available_balance` 允许为负挂账；`MAX_COMMISSION_LEVEL = 2` 硬上限，不得向 >2 级派发；禁止自购返佣 | BLOCKER | 提现审批/退货联动的锁与条件 UPDATE、负数流水、层级循环是否最多 2 级、buyerUserId 自购校验 |
| R-13 | **组织树子树重写与锁释放**：子树迁移 SQL 必须为 `CONCAT(NP.ancestor_path, NP.id, '/', B.id, '/', SUBSTRING(C.ancestor_path, CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1))`（或 `newParentId IS NULL` 迁根分支），且**先更新后代、再更新节点自身**；`GET_LOCK` 必须在 `try { ... } finally { RELEASE_LOCK }` 中释放；不得挂到自身/自身子树 | BLOCKER | 迁移 SQL 文本、执行顺序、`finally` 释放、环校验 |
| R-14 | **多门店与越权 / IDOR 防护**：`userId`、`currentStoreId`、门店成员角色（`OWNER`/`STAFF`）必须从服务端鉴权上下文读取，不得信任前端传入；所有按 ID 查询/操作订单、账单、回单、退货、售后接口必须校验归属门店；仅 `OWNER` 可确认赊销代下单、查看月结账单与还款、管理子账号；不得 `user.store_id` 写死 | BLOCKER | Controller/Service 方法中 storeId/userId 来源；按 ID 查询后的归属校验；`@SaCheckPermission`/角色判断 |
| R-15 | **工程合规与契约一致性**：禁用已移除的 `deleteBatchIds`（用 `deleteByIds`）；Flyway 已提交迁移只增不改（新增 `V2__*.sql`）；坐标统一 `gcj02`、水印时间戳用后端服务器时间；不得硬编码/日志打印密钥、token、手机号明文；状态/渠道/错误码必须引用 `docs/03` 枚举（其中 `biz_payment_record.channel` 仅真实资金渠道，`CREDIT` 仅订单结算标识；`UserStatus` 含 `DELETED`）；禁止修改/放宽 `ArchitectureGuardTest`、`docs/review-checklist.md`、`AGENTS.md §6.4` 反作弊条款或跳过 CI | BLOCKER | grep `deleteBatchIds`、`float`/`double` 金额字段、`log.*phone`/密钥字面量；Flyway 修改检查；禁用枚举魔法字符串；是否改动守卫文件 |

**补充判定**：
- 发现问题但不能百分之百确认时，按 `MAJOR` 报告并说明不确定点（要求给出证据路径与行号）；
- 只报告 `git diff <baseRef>...HEAD` 中的新增/修改内容，历史遗留问题可标 `MINOR` 且注明 `pre-existing`；
- 不得因“修复成本高”“只是测试代码”而降低等级。
