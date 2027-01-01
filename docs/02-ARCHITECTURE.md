# 02-ARCHITECTURE.md — 技术架构与关键设计（V1.1）

> 状态：已冻结（V1.1，2026-12-30）。与 [01-BUSINESS-RULES.md](01-BUSINESS-RULES.md) V1.1 保持一致；
> 枚举与错误码见 [03-ENUMS-AND-ERRORS.md](03-ENUMS-AND-ERRORS.md)。

## 1. 技术栈锁定表

| 层级 | 选型 | 版本（锁定） | 说明 |
|---|---|---|---|
| JDK | Eclipse Temurin (Adoptium) | **21.0.13.1 LTS** | `JAVA_HOME` 指向 `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot`；旧 JDK 8/11/17 保留但默认 PATH 不指向 |
| 后端框架 | Spring Boot | **4.1.3** | 模块化 starter：`spring-boot-starter-webmvc`、`spring-boot-starter-validation`、`spring-boot-starter-actuator`、`spring-boot-starter-data-redis`、`spring-boot-starter-flyway` |
| 构建 | Apache Maven | **3.9.16** | `G:\maven-3.9\apache-maven-3.9.16`；旧 `G:\maven` 3.6.3 仅留档 |
| ORM | MyBatis-Plus | **3.5.19**（`mybatis-plus-spring-boot4-starter`） | 禁用已移除的 `deleteBatchIds`，统一使用 `deleteByIds` |
| 迁移 | Flyway | Boot 4 BOM 管理（`spring-boot-starter-flyway` + `flyway-mysql`） | **严禁裸 `flyway-core`**；已提交迁移只增不改 |
| 数据库 | MySQL | **8.4**（Docker 镜像 `mysql:8.4`） | InnoDB / utf8mb4 / `Asia/Shanghai`；**严禁 H2 代替** |
| 缓存/会话 | Redis | **7.x**（Docker 镜像 `redis:7.4-alpine`） | Sa-Token 会话存储、幂等锁、分布式锁 |
| 认证授权 | Sa-Token | **1.46.0**（`sa-token-spring-boot4-starter` + `sa-token-redis-template` + `sa-token-jackson3`） | 登录态存 Redis，序列化用 Jackson 3 |
| API 文档 | springdoc-openapi | **3.1.1**（`springdoc-openapi-starter-webmvc-ui`） | `/v3/api-docs`、`/swagger-ui.html` |
| JSON | Jackson 3 | Boot 4 默认（`tools.jackson`） | 统一配置 `BigDecimal` 与 `LocalDateTime` 序列化 |
| 测试 | JUnit 5 + SpringBootTest | Boot 4 管理 | 集成测试直连 Docker `mysql-test`（127.0.0.1:3307）与 `redis` |
| 管理后台 | Vue 3 + Vite + TypeScript + Element Plus | 待 `admin-web/` Sprint 初始化 | 包管理 pnpm **12.31.0**（本机 `pnpm -v` 实测） |
| 客户端 | Uni-app Vue 3 + TS + Pinia | 待 `app-uniapp/` Sprint 初始化 | iOS/Android/微信小程序，CLI 构建 + HBuilderX 云打包 |

> 版本锁定原则：任何升降级必须先更新本表并经项目负责人拍板；Boot 4.1.3 若遇兼容性阻断只汇报不自行降级。

## 2. 仓库结构与后端模块化单体

```
beverage-platform/                       (Monorepo)
├── docs/                                (01/02/03 契约文档)
├── docker/docker-compose.yml            (mysql-dev / mysql-test / redis)
├── .env.example                         (脱敏环境变量模板，可提交)
├── backend/                             (Spring Boot 4.1.3 单 Maven 工程)
│   ├── pom.xml
│   └── src/main/java/com/beverage/platform/
│       ├── BeveragePlatformApplication.java
│       ├── common/                      (ApiResult、全局异常、错误码、枚举、Jackson 配置、基础实体/MetaObject)
│       ├── auth/                        (登录、Sa-Token、用户/角色/权限、门店成员)
│       ├── customer/                    (biz_store、客户归属、公海、离职交接)
│       ├── product/                     (分类/SPU/SKU、四级价格、区域规则、买赠规则、常购)
│       ├── warehouse/                   (仓库、覆盖区域、库存、库存流水、调拨、运费模板)
│       ├── order/                       (订单、明细分快照、退货、赠品扣减/欠款、自助秒退)
│       ├── payment/                     (微信/支付宝/对公转账、回调、退款、WireMock 方案 A)
│       ├── credit/                      (授信账户、月结账单、还款核销、授信/预存流水)
│       ├── dist/                        (组织关系树、佣金规则/流水、提现打款)
│       ├── sfa/                         (拜访打卡、水印、代下单)
│       ├── invoice/                     (发票抬头、开票申请)
│       ├── export/                      (5 张标准 Excel 导出：订单/出库/对账/账龄/佣金打款，只读 JdbcTemplate 报表查询)
│       └── job/                         (自动收货、自动逾期锁、账单生成、公海回收、锁库释放)
└── admin-web/  app-uniapp/              (Sprint 后续初始化)
```

### 2.1 分包依赖方向（严禁循环依赖）

```mermaid
flowchart LR
    common["common（无业务依赖）"]
    auth --> common
    customer --> auth
    product --> common
    warehouse --> product
    order --> product
    order --> warehouse
    order --> customer
    payment --> order
    credit --> order
    credit --> customer
    credit --> payment
    dist --> order
    dist --> credit
    sfa --> customer
    sfa --> product
    invoice --> order
    export --> common
    job --> order
    job --> credit
    job --> dist
    job --> customer
    job --> payment
```

- 规范：跨模块调用只能通过模块对外暴露的 `xxx.facade`（接口）/ `xxx.api` 包；模块内部 `service`、`mapper`、`entity` 不跨模块引用。
- `common` 只依赖 Spring/Jackson/MyBatis-Plus 基础库，不依赖任何业务模块。
- 单工程按包分层，后续若需要可平滑拆多模块；用 ArchUnit 测试固化为 CI 门禁（Sprint 1 起）。

### 2.2 后端关键分层
`controller（参数校验 + 鉴权注解） → facade/app service（事务边界） → domain service → mapper（MyBatis-Plus）`；
DTO/VO 与 Entity 严格分离，Controller 不直接返回 Entity。

## 3. Docker Compose 运行拓扑

```mermaid
flowchart TB
    subgraph Host["Windows 开发机（Docker Desktop / WSL2）"]
        BE["backend（mvn spring-boot:run / 测试 JVM）"]
        DEV["mysql-dev :3306（volume ./data/mysql-dev）"]
        TEST["mysql-test :3307（tmpfs /var/lib/mysql）"]
        REDIS["redis :6379（requirepass，noeviction）"]
    end
    BE -->|jdbc 127.0.0.1:3306 beverage_dev| DEV
    BE -->|jdbc 127.0.0.1:3307 beverage_test（mvn test）| TEST
    BE -->|redis://127.0.0.1:6379 db0/dev db15/test| REDIS
```

| 服务 | 镜像 | 端口（仅绑定 127.0.0.1） | 数据持久化 | 健康检查 | 用途 |
|---|---|---|---|---|---|
| `mysql-dev` | `mysql:8.4` | `${MYSQL_DEV_PORT:-3306}` | bind `./data/mysql-dev` | `mysqladmin ping` 5s 间隔 / 30 次 | 本地开发默认库 `beverage_dev` |
| `mysql-test` | `mysql:8.4` | `${MYSQL_TEST_PORT:-3307}` | **tmpfs**（重启即清空） | `mysqladmin ping` | `mvn test` 真实 MySQL 集成测试库 `beverage_test` |
| `redis` | `redis:7.4-alpine` | `${REDIS_PORT:-6379}` | 无 AOF/RDB（开发期） | `redis-cli ping` | Sa-Token 会话（dev db0，test db15） |

- 所有口令由根目录 `.env`（被忽略）或 compose 内默认占位值注入，`.env.example` 只放脱敏占位。
- 文件统一 UTF-8 + LF，容器内不写死 Windows 绝对路径（数据卷使用相对路径 `./data/...`）。
- 启动命令：`docker compose -f docker/docker-compose.yml up -d mysql-dev mysql-test redis`。

## 4. 核心架构铁律（与 AGENTS.md 第 3 节一致）

1. 金额：DB `DECIMAL(12,2)`，Java `BigDecimal`；除法/比例显式 `RoundingMode.HALF_UP` + `setScale(2, HALF_UP)`；禁止 float/double。
2. 后端重算：下单/改单/退货/赠品扣减/佣金/运费一律按 DB 重算；不信任前端金额、单价、折扣、库存、权限字段。
3. 记账式账本：`biz_credit_ledger`、`biz_commission_ledger`、`biz_prepay_ledger` 只增不删，带 `UNIQUE(idempotent_key)`；冲正/退货追回/人工调整只插新流水（负数）。
4. 并发：库存锁定/扣减、配货锁单 vs 自助秒退、授信额度冻结/释放，均使用条件 `UPDATE`（原子 CAS / `version` 乐观锁）并校验影响行数 `== 1`；禁止无保护的“先 SELECT 再 UPDATE”。
5. 事务边界：`@Transactional` 只包本地落库；禁止事务内远程 HTTP 调用（支付下单/查单/退款/短信/OSS）；外部调用前后以状态机 + 回调 + 查单补偿衔接。
6. 多租户/越权防护：`userId/currentStoreId/role` 只从服务端鉴权上下文读取（Sa-Token 登录态 + 数据库实时校验成员关系），不得信任请求体 `storeId`；所有按 ID 查询/操作订单、账单、回单、退货的接口必须校验归属权（防 IDOR）。
7. 坐标：门店档案与拜访打卡坐标统一 `gcj02`；水印时间戳使用后端服务器时间。
8. 密钥：仓库不含任何真实密钥；测试证书放 `local-secrets/`（已忽略）或测试资源占位。

## 5. 四张核心状态机

### 5.1 订单状态机

```mermaid
stateDiagram-v2
    [*] --> WAIT_OWNER_CONFIRM: 业务员代下单(赊销)
    [*] --> WAIT_PAY: 用户自助下单(现结/对公)
    WAIT_OWNER_CONFIRM --> PAID_WAIT_PICK: 老板确认(二次校验 status==NORMAL 且额度足额) → 冻结额度 → 直接待配货
    WAIT_OWNER_CONFIRM --> CANCELLED: 老板拒绝 / 24h 锁库超时
    WAIT_PAY --> PAID_WAIT_PICK: 线上支付成功 / 对公回单财务核销
    WAIT_PAY --> CANCELLED: 用户取消 / 超时自动取消(释放库存锁)
    PAID_WAIT_PICK --> CANCELLED: OWNER 自助秒退(仅线上/额度释放; 对公已核销须走售后)
    PAID_WAIT_PICK --> PICKING: 仓库开始配货/打印送货单(原子锁单 CAS)
    PICKING --> SHIPPED: 仓库出库(扣减锁定库存→出库, 赊销入账单, 写库存流水)
    SHIPPED --> RECEIVED: 签收回传 / 满 15 天自动收货
    RECEIVED --> COMPLETED: 售后期结束且无售后
    PAID_WAIT_PICK --> REFUNDING: 对公已核销单发起售后
    PICKING --> REFUNDING: 售后审核通过
    SHIPPED --> REFUNDING: 退货/破损理赔审核通过
    RECEIVED --> REFUNDING: 售后期内退货/破损
    REFUNDING --> REFUNDED: 退款完成(整单全退)/部分退款后回原状态
    CANCELLED --> [*]
    REFUNDED --> [*]
    COMPLETED --> [*]
```

- 赊销代下单（`WAIT_OWNER_CONFIRM`）经老板确认并冻结额度后**直接进入 `PAID_WAIT_PICK`，不经过 `WAIT_PAY`**；代下单仅有的失败/超时出口统一并入 `CANCELLED`（`cancel_type = TIMEOUT_CANCEL` 或 `ADMIN_CANCEL`），不存在独立的 `EXPIRED` 状态。
- 自助秒退（`PAID_WAIT_PICK → CANCELLED`）与配货锁单（`PAID_WAIT_PICK → PICKING`）并发互斥：
  `UPDATE biz_order SET status = 'PICKING', version = version + 1 WHERE id = ? AND status = 'PAID_WAIT_PICK' AND version = ?` 与
  `UPDATE biz_order SET status = 'CANCELLED' ... WHERE id = ? AND status = 'PAID_WAIT_PICK'` 二者只有一方影响行数 == 1。
- 对公已核销单（`payment_channel = OFFLINE_TRANSFER` 且 `offline_verify_status = VERIFIED`）禁止自助秒退，只能走后台售后：退款至预存款或线下人工退回。
- Sprint 2 Task 2.2 售后说明：以上 `* --> REFUNDING` 箭头仅表达售后会阻止原履约流转；**实现以 `docs/api/return.md` §2 为准——售后期间不把订单主状态改为 `REFUNDING`（保持原履约状态，避免触发自助秒退补偿条件 (c)），仅整单主品全部退清且无在途退货时在完成事务中置 `REFUNDED` + `cancel_type='AFTER_SALE_REFUND'`**。

### 5.2 退货 / 售后单状态机

```mermaid
stateDiagram-v2
    [*] --> PENDING: 用户提交退货/破损理赔(拍照)
    PENDING --> APPROVED: 后台审核通过
    PENDING --> REJECTED: 审核驳回
    APPROVED --> GOODS_RECEIVED: 仓库确认收到退货(区分良品入库/报损入库)
    APPROVED --> COMPLETED: 破损仅退款(无需收货, 直接退款)
    GOODS_RECEIVED --> COMPLETED: 退款完成(原路/预存款/线下/赊销冲抵)
    COMPLETED --> [*]
    REJECTED --> [*]
```

- 退货完成事务内：累计差分计算赠品应扣 → 更新 `biz_return_gift_deduct`（`UNIQUE(order_id, gift_line_id)`）→ 若 `giftDeduct > mainRefundAmount`，本次实退 = 0，差额写入 `biz_return_gift_debt`。
- 运费：仅整单全退（`return_type` 覆盖全部主品行且订单未发货/整单）才退；部分退货、破损仅退款不退运费。
- 佣金联动：退货审核通过时同步触发佣金冲销/锁回（§8）。

### 5.3 授信账户状态机

```mermaid
stateDiagram-v2
    [*] --> NORMAL: 开户
    NORMAL --> FROZEN: 人工/风控冻结
    FROZEN --> NORMAL: 人工解冻(无逾期)
    NORMAL --> OVERDUE_LOCKED: 任一账单 DATE_ADD(due_date, INTERVAL grace_days DAY) < CURDATE()
    FROZEN --> OVERDUE_LOCKED: 任一账单逾期超宽限期(保留人工冻结标记)
    OVERDUE_LOCKED --> NORMAL: 全部逾期账单结清且无人工冻结
    OVERDUE_LOCKED --> FROZEN: 全部逾期账单结清但存在人工 FROZEN(只解封逾期,不覆盖人工冻结)
    FROZEN --> OVERDUE_LOCKED: 再次逾期
    NORMAL --> [*]: 销户
    CANCELLED_NOTE: 赊销代下单确认瞬间必须二次校验 status == NORMAL
```

- 逾期判定统一 SQL（禁止应用服务器时间）：
  `EXISTS (SELECT 1 FROM biz_credit_bill b WHERE b.account_id = ? AND b.status <> 'SETTLED' AND DATE_ADD(b.due_date, INTERVAL ? DAY) < CURDATE())`
- 状态落库字段：`status`（`NORMAL/FROZEN/OVERDUE_LOCKED`）+ `manual_frozen`（0/1，人工冻结标记）双字段，确保解封逾期时不覆盖人工冻结。

### 5.4 佣金流水 / 提现状态机

```mermaid
stateDiagram-v2
    [*] --> WAIT_REPAYMENT: 订单支付/出库生成正数 EARN 流水（赊销未结清）
    [*] --> WAIT_AFTER_SALE: 现结订单生成正数 EARN 流水（直接待过售后期）
    WAIT_REPAYMENT --> WAIT_AFTER_SALE: 账单已结清但尚未过售后期（售后期满后解锁）
    WAIT_REPAYMENT --> INVALID: 解锁前退货（未入账，作废）
    WAIT_AFTER_SALE --> INVALID: 过售后期前退货（未入账，作废）
    WAIT_AFTER_SALE --> AVAILABLE: 过售后期且（赊销）账单已结清 → 金额计入 biz_commission_account.available_balance
    WAIT_REPAYMENT --> REVERSAL: 已回款但售后期内退货 → 原行保持/作废 + 负数冲销流水（账户未入账则不动余额）
    AVAILABLE --> LOCKED_CLAWBACK: 退货审核通过（条件 UPDATE 原子锁回 + 新插负数 REVERSAL 流水 + 账户余额扣减，可为负）
    AVAILABLE --> WITHDRAWN: 【兼容标记】按行核销时置位；新模型打款以负数 PAYOUT 流水 + 账户扣减为准，不改写原正数收入行
    WITHDRAWN --> WITHDRAWN: 退货审核通过：原行保持 WITHDRAWN 不变，另插新负数 REVERSAL 流水并扣减账户余额（负余额挂账追偿）
    PAYOUT_NOTE: 提现打款：新插一条负数 PAYOUT 流水（status=PAID, idempotent_key=commission:payout:{withdrawId}），不拆分/不改写原有正数收入行
    LOCKED_CLAWBACK --> [*]
    INVALID --> [*]
    REVERSAL --> [*]
    PAYOUT --> [*]
```

- **账户汇总模型（`biz_commission_account`，`user_id UNIQUE`）**：每个佣金受益人一个账户，字段 `available_balance`（可提现余额，**允许为负**用于已打款后退货的挂账追偿）、`frozen_withdraw_amount`（提现审核中冻结）、`total_withdrawn`（累计已打款）、`version`。所有余额变更均在事务内 `SELECT ... FOR UPDATE` 锁定该账户行后校验并扣减；`biz_dist_commission_ledger` 为只增账本，正数 EARN 行不改写金额，提现打款与退货追回均以新的负数流水记账。
- 提现打款审批：`SELECT ... FOR UPDATE` 锁定 `biz_commission_account`，校验 `frozen_withdraw_amount >= 申请金额` 且无 `LOCKED_CLAWBACK` / 待处理退货冲销 → 扣减 `frozen_withdraw_amount`、累加 `total_withdrawn` → **新插负数 `PAYOUT` 流水**（不拆分/不改写原正数收入行）→ 提现申请置 `PAID`。
- 退货审核：条件 `UPDATE biz_dist_commission_ledger SET status = 'LOCKED_CLAWBACK' WHERE id = ? AND status = 'AVAILABLE'`，影响行数 1 才继续插入 `REVERSAL` 负数流水并扣减账户余额（允许为负）。

## 6. 买赠退货累计差分公式

对每个订单 `order_id` 与每条赠品明细 `gift_line_id`（`biz_order_item.item_type = 'GIFT'`，快照 `gift_ref_price`）：

**已扣累计（幂等锚点）**：`D0 = biz_return_gift_deduct.deduct_amount WHERE order_id = ? AND gift_line_id = ?`（首次为 0，行由 `UNIQUE(order_id, gift_line_id)` 保证唯一，累加用 `INSERT ... ON DUPLICATE KEY UPDATE` 或条件更新并在事务内行锁）。

**本次退货后剩余有效主品**（按同一赠品规则关联的主品集合 `M`，`A0` 为原单该礼品规则适配的主品实付总额，`Q0` 为主品箱数）：

```
A_n = A0 - Σ(本次及历史已审核通过主品退货实付金额)      -- 实付净额口径（不含运费）
Q_n = Q0 - Σ(本次及历史已审核通过主品退货箱数)

-- 门槛型（满额送）: 门槛金额 T, 赠品件数/价值 G_total = Σ(gift_qty * gift_ref_price)
Entitled_n = (A_n >= T) ? G_total : 0

-- 买赠型（买 X 送 Y，累计箱数阶梯）: 每满 X 箱送 Y 份
Entitled_n = floor(Q_n / X) * Y * gift_ref_price
```

**本次应新增扣减与实退**：

```
-- Entitled_0 = 原下单时应享赠品总额快照（门槛型 G_total 或买赠型 floor(Q0/X)*Y*gift_ref_price）
GiftDeduct_n = max(0, Entitled_0 - Entitled_n)           -- 相对原下单应享额度的累计应扣（单调不减）
NewDeduct    = max(0, GiftDeduct_n - D0)                 -- 本次新增扣减（单调不减，保证同一赠品不重复扣）
MainRefund   = Σ(本次退货主品行 refund_subtotal)          -- 本次主品应退金额（后端重算）
FreightRefund= (本次为整单全退或整单未配货取消) ? order.freight_amount : 0

if (MainRefund + FreightRefund >= NewDeduct):
    ActualRefund = MainRefund + FreightRefund - NewDeduct
    DebtDelta    = 0
else:
    ActualRefund = 0
    DebtDelta    = NewDeduct - (MainRefund + FreightRefund)   -- 写入 biz_return_gift_debt 赠品欠款
```

- 所有金额 `BigDecimal`，`setScale(2, RoundingMode.HALF_UP)`；
- `biz_return_gift_deduct.deduct_amount` 更新为 `GiftDeduct_n`；
- `biz_return_gift_debt` 记录 `order_id / return_id / gift_line_id / debt_amount / status(UNPAID/OFFSET/PAID)`，后续退款或还款优先冲抵（`OFFSET` 时插负数记录，不删不覆盖）。
- 若客户选择「退回赠品」：退货入库确认后对应赠品行按 `GOOD_STOCK/SCRAP` 入隔离库存，同样更新 `deduct_amount` 但不产生退款扣减（`refund_deduct_type = GIFT_RETURNED`）。

## 7. 月结次月 15 号核销 / 佣金联动伪代码

```text
// ========= 每日 00:05 定时任务（job）: 账单生成与逾期锁定 =========
@Scheduled(cron = "0 5 0 * * ?")
void dailyCreditCycle() {
    cutoffBasis = sysConfig.get("bill_cutoff_basis"); // SHIPPED_AT | RECEIVED_AT
    repayDay    = sysConfig.getInt("repay_day_of_month"); // 15
    graceDays   = sysConfig.getInt("credit_grace_days");  // 3

    // 1) 生成上一自然月账单（按出库日或收货日归月）
    for (order in shippedCreditOrdersNotBilled(cutoffBasis, lastMonth)) {
        // 归属期 = 2026-12（对应到期日 = 2027-01-15）
        billMonth   = periodOf(order, cutoffBasis);           // YYYY-MM
        dueDate     = nextMonthDay(billMonth, repayDay);      // DATE 类型, 0 点
        bill = upsertBill(accountId = order.storeAccountId, billMonth, dueDate) // 幂等键 bill:{accountId}:{billMonth}
        insertCreditBillOrder(bill.id, order.id, order.creditPayableAmount)       // 部分唯一索引防重
        order.bill_id = bill.id; bill.total_amount += order.creditPayableAmount
    }

    // 2) 逾期判定（只用数据库日期）
    //    SELECT account_id, MIN(due_date) FROM biz_credit_bill
    //    WHERE status <> 'SETTLED' AND DATE_ADD(due_date, INTERVAL #{graceDays} DAY) < CURDATE()
    //    GROUP BY account_id
    overdueAccountIds = findOverdueAccounts(graceDays);
    for (accountId in overdueAccountIds) {
        // 条件更新: 幂等, 不覆盖 manual_frozen
        UPDATE biz_credit_account
           SET status = 'OVERDUE_LOCKED', overdue_locked = 1, version = version + 1
         WHERE id = #{accountId} AND status IN ('NORMAL','FROZEN')
        notifyOwnerAndSalesman(accountId, "CREDIT_OVERDUE_LOCKED");
    }

    // 3) 售后期满 → 佣金解锁（非赊销现结单）
    //    WAIT_AFTER_SALE → AVAILABLE where after_sale_expire_at < NOW() and not in return
    // 4) 自动收货: shipped_at + auto_receive_days < NOW() → RECEIVED
    // 5) 公海回收: last_order_at + customer_public_sea_days < NOW() → 解除归属
    // 6) 释放超时锁库: 24h 锁库过期订单 → CANCELLED + 释放库存锁/授信冻结
}

// ========= 还款/核销（财务确认对公或支付回调） =========
@Transactional
void confirmRepayment(repaymentId, operatorId) {
    repayment = lockForUpdate(repaymentId);                // SELECT ... FOR UPDATE
    if (repayment.status == SUCCESS) return;               // 幂等
    // 1) 预存/资金入账 (biz_credit_repayment) + 预存流水 (biz_prepay_ledger, idempotent_key 唯一)
    // 2) 按最早到期账单优先冲抵（支持财务手动指定账单顺序覆盖）
    remaining = repayment.amount;
    for (bill in lockBillsOrderByDueDate(accountId)) {     // 行锁, 防并发核销
        if (remaining <= 0) break;
        offset = min(remaining, bill.unpaid_amount);
        // 插授信流水 CREDIT_BILL_REPAY(-offset, idempotent_key='credit:repay:{repaymentId}:{billId}')
        bill.paid_amount += offset; bill.unpaid_amount -= offset;
        bill.status = (unpaid == 0) ? 'SETTLED' : 'PART_PAID';
        remaining -= offset;
    }
    // 3) 结清券: 该账单下每单在“账单全部结清”时解锁佣金（若已过售后期）并同步入账佣金账户
    for (bill in settledBills(accountId)) {
        for (ledger in selectEntries(bill.orders, status='WAIT_REPAYMENT', after_sale_expire_at < NOW())) {
            affected = UPDATE biz_dist_commission_ledger SET status = 'AVAILABLE', available_time = NOW()
                        WHERE id = ledger.id AND status = 'WAIT_REPAYMENT';
            if (affected == 1) creditCommissionAccount(ledger.userId, ledger.commission_amount); // 行锁账户 available_balance += amount
        }
    }
    // 4) 逾期解锁: 该账户是否仍有逾期未结账单?
    boolean stillOverdue = existsUnsettledOverdueBill(accountId, graceDays);
    if (!stillOverdue) {
        // 只解封 OVERDUE_LOCKED: 有 manual_frozen 则回 FROZEN, 否则 NORMAL
        UPDATE biz_credit_account
           SET status = CASE WHEN manual_frozen = 1 THEN 'FROZEN' ELSE 'NORMAL' END,
               overdue_locked = 0, version = version + 1
         WHERE id = #{accountId} AND status = 'OVERDUE_LOCKED'
    }
    // 5) 赠品欠款冲抵: 若存在 UNPAID 赠品欠款, 用还款余额优先冲抵（biz_return_gift_debt -> OFFSET）
}

// ========= 佣金提现申请（用户） =========
@Transactional
void submitWithdraw(userId, requestNo, amount) {
    // 幂等键: withdraw:{userId}:{requestNo}
    account = SELECT * FROM biz_commission_account WHERE user_id = ? FOR UPDATE;   // 行锁
    if (account == null || account.available_balance < amount)
        throw BizException(COMMISSION_BALANCE_INSUFFICIENT);
    UPDATE biz_commission_account
       SET available_balance = available_balance - amount,
           frozen_withdraw_amount = frozen_withdraw_amount + amount,
           version = version + 1
     WHERE user_id = ? AND available_balance >= amount;       // 条件更新, 影响行数必须 == 1
    insertCommissionWithdraw(status='PENDING_REVIEW', ...);
}

// ========= 佣金打款审批（财务） =========
@Transactional
void approveWithdraw(withdrawId, operatorId) {
    withdraw = lockForUpdate(withdrawId);
    if (withdraw.status != 'PENDING_REVIEW') throw BizException(WITHDRAW_STATUS_INVALID);
    // 事务内 SELECT ... FOR UPDATE 锁定佣金账户行，校验冻结金额与余额
    account = SELECT * FROM biz_commission_account WHERE user_id = #{withdraw.userId} FOR UPDATE;
    if (account.frozen_withdraw_amount < withdraw.amount) throw BizException(COMMISSION_BALANCE_INSUFFICIENT);
    if (existsPendingReturnForUser(withdraw.userId)) throw BizException(COMMISSION_CLAWBACK_PENDING);
    // 扣减冻结、累加已打款（条件更新, 影响行数 == 1）
    affected = UPDATE biz_commission_account
                  SET frozen_withdraw_amount = frozen_withdraw_amount - #{withdraw.amount},
                      total_withdrawn = total_withdrawn + #{withdraw.amount},
                      version = version + 1
                WHERE user_id = #{withdraw.userId} AND frozen_withdraw_amount >= #{withdraw.amount};
    if (affected != 1) throw BizException(COMMISSION_BALANCE_INSUFFICIENT);
    // 提现打款插负数 PAYOUT 流水：不拆分/不改写原有正数收入行
    INSERT INTO biz_dist_commission_ledger
        (user_id, entry_type='PAYOUT', commission_amount = -withdraw.amount, status='PAID',
         withdraw_id = withdraw.id, idempotent_key = CONCAT('commission:payout:', withdraw.id), ...)
    withdraw.status = 'PAID'; withdraw.paid_at = NOW(); withdraw.operator_id = operatorId;
}

// ========= 提现驳回（财务） =========
@Transactional
void rejectWithdraw(withdrawId) {
    withdraw = lockForUpdate(withdrawId);
    if (withdraw.status != 'PENDING_REVIEW') throw BizException(WITHDRAW_STATUS_INVALID);
    UPDATE biz_commission_account
       SET available_balance = available_balance + #{withdraw.amount},
           frozen_withdraw_amount = frozen_withdraw_amount - #{withdraw.amount},
           version = version + 1
     WHERE user_id = #{withdraw.userId} AND frozen_withdraw_amount >= #{withdraw.amount};
    withdraw.status = 'REJECTED';
}

// ========= 退货审核通过（佣金联动） =========
@Transactional
void onReturnApproved(returnOrder) {
    // 先锁订单关联佣金流水
    for (ledger in selectForUpdate(commissionLedgerByOrder(returnOrder.orderId))) {
        if (ledger.entry_type != 'EARN') continue;
        claw = clawbackAmount(ledger, returnOrder);
        // clawbackAmount: PROPORTIONAL = ledger.commission_amount * returnMainAmount / orderPaidAmount (HALF_UP 2位); FULL_ORDER = ledger.commission_amount 全额
        switch (ledger.status) {
            case WAIT_REPAYMENT, WAIT_AFTER_SALE -> {
                // 未解锁未入账：直接作废，账户余额不动
                UPDATE biz_dist_commission_ledger SET status='INVALID' WHERE id=ledger.id AND status=ledger.status;
            }
            case AVAILABLE -> {
                // 原子锁回: 仅当仍为 AVAILABLE 才成功 → 插负数 REVERSAL 流水 + 账户余额扣减（可为负）
                affected = UPDATE biz_dist_commission_ledger SET status='LOCKED_CLAWBACK'
                            WHERE id=ledger.id AND status='AVAILABLE';
                if (affected == 1) {
                    insertNegativeReversalLedger(ledger, claw, idempotent_key='commission:reversal:{returnId}:{ledgerId}');
                    debitCommissionAccount(ledger.userId, claw);   // 行锁账户 available_balance -= claw（允许为负 → 挂账追偿）
                }
            }
            case WITHDRAWN -> {
                // 已打款覆盖的行：原行保持 WITHDRAWN 不变，另插负数 REVERSAL 流水并从账户余额抵扣（负余额从未来可提现抵扣）
                insertNegativeReversalLedger(ledger, claw, idempotent_key='commission:reversal:{returnId}:{ledgerId}');
                debitCommissionAccount(ledger.userId, claw);
            }
            default -> {}
        }
    }
}
```

## 8. 分销组织树子树前缀重写 SQL（修正版）与分布式锁释放

`biz_dist_relation` 约定：`ancestor_path` 为从根到**父节点**的路径，**首尾均带斜杠**（根节点为 `/`；根的直接子节点 `ancestor_path = '/{rootId}/'`）。节点自身完整路径 = `ancestor_path + id + '/'`。

### 8.1 新增子节点
```sql
INSERT INTO biz_dist_relation (id, parent_id, ancestor_path, depth, ...)
SELECT #{id}, p.id, CONCAT(p.ancestor_path, p.id, '/'), p.depth + 1, ...
  FROM biz_dist_relation p WHERE p.id = #{parentId};
```

### 8.2 子树迁移（把节点 B 挂到新父节点下，重写其全部后代路径）

在应用层事务中执行，先 `GET_LOCK` 串行化树变更，**`finally` 必须释放锁**。重写 SQL 分为**先更新后代、再单独更新节点 B 自身**两步（顺序不可颠倒：后代的 `SUBSTRING` 起点依赖节点 B **更新前**的 `B.ancestor_path`）。

约定记号：
- `OLD_PREFIX = CONCAT(B.ancestor_path, B.id, '/')`（B 自身的旧完整路径，亦为全部后代 `ancestor_path` 的公共前缀）；
- `NEW_PREFIX(新父 NP) = CONCAT(NP.ancestor_path, NP.id, '/', B.id, '/')`（B 挂到 NP 下后，B 的后代应共享的新 `ancestor_path` 前缀）。

**分支 A：`newParentId` 非空（挂到某个父节点 NP 下）**

```sql
-- 第一步（先更新后代，不含 B 自身）：剥离 OLD_PREFIX，拼上 NEW_PREFIX
-- NEW 后代 ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/', B.id, '/',
--                                SUBSTRING(C.ancestor_path, CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1))
UPDATE biz_dist_relation AS C
  JOIN biz_dist_relation AS B  ON B.id  = #{movedNodeId}
  JOIN biz_dist_relation AS NP ON NP.id = #{newParentId}
   SET C.ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/', B.id, '/',
                                SUBSTRING(C.ancestor_path,
                                          CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1)),
       C.depth = C.depth + (NP.depth + 1 - B.depth)   -- depthDelta = 新 B 深度 - 旧 B 深度
 WHERE C.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%');

-- 第二步（再单独更新节点 B 自身）：ancestor_path 指向 NP 的自身路径，depth = NP.depth + 1
UPDATE biz_dist_relation AS B
  JOIN biz_dist_relation AS NP ON NP.id = #{newParentId}
   SET B.parent_id = NP.id,
       B.ancestor_path = CONCAT(NP.ancestor_path, NP.id, '/'),
       B.depth = NP.depth + 1
 WHERE B.id = #{movedNodeId};
```

**分支 B：`newParentId IS NULL`（迁为根节点：`ancestor_path = '/'`、`depth = 0`）**

```sql
-- 第一步（先更新后代）：新父为空时 NEW 前缀 = CONCAT('/', B.id, '/')
UPDATE biz_dist_relation AS C
  JOIN biz_dist_relation AS B ON B.id = #{movedNodeId}
   SET C.ancestor_path = CONCAT('/', B.id, '/',
                                SUBSTRING(C.ancestor_path,
                                          CHAR_LENGTH(CONCAT(B.ancestor_path, B.id, '/')) + 1)),
       C.depth = C.depth - B.depth                    -- 新 B 深度为 0：delta = 0 - B.depth
 WHERE C.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%');

-- 第二步（再单独更新节点 B 自身）
UPDATE biz_dist_relation
   SET parent_id = NULL, ancestor_path = '/', depth = 0
 WHERE id = #{movedNodeId};
```

> 前置校验：不能挂到自身或自身子树下（`newParentId = B.id` 或 `newParentId` 落在 `C.ancestor_path LIKE OLD_PREFIX || '%'` 范围内一律拒绝）。组织关系树不限深度，`MAX_COMMISSION_LEVEL = 2` 仅约束佣金派发层级。

Java 端（`dist` 模块）伪代码：

```java
String lockName = "dist:relation:tree";
Integer got = jdbcTemplate.queryForObject("SELECT GET_LOCK(?, 10)", Integer.class, lockName);
if (got == null || got != 1) throw new BizException(DistErrorCode.TREE_LOCK_TIMEOUT);
try {
    // 1) 校验不能挂到自身子树下（C.ancestor_path LIKE CONCAT(B.ancestor_path, B.id, '/%') OR C.id = B.id）
    // 2) 子树深度重写 SQL（见上）
    // 3) 重新计算 depth 最大层级（组织树不限深度；仅佣金派发受 MAX_COMMISSION_LEVEL=2 约束，不影响树结构）
} finally {
    jdbcTemplate.queryForObject("SELECT RELEASE_LOCK(?)", Integer.class, lockName); // 必须在 finally 释放
}
```

> 限制说明：组织关系树深度不受限（不做 depth <= 2 校验）；佣金计算时只沿 `parent_id` 向上取 **1 级 / 2 级**直推与间推，`MAX_COMMISSION_LEVEL = 2` 为硬编码常量并写死在配置校验中（配置值 > 2 时启动/读取报错）。

## 9. 微信支付 APIv3 方案 A：WireMock 协议仿真细节

> 无真实商户号前，本地完全仿真微信支付 APIv3 的签名、验签、加解密与回调；切换真实商户后仅替换配置与基址。

### 9.1 仿真材料（放 `local-secrets/wechat/`，已 `.gitignore`；仓库内只保留 `.example` 占位或测试代码生成）
- 商户 RSA 2048 密钥对：`apiclient_key.pem`（商户私钥，仅本机使用）、`apiclient_cert.pem`；
- 平台证书 RSA 2048 密钥对：`platform_cert.pem` / `platform_key.pem`（用于模拟微信平台签名，供验签）；
- 32 字节 `APIv3Key`（测试值 `test-apiv3-key-32bytes-0000000000`，仅本地）；
- 商户证书序列号 `serial_no`、商户号 `mchid`、AppID（小程序/App 两套占位）。

### 9.2 WireMock 桩（`payment` 模块测试资源 `wiremock/wechat-pay-mappings/*.json`）
| 端点 | 方法 | 仿真内容 |
|---|---|---|
| `/v3/pay/transactions/jsapi` | POST | 校验 `Authorization: WECHATPAY2-SHA256-RSA2048 mchid="...",nonce_str="...",signature="...",timestamp="...",serial_no="..."` 合法（用商户证书公钥验签 + 请求体 SHA256 与 Authorization 中签名串比对）→ 返回 `{"prepay_id":"wx201410272009395522657a690389285100"}`；响应带 `Wechatpay-Serial`、`Wechatpay-Timestamp`、`Wechatpay-Nonce`、`Wechatpay-Signature`（平台私钥签名） |
| `/v3/pay/transactions/app` | POST | 同上返回 `prepayid` |
| `/v3/pay/transactions/id/{transaction_id}`、`/v3/pay/transactions/out-trade-no/{out_trade_no}` | GET | 返回 `trade_state: SUCCESS/NOTPAY/CLOSED` 仿真单据 |
| `/v3/pay/transactions/out-trade-no/{out_trade_no}/close` | POST | 返回 204 |
| `/v3/refund/domestic/refunds` | POST | 返回 `refund_id`、`status: PROCESSING/SUCCESS`，并可按配置回发退款回调 |
| `/v3/certificates` | GET | 返回加密的平台证书列表（`encrypt_certificate` AES-256-GCM），供客户端下载解密验签 |
| 支付/退款回调 | POST（测试主动投递） | 请求体 `{id, create_time, event_type: TRANSACTION.SUCCESS, resource_type: encrypt-resource, resource: {algorithm: AEAD_AES_256_GCM, ciphertext, associated_data, nonce}}`，`ciphertext` 按 APIv3Key 的 AES-256-GCM 加密 `{out_trade_no, transaction_id, trade_state, amount}`；请求头带平台签名，客户端必须验签后用 APIv3Key 解密 |

### 9.3 应用侧校验逻辑（`payment/wechat/WechatPayV3Client`）
1. **请求签名**：签名串 = `method\nurl_path\ntimestamp\nnonce_str\nbody\n`，商户私钥 SHA256withRSA 签名，Base64 放 `Authorization`。
2. **响应/回调验签**：按 `Wechatpay-Timestamp`（防重放 ±300s）、`Wechatpay-Nonce`、响应 `body\n` 拼串，用平台公钥验签 `Wechatpay-Signature`；失败直接拒绝。
3. **回调解密**：`APIv3Key` 32 字节，AES-256-GCM，`nonce` 12 字节、`associated_data` 作为 AAD，解密 `ciphertext` 得业务 JSON。
4. **幂等**：支付/退款回调按 `out_trade_no` / `refund_id` + `idempotent_key` 落库去重，重复回调返回成功应答。
5. **模式切换**：`wechat.pay.mode = MOCK`（WireMock `base-url=http://127.0.0.1:${wiremock.port}`）→ 拿到真实商户号后改为 `REAL`（`https://api.mch.weixin.qq.com`）并替换 `local-secrets/wechat/` 下证书，代码零改动。
6. 支付宝：使用官方开放平台**沙箱网关** `https://openapi-sandbox.dl.alipaydev.com/gateway.do`，同样以配置切换。

## 10. 拜访打卡：坐标系、水印与降级

- 坐标：App/小程序端原生 GPS 获取 **gcj02**（`uni.getLocation({type:'gcj02'})`），门店档案坐标同样存 `gcj02`（`lng`/`lat` 各 `DECIMAL(10,6)`，`coordinate_system` 字段固定 `gcj02`）。
- 距离：Haversine 公式（地球半径 6371000m），服务端计算并快照 `distance_m`；阈值 `sys_config.visit_distance_threshold_m`（默认 500m），超距须填异常外勤说明并落 `PENDING_REVIEW` 待审。
- 水印：客户端仅上传**原始照片**（不信任客户端时间）；后端 Java `BufferedImage` + `Graphics2D` 合成水印：
  - 右下/左下角绘制半透明黑底白字：`门店名称 / 拜访人 / 后端服务器时间 yyyy-MM-dd HH:mm:ss / 坐标 / 距离`；
  - 字体使用随包自带的可商用字体（如思源黑体子集，避免系统字体缺失导致中文乱码）；
  - 处理 JPEG EXIF 方向（先按 Orientation 旋转归一），叠加后按 0.85 质量重编码 JPEG 存 OSS，原图与加水印图分别保留 key；
  - 服务器时间在生成水印同一事务外先 `NOW()` 快照，记录 `punch_time`、`watermarked_at`。
- 小程序降级预案：`wx.getLocation` 因类目/隐私审核受限时：① 优先引导用户前往 **App 端**打卡（App 为主力端）；② 小程序内允许“拍照 + 手动选点（`wx.chooseLocation` 需授权）”并标记 `coordinate_source = MANUAL`，要求填写说明，进 `PENDING_REVIEW` 由主管人工确认；③ 不允许纯手填经纬度。所有降级打卡在 `biz_visit_log` 中标注 `degraded_flag`。

## 11. 三联送货单打印规范（241mm × 140mm）

- 仅仓库端使用，随订单发货生成；三联网格：存根联 / 客户联 / 回单联，每联宽约 80mm，垂直方向整页 140mm（针式连续纸 `241mm × 140mm`）。
- 前端（admin-web 订单详情“打印送货单”）生成独立打印页面（不依赖后端渲染 PDF），样式要点：

```css
@page { size: 241mm 140mm; margin: 0; }           /* 连续纸 241×140，无页边距 */
@media print {
  html, body { width: 241mm; height: 140mm; margin: 0; padding: 0; }
  .no-print { display: none !important; }          /* 隐藏打印/关闭按钮 */
  .delivery-sheet { width: 241mm; height: 140mm; display: flex; page-break-after: always;
                    font-family: "SimSun", "Noto Sans SC", monospace; font-size: 9pt; }
  .copy { width: 80.33mm; height: 140mm; box-sizing: border-box; padding: 2mm 2.5mm;
          border-right: 0.2mm dashed #000; overflow: hidden; }
  .copy:last-child { border-right: none; }
  table { width: 100%; border-collapse: collapse; }
  th, td { border: 0.2mm solid #000; padding: 0.6mm 1mm; }
  thead { display: table-header-group; }
  tr { page-break-inside: avoid; }
  .sheet-no { letter-spacing: 0.2mm; font-family: "Courier New", monospace; }
}
```

- 每联字段：单号/条形码（Code128，纯 SVG 生成，不引第三方付费字体）、下单时间、门店名称/地址/联系人/电话、收货地址、配送方式、商品行（品名/规格/箱数/单价/金额，赠品行标「赠品」0 元）、运费、应付合计、备注、收货人签字/日期（客户联与回单联留白）、业务员/司机、漏液破损签收说明。
- 份额宽 80.33mm × 3 ≈ 241mm；针式打印建议 `@media print` 下禁用浏览器“背景图形”也不影响黑白打印可读性；A4 兼容由后台“A4 等分 3 联”模式复用同一模板（`@page { size: A4 }` 并整体等比缩放 70%）。

## 12. 移动端构建与发布链路

- 代码仓库：`app-uniapp/`（uni-app Vue 3 + TS + Pinia，CLI 构建，`pnpm dev:mp-weixin`、`pnpm build:mp-weixin`、`pnpm build:app`），**不强制依赖 HBuilderX 本地 GUI 开发**。
- 微信小程序：CLI 产物 `dist/build/mp-weixin` 用微信开发者工具上传；`wx.getLocation` 需在小程序后台申请接口权限并写隐私协议声明（含降级预案 §10）。
- App（iOS/Android）：**HBuilderX 云打包**（发行 → 原生 App-云打包）：使用 DCloud 公共测试证书仅调试，正式发布需企业自行生成 Android keystore 与 iOS 证书/描述文件（存 `local-secrets/`，严禁入库）；
  - `manifest.json` 配置：微信开放平台 AppID、支付宝沙箱/正式 AppID、定位权限说明、隐私协议首启弹窗（同意前不初始化任何 SDK）；
  - Android：目标 API 随 HBuilderX 默认，签名 keystore 本地保管，渠道可加 `wgt` 热更新包；
  - iOS：`Export Compliance`（ITSAppUsesNonExemptEncryption = NO，仅 HTTPS）。
- **MacBook + Transporter 发布**：
  1. HBuilderX 云打包产出 `.ipa`（或 iOS 本地证书 + 生成 ipa）；
  2. 在 MacBook 安装 **Transporter**（App Store 免费）登录 Apple ID；
  3. 拖入 `.ipa` → 校验通过 → 交付至 App Store Connect；
  4. App Store Connect 填写：隐私政策 URL、用户隐私（位置/相机/相册用途描述）、演示账号（审核用：门店老板演示账号 + 演示门店，含赊销账单演示数据）、导出合规声明；
  5. 提交审核；Android 侧通过 HBuilderX 云打包的 apk/aab 上架各应用商店（华为/小米/OPPO/vivo/应用宝）。
- 账号注销入口、权限动态申请（定位/相机/相册/存储）须在首版具备。

## 13. 配置与日志约定

- `application.yml`（dev 默认连 127.0.0.1:3306 + redis 6379 db0；可用 `APP_MYSQL_DEV_URL` / `APP_MYSQL_USER` / `APP_MYSQL_DEV_PASSWORD` / `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` 覆盖），`src/test/resources/application-test.yml`（默认连 127.0.0.1:3307 `beverage_test` + redis 6379 db15；可用 `TEST_DB_HOST` / `TEST_DB_PORT` / `TEST_DB_NAME` / `TEST_DB_USER` / `TEST_DB_PASSWORD` 与 `TEST_REDIS_HOST` / `TEST_REDIS_PORT` / `TEST_REDIS_PASSWORD` 覆盖，默认值与 `docker/docker-compose.yml` 一致；CI 中 Redis service 无密码时以 `TEST_REDIS_PASSWORD=''` 覆盖）。
- 所有口令走环境变量 `${ENV_VAR:placeholder}`，默认值仅为本地占位；生产由部署环境注入。
- 日志：统一 `logback-spring.xml`（后续 Sprint 添加），禁止输出手机号明文、密钥、证书、回调密文原文；`biz_notify_log` 存 notify key，不存敏感明文。
- `project.build.sourceEncoding=UTF-8`，Surefire 显式 `-Dfile.encoding=UTF-8`，避免 Windows GBK 乱码。
