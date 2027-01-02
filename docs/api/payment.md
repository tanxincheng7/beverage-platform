# docs/api/payment.md — payment 支付域滚动接口契约（Sprint 1 / Task 1.5）

> 状态：滚动契约（Sprint 1 Task 1.5，2026-12-30）。表名/列名以 `V1__init.sql` + `V4__s1_payment_extension.sql` 为准；`V1`/`V2`/`V3` 未改动。
> 通用约定：`ApiResult<T>`；`BigDecimal` 输出 JSON 字符串（`setScale(2, HALF_UP)`）；`LocalDateTime` 为 `yyyy-MM-dd HH:mm:ss`；请求头 `satoken`。
> 范围：统一支付网关策略（微信 APIv3 真协议 / 支付宝 RSA2 / Mock 网关）、支付发起、微信与支付宝异步回调、线下对公转账回单审核（`OFFLINE_TRANSFER`）、真实 `OrderRefundTriggerSpi` 实现、主动查单与退款补偿服务。**不包含**赊销账本（Sprint 2）、售后退货退款（Sprint 2）、分账/对账（后续 Sprint）。

## 0. V4 增量（仅追加，不改 V1/V2/V3）

| 变更 | 说明 |
|---|---|
| `biz_payment_record.biz_type VARCHAR(24) NOT NULL DEFAULT 'ORDER'` | 支付业务类型：`ORDER`（订单支付）/ `CREDIT_REPAY`（Sprint 2 赊销还款回调路由，预留）；回调按此字段路由 |
| `biz_payment_record.bank_remark VARCHAR(128) NULL` | 对公转账打款银行备注/流水尾号（门店提交回单时填写） |
| `biz_payment_record` 索引 `idx_payment_out_trade_no (out_trade_no)` | 回调/查单按商户订单号定位 |
| `biz_payment_record` 索引 `idx_payment_status_update (status, update_time)` | `PaymentCompensationService` 扫描超时 `PAYING` 支付单 |
| `biz_refund_record` 唯一索引 `uk_refund_out_refund_no (out_refund_no)` | 渠道商户退款单号全局唯一，杜绝重复退款 |
| `biz_refund_record.retry_count INT NOT NULL DEFAULT 0` / `last_retry_time DATETIME NULL` | 退款补偿重试次数与最近重试时间 |
| `biz_refund_record` 索引 `idx_refund_status_update (status, update_time)` | `PaymentCompensationService` 扫描超时 `PENDING`/`PROCESSING` 退款单 |

## 1. 网关策略与配置

### 1.1 策略接口 `payment.gateway.PayGateway`
```java
boolean supports(PaymentChannel channel);
PayCreateResult createPay(PayCreateCommand command);     // 下单（JSAPI/APP/支付宝 App）
PayOrderQueryResult queryOrder(String outTradeNo);       // 主动查单（补偿）
void closeOrder(String outTradeNo);                      // 关单
PayRefundResult refund(PayRefundCommand command);        // 申请退款（同一 outRefundNo 幂等）
PayRefundQueryResult queryRefund(String outRefundNo, String outTradeNo); // 查询退款（微信仅用 outRefundNo；支付宝需原 outTradeNo）
```
- `PaymentGatewayRouter` 按渠道选择策略；若 `pay.mock.enabled=true` 且当前为 `dev`/`test` Profile，则统一选择 `MockPayGateway`；否则：`WECHAT_JSAPI`/`WECHAT_APP` → `WechatPayV3Gateway`，`ALIPAY_APP` → `AlipayAppGateway`。
- **Mock 隔离红线**：`MockPayGateway` 仅在 `@Profile({"dev","test"})` 且 `pay.mock.enabled=true` 时注册；`PaymentMockGuard` 在任何 `prod` Profile 激活且 `pay.mock.enabled=true` 时于启动阶段直接抛错拒绝启动。生产环境必须设置 `pay.mock.enabled=false`。
- **`CREDIT` 禁入支付表**：`biz_payment_record.channel` 仅允许 `WECHAT_JSAPI` / `WECHAT_APP` / `ALIPAY_APP` / `OFFLINE_TRANSFER`；服务端解析 `channel` 使用 `PaymentChannel` 枚举并显式拒绝 `CREDIT`（`422 PAY_422_001`），任何路径均不会向 `biz_payment_record.channel` 写入 `CREDIT`。

### 1.2 微信支付 APIv3（`WechatPayV3Gateway`，JDK 21 `java.net.http.HttpClient` 自封装）
配置前缀 `wechat.pay.*`：

| 配置键 | 说明 |
|---|---|
| `wechat.pay.mode` | `MOCK`（`base-url` 指向本地 WireMock 仿真）/ `REAL`（固定 `https://api.mch.weixin.qq.com`） |
| `wechat.pay.base-url` | MOCK 模式基址（默认 `http://127.0.0.1:8089`） |
| `wechat.pay.mchid` / `wechat.pay.app-id` / `wechat.pay.app-app-id` | 商户号 / 小程序 AppID / App AppID |
| `wechat.pay.merchant-serial-no` | 商户证书序列号 |
| `wechat.pay.merchant-private-key` | 商户 RSA 私钥（PKCS#8，PEM 或 Base64 DER；仅环境变量注入，禁止入仓） |
| `wechat.pay.platform-serial-no` | 平台公钥/证书序列号（兼容证书序列号与 `PUB_KEY_ID_*` 公钥 ID） |
| `wechat.pay.platform-public-key` | 平台 RSA 公钥（X.509，PEM 或 Base64 DER） |
| `wechat.pay.api-v3-key` | 32 字节 `APIv3Key` |
| `wechat.pay.notify-url` / `wechat.pay.refund-notify-url` | 支付/退款回调地址 |

协议实现要点（与 `docs/02-ARCHITECTURE.md §9` 一致）：
1. **请求签名**：签名串 = `METHOD\nURL_PATH_AND_QUERY\ntimestamp\nnonce_str\nbody\n`（`body` 与 HTTP 实际发送字节完全一致；GET 为空串），商户私钥 `SHA256withRSA` 后 Base64，头格式 `Authorization: WECHATPAY2-SHA256-RSA2048 mchid="...",nonce_str="...",signature="...",timestamp="...",serial_no="..."`。
2. **应答/回调验签**：头 `Wechatpay-Timestamp`（防重放 `|now - ts| <= 300s`）、`Wechatpay-Nonce`、`Wechatpay-Signature`、`Wechatpay-Serial`；验签串 = `timestamp\nnonce\nbody\n`；平台公钥 `SHA256withRSA` 验签并核对 `Wechatpay-Serial` 与配置一致（兼容平台证书序列号与 `PUB_KEY_ID_*` 公钥 ID）。验签失败/过期 → `422 PAY_422_002`（回调应答 HTTP 400 `FAIL`）。
3. **AES-256-GCM 解密**：`APIv3Key` 必须为 32 字节；`nonce` 取 12 字节 ASCII 原文（**禁止 Base64 解码**）；`associated_data` 作为 AAD（支付回调 `"transaction"`、退款回调 `"refund"`、`/v3/certificates` 为空串）；`AES/GCM/NoPadding` + `GCMParameterSpec(128, iv)`。
4. **覆盖端点**：`POST /v3/pay/transactions/jsapi`、`POST /v3/pay/transactions/app`、`GET /v3/pay/transactions/out-trade-no/{out_trade_no}?mchid=...`、`POST /v3/pay/transactions/out-trade-no/{out_trade_no}/close`、`POST /v3/refund/domestic/refunds`、`GET /v3/refund/domestic/refunds/{out_refund_no}`、`GET /v3/certificates`（`WechatPayV3Gateway.downloadCertificates()` 解密返回平台证书列表，空 AAD 场景由协议测试覆盖）。
5. 金额单位：微信请求/回调金额为**分**（整数），服务端以 `BigDecimal.multiply(100).longValueExact()` 换算并严格比对；非精确整分 → `422 PAY_422_001`。

### 1.3 支付宝 App（`AlipayAppGateway`，RSA2 自实现）
配置前缀 `alipay.*`：`alipay.app-id`、`alipay.gateway-url`（默认官方沙箱 `https://openapi-sandbox.dl.alipaydev.com/gateway.do`，正式环境切换 `https://openapi.alipay.com/gateway.do`）、`alipay.notify-url`、`alipay.merchant-private-key`、`alipay.alipay-public-key`。
- 加签：`SHA256withRSA`（RSA2）；待签串 = 参数剔除 `sign`、`sign_type` 及空值后按 key ASCII 升序 `k=v` 以 `&` 连接。
- 回调验签：剔除 `sign`、`sign_type` 后同规则拼串，用支付宝公钥验证 `sign`；失败 → `422 PAY_422_002`。
- 回调金额：`total_amount`（元）与 `biz_payment_record.amount` 精确相等（`BigDecimal.compareTo == 0`），差 1 分 → `409 PAY_409_003`。
- `createPay` 生成 `alipay.trade.app.pay` 的 `orderStr`（放入 `payParams.orderStr`）；`queryOrder/closeOrder/refund/queryRefund` 分别调用 `alipay.trade.query`、`alipay.trade.close`、`alipay.trade.refund`、`alipay.trade.fastpay.refund.query`。

### 1.4 `MockPayGateway`（仅 dev/test）
- `createPay` 返回 `prepay_id = "mock_prepay_" + outTradeNo`；`queryOrder` 默认 `NOTPAY`；`refund` 返回 `PROCESSING`；`closeOrder` 无操作；`queryRefund` 返回 `PROCESSING`。不发起任何网络请求。

## 2. 状态机（全部条件 UPDATE 并校验 `affected == 1`，除幂等分支外）

### 2.1 `biz_payment_record.status`
| 当前 | 动作 | 目标 | 条件与副作用 |
|---|---|---|---|
| — | 发起线上支付/提交对公回单 | `PAYING` | 插入支付单，`amount = order.totalAmount`（后端取值，绝不信任前端金额）；线上 `idempotent_key = pay:{orderNo}:{channel}:{attemptNo}`，对公 `pay:{orderNo}:OFFLINE_TRANSFER:1` |
| `PAYING` | 网关下单成功 | `PAYING` | CAS 写入 `prepay_id`（不改变状态） |
| `PAYING` | 网关下单失败/验签失败 | `FAILED` | CAS `WHERE id=? AND status='PAYING'` |
| `PAYING` | 支付回调/主动查单确认 SUCCESS | `SUCCESS` | CAS 写 `transaction_id`、`notify_time`；同事务调用 `OrderPaymentFacade.markPaid`（`biz_type=ORDER`）或 `CreditRepaymentSpi`（`biz_type=CREDIT_REPAY`） |
| `PAYING` | 主动查单返回 CLOSED | `CLOSED` | CAS 写 `close_time` |
| `PAYING`（对公） | 财务 approve | `SUCCESS` | 同事务 `offline_verify_status: WAIT_VERIFY → VERIFIED`，写 `verify_by/verify_time/verify_remark`，调用 `OrderPaymentFacade.markOfflineVerified` |
| `PAYING`（对公） | 财务 reject | `FAILED` | 同事务 `offline_verify_status: WAIT_VERIFY → REJECTED`，写驳回原因，调用 `OrderPaymentFacade.markOfflineRejected`（订单回 `offline_verify_status=REJECTED`，允许重新提交回单或改用线上支付） |
| `FAILED`（对公 REJECTED） | 门店重新提交回单 | `PAYING` | CAS `WHERE offline_verify_status='REJECTED' AND status='FAILED'` 重置为 `WAIT_VERIFY`，覆盖回单字段并清空审核信息；调用 `OrderPaymentFacade.markOfflineVerifying` |
| `SUCCESS` | 退款单 `SUCCESS` 完结 | `SUCCESS` / `REFUNDED` | `refunded_amount = refunded_amount + 本次退款`（CAS：`status IN ('SUCCESS','REFUNDED') AND refunded_amount + 本次 <= amount`，否则 `409 PAY_409_004`）；累计达到实付金额置 `REFUNDED`，未达全额保持 `SUCCESS`。仅当订单处于 `REFUNDING`（整单原路退款）才调用 `OrderPaymentFacade.markRefundCompleted` 置订单 `REFUNDED`；部分退款/迟到支付自动退款仅回写支付单（订单保持原状态） |

> 对公 `offline_verify_status`：`NOT_REQUIRED`（线上）→ `WAIT_VERIFY` → `VERIFIED` / `REJECTED`；`REJECTED` 可重新提交回 `WAIT_VERIFY`。已 `VERIFIED` 后再次 reject 或对 `REJECTED` 再次 approve → `409 PAY_409_005`；重复 approve（已 `VERIFIED`/`SUCCESS`）幂等返回当前记录。

### 2.2 `biz_refund_record.status`
| 当前 | 动作 | 目标 | 条件与副作用 |
|---|---|---|---|
| — | `OrderRefundTriggerSpi` / `RefundService.createRefundAndTrigger` | `PENDING` | 事务内锁定原支付单行（`SELECT ... FOR UPDATE`），累计 `SUM(PENDING+PROCESSING+SUCCESS) + 本次 <= 原支付单实付金额`，超额 `409 PAY_409_004`；`idempotent_key`（自助秒退为 `order:instant-refund:{orderId}`）或 `out_refund_no` 已存在则幂等返回既有记录，不重复插单 |
| `PENDING` | 事务外调用渠道退款返回 `PROCESSING` | `PROCESSING` | CAS `WHERE id=? AND status IN ('PENDING','PROCESSING')`，写 `third_refund_id/out_refund_no` |
| `PENDING`/`PROCESSING` | 退款返回/回调/查单 `SUCCESS` | `SUCCESS` | CAS 写 `third_refund_id/success_time`；同事务累计更新支付单 `refunded_amount`（超退 `409 PAY_409_004`）并调用 `OrderPaymentFacade.markRefundCompleted(orderId, refundAmount)` |
| `PENDING`/`PROCESSING` | 渠道返回/回调 `CLOSED`/`ABNORMAL` | `FAILED` | CAS 写 `error_msg` |
| `PENDING`/`PROCESSING` | 网关调用异常（网络/5xx 等） | 保持原状态 | 记录 `error_msg`（脱敏截断）、`retry_count + 1`、`last_retry_time`，待补偿服务以相同 `out_refund_no` 重试，**绝不换号重退** |

## 3. 门店端接口（`/api/v1/store/payments/**`，鉴权 `@RequireStoreMember`）

### 3.1 `POST /api/v1/store/payments` — 发起线上支付
- 请求体：`{ "orderId": 123, "channel": "WECHAT_JSAPI", "openid": "可选的微信用户 openid（JSAPI 模拟占位可用 o_sim_openid）" }`
- 校验：当前门店上下文 `currentStoreId` 必须等于订单 `storeId`，否则 `403 ORDER_403_001`（防 IDOR）；`channel ∈ WECHAT_JSAPI | WECHAT_APP | ALIPAY_APP`（`OFFLINE_TRANSFER` 走 3.2，`CREDIT` 及其他 → `422 PAY_422_001`）；订单须为 `settlement_type=CASH` 且 `status=WAIT_PAY`（否则 `409 PAY_409_001`）；订单 `offline_verify_status=WAIT_VERIFY`（对公回单待财务核销）期间禁止发起线上支付 → `409 PAY_409_001`（防止双渠道重复付款；财务驳回 `REJECTED` 后允许改用线上支付）。同订单存在其他渠道 `PAYING` 支付单时同样 `409 PAY_409_001`。
- **金额只能来自后端**：`amount = OrderPaymentFacade.getOrderForPayment(orderId).totalAmount`（请求体不接收任何金额字段）；订单不存在 `404 ORDER_404_001`。
- 事务边界与并发：短事务 1 先 `SELECT ... FROM biz_order WHERE id=? FOR UPDATE` 锁订单行，以锁定后的最新快照校验归属/状态/待核销，并在**同一订单全局仅允许一条 `PAYING` 支付单**（线上各渠道与对公回单共用该约束）的前提下落/复用 `biz_payment_record(PAYING)`（同渠道复用同一 `out_trade_no`，其他渠道存在 `PAYING` → `409 PAY_409_001`）→ 事务外调用网关 `createPay` → 短事务 2 CAS 写 `prepay_id`（`WHERE status='PAYING' AND (prepay_id IS NULL OR prepay_id = ?)`；CAS 未命中时不置 `FAILED`：若支付单已非 `PAYING` 或已有不同 `prepay_id` 返回 `409 PAY_409_001`，不得把失效 prepay 返回客户端）；仅当网关下单失败且 `prepay_id IS NULL` 时由 `casPayFailed` 置 `FAILED`（已回写 `prepay_id` 的支付单保持 `PAYING`）。
- 响应 `data`：`PaymentCreateVo { paymentId, paymentNo, orderId, orderNo, channel, amount, status, prepayId, payParams }`
  - JSAPI `payParams`：`appId, timeStamp, nonceStr, package, signType=RSA, paySign`（商户私钥 RSA 对 `appId\ntimeStamp\nnonceStr\npackage\n` 签名）；
  - App `payParams`：`appid, partnerid, prepayid, package="Sign=WXPay", noncestr, timestamp, sign`；
  - 支付宝 `payParams`：`orderStr`（已签名的 `alipay.trade.app.pay` 参数串），`prepayId=null`。
- 错误码：`ORDER_403_001`、`ORDER_404_001`、`PAY_409_001`、`PAY_422_001`、`PAY_422_002`（渠道验签失败）、`SYS_500_002`（渠道调用失败）。

### 3.2 `POST /api/v1/store/payments/offline-transfer` — 提交对公转账回单
- 请求体：`{ "orderId": 123, "receiptUrls": ["oss/payment/receipt-1.jpg"], "payerAccountName": "杭州某某商贸有限公司", "payerAccountNo": "6222020202021234", "paidOfflineTime": "2026-12-30 10:00:00", "bankRemark": "流水尾号 8899" }`
  - `receiptUrls` 至少 1 条（`@NotEmpty`，最多 9 条，每条 ≤255）；`paidOfflineTime` 必填；`payerAccountNo` 入库前经脱敏（`6222********1234`，只存 `payer_account_no_mask`）。
- 校验（先在事务内 `SELECT ... FROM biz_order WHERE id=? FOR UPDATE` 锁订单行，与线上发起/回调/取消串行化）：订单归属当前门店（否则 `403 ORDER_403_001`）；订单须 `settlement_type=CASH`、`pay_channel=OFFLINE_TRANSFER`（否则 `422 PAY_422_001`）、`status=WAIT_PAY`（否则 `409 PAY_409_001`）；若订单存在其他渠道 `PAYING` 线上支付单则 `409 PAY_409_001`（防双渠道重复付款）。`WAIT_VERIFY` 待核销期间：超时关单跳过、门店主动取消返回 `409 ORDER_409_001`、禁止发起线上支付（`409 PAY_409_001`），避免凭证核销死锁与双渠道重复付款。
- 处理（单事务，纯 DB；并发重复提交由唯一幂等键兜底并映射为 `409 PAY_409_005`）：首次提交插入 `biz_payment_record(channel=OFFLINE_TRANSFER, status=PAYING, offline_verify_status=WAIT_VERIFY, idempotent_key=pay:{orderNo}:OFFLINE_TRANSFER:1)`；若既有记录为 `REJECTED/FAILED` 则 CAS 重提为 `WAIT_VERIFY/PAYING` 并覆盖回单字段；若既有记录 `WAIT_VERIFY` → `409 PAY_409_005`（待核销，勿重复提交）；`VERIFIED/SUCCESS` → `409 PAY_409_005`；随后调用 `OrderPaymentFacade.markOfflineVerifying(orderId)`（订单 `offline_verify_status=WAIT_VERIFY`，超时关单跳过，不误关）。
- 响应 `data`：`PaymentRecordVo`（见 §5）。
- 错误码：`ORDER_403_001`、`ORDER_404_001`、`PAY_409_001`、`PAY_409_005`、`PAY_422_001`、`COMMON_400_001`。

## 4. 回调接口（`/api/v1/payments/notify/**`，免登录、不走 `ApiResult` 包装；已从 Sa-Token 登录拦截排除）

### 4.1 通用处理链路（三道资金防线）
`验签 → 解密 → 写 biz_notify_log（唯一幂等键）→ 金额按分精确校验 → CAS 更新 biz_payment_record / biz_refund_record → OrderPaymentFacade.markPaid / markRefundCompleted（或 CreditRepaymentSpi）`
1. **验签/防重放/解密**：按 §1.2/§1.3；失败 → 拒绝（微信 HTTP 400 `{"code":"FAIL","message":"PAY_422_002 ..."}`；支付宝纯文本 `failure`）。
2. **`biz_notify_log`**：`biz_type=PAYMENT`（退款回调 `REFUND`）、`biz_id=支付单/退款单ID`、`channel=支付渠道枚举名`、`idempotent_key`：
   - 支付回调：`pay:notify:{channel}:{transactionId}`（微信 `transaction_id` / 支付宝 `trade_no`）；
   - 退款回调：`pay:notify:{channel}:refund:{outRefundNo}`。
   - `content` 仅记录 `orderNo/outTradeNo/transactionId/金额/结果` 等脱敏摘要，**不存密钥、验证码、明文手机号**；`status` `PENDING/SUCCESS/FAILED`。
   - 已存在且 `SUCCESS` → 直接按成功幂等应答；`FAILED` 允许重试重置为 `PENDING`。
3. **金额防线**：微信 `amount.total`（分）与 `biz_payment_record.amount.multiply(100).longValueExact()` **精确相等**；退款回调 `amount.refund`（分）与 `biz_refund_record.refund_amount` 精确相等；支付宝 `total_amount` 与支付单金额精确相等。**差 1 分立即拒绝并抛 `409 PAY_409_003`**，不改变支付单/订单状态，`biz_notify_log` 记 `FAILED`。
4. **CAS 与幂等（Outbox 保证不丢退款）**：`UPDATE biz_payment_record SET status='SUCCESS', transaction_id=?, notify_time=? WHERE id=? AND status='PAYING'`；`affected==1` 后对 `biz_type=ORDER` 调用 `OrderPaymentFacade.lockOrderForPayment(orderId)` 锁订单行核对最新状态：
   - 订单仍 `WAIT_PAY` 且不存在其他 `SUCCESS/REFUNDED` 支付单 → 调用 `OrderPaymentFacade.markPaid(orderId, channel, amount, transactionId)`（同事务，DB-only）返回 `PROCESSED`；
   - 异常重复扣款（订单仍处于 `WAIT_PAY` 却已存在其他 `SUCCESS` 支付单，或订单已离开 `WAIT_PAY`：已 `CANCELLED` / 已由另一支付单成功支付 / 其他方式支付）→ 该笔为**不同 `payment_no`/`transaction_id` 的真实扣款，绝不抛异常回滚吞掉已扣款**：在同一本地事务内幂等落 `biz_refund_record(status='PENDING', idempotent_key='refund:late-pay:{paymentId}', out_refund_no='{paymentNo}:late')`（**按 `payment_id` 单独锁定并核验该支付单自身的累计退款上限**，绝不与该订单下其他支付单混淆）+ `WAIT_PAY 且已有其他成功支付单` 分支打印 `ERROR` 告警、其余先离开 `WAIT_PAY` 分支打印 `WARN` 告警（仅 paymentNo/orderStatus/outRefundNo，无敏感明文）+ 返回 `LATE_PAID`；事务提交后由外层事务外发送渠道退款，发送失败/进程崩溃均不丢单（PENDING 退款单已持久化，由补偿服务按同一 `out_refund_no` 重试/查单），渠道回调仍返回成功应答（微信 200 `SUCCESS` / 支付宝 `success`）；
   - `affected==0` 时重读：已 `SUCCESS`/`REFUNDED` 且 `transaction_id` 一致（不一致 `409 PAY_409_001`）按幂等成功**不再调用 markPaid**（若订单为 `CANCELLED`，或订单仍 `WAIT_PAY` 且已有其他成功支付单，则幂等补建/复用 outbox 退款单并返回 `LATE_PAID` 重触发退款；已 `REFUNDED` 的重复回调不重复退款）。同一回调重复投递时因 `biz_notify_log` 已 `SUCCESS` 直接幂等返回成功；已持久化的 outbox `PENDING` 退款单由 `compensateStaleRefunds` 以同一 `out_refund_no` 查单/重试完结，绝不换号双退。5 线程并发重复投递同一回调全部返回成功，但 `markPaid` 仅生效 1 次。
5. **业务路由（`biz_type`）**：`ORDER` → 按 §4.1.4 锁定订单行后路由：订单 `WAIT_PAY` 且无其他成功支付单才调用 `OrderPaymentFacade.markPaid`；订单已离开 `WAIT_PAY`（含另一支付单已成功/已取消）或订单仍 `WAIT_PAY` 但已有其他成功支付单（异常重复扣款）时，本笔 `casPaid` 置 `SUCCESS` + 同事务落 PENDING 自动退款单并自动原路退回（不让客户双扣，不影响首笔已付订单；异常分支 `ERROR` 告警，回调仍成功应答）。`CREDIT_REPAY` → `CreditRepaymentSpi`（`common.spi`，Sprint 2 `credit` 实现）；**无实现时 fail-closed 抛 `COMMON_400_003` 并回滚**。退款成功且订单处于 `REFUNDING` 时调用 `OrderPaymentFacade.markRefundCompleted(orderId, refundAmount)`。CAS 落败且支付单已 `SUCCESS` 时须核对 `transaction_id` 一致才按幂等成功返回，不一致拒绝。
6. 事务边界：网关/验签/解密均在事务外；仅数据库状态流转在事务内。

### 4.2 `POST /api/v1/payments/notify/wechat` — 微信支付结果通知
- 请求头：`Wechatpay-Timestamp`、`Wechatpay-Nonce`、`Wechatpay-Signature`、`Wechatpay-Serial`；请求体为微信通知原始 JSON（`resource.ciphertext` 以 `APIv3Key` AES-256-GCM 加密，`associated_data="transaction"`，`nonce` 12 字节 ASCII 原文）。
- 解密后资源字段：`{ mchid, appid, out_trade_no, transaction_id, trade_state, amount: { total, payer_total, currency } }`，校验 `mchid` 与配置一致、`trade_state=SUCCESS`。
- 应答：成功 HTTP 200 `{"code":"SUCCESS","message":"成功"}`；失败 HTTP 400/500 `{"code":"FAIL","message":"..."}`（验签/解密/参数 → 400，金额不一致 `PAY_409_003` → 400，状态/内部异常 → 500）。

### 4.3 `POST /api/v1/payments/notify/wechat/refund` — 微信退款结果通知
- 同上验签与头；`associated_data="refund"`；解密字段 `{ mchid, out_trade_no, transaction_id, out_refund_no, refund_id, refund_status, success_time, amount: { total, refund } }`；`refund_status` ∈ `SUCCESS/CLOSED/ABNORMAL`。
- `SUCCESS`：CAS 退款单 `→ SUCCESS`、累计更新支付单 `refunded_amount`、调用 `markRefundCompleted`；`CLOSED/ABNORMAL`：退款单 `→ FAILED`。
- 应答同 4.2。

### 4.4 `POST /api/v1/payments/notify/alipay` — 支付宝异步通知
- `Content-Type: application/x-www-form-urlencoded` 表单参数：`app_id, out_trade_no, trade_no, trade_status, total_amount, sign_type=RSA2, sign, ...`；RSA2 验签（§1.3），校验 `app_id` 与配置一致、`trade_status ∈ TRADE_SUCCESS | TRADE_FINISHED`、`total_amount` 精确等于支付单金额。
- 应答：成功 HTTP 200 纯文本 `success`；验签/金额/处理失败 HTTP 200 纯文本 `failure`。

## 5. 后台财务接口（`/api/v1/admin/payments/**`）

鉴权：`@SaCheckRole(value = {"SUPER_ADMIN","FINANCE"}, mode = SaMode.OR)`；其他角色（`ADMIN`/`WAREHOUSE`/`STORE_OWNER` 等）→ `403 AUTH_403_001`。操作人取 `StpUtil.getLoginIdAsLong()`。

### 5.0 `GET /api/v1/admin/payments/offline` — 对公转账回单分页列表（只读）

- 角色：`SUPER_ADMIN` / `FINANCE`（其他角色 403 `AUTH_403_001`；未登录 401 `AUTH_401_001`）。
- 查询参数（均可选）：`offlineVerifyStatus`（`OfflineVerifyStatus`，**缺省 `WAIT_VERIFY` 待核销**；非法值 400 `COMMON_400_001`）、`orderNo`（模糊匹配）、`payNo`（模糊匹配 `payment_no`）、`page`（默认 1 且 ≥1）、`size`（默认 20 且 1~100）。
- 仅返回 `channel=OFFLINE_TRANSFER` 的支付单，按 `id DESC` 排序；响应 `PageResultVo<PaymentRecordVo>`：`{ records, total, page, size }`，每条含 `id, paymentNo, orderId, orderNo, storeId, channel, bizType, amount, status, offlineVerifyStatus, receiptUrls, payerAccountName, payerAccountNoMask, paidOfflineTime, bankRemark, verifyBy, verifyTime, verifyRemark, createTime` 等（`receiptUrls` 为回单对象 key/URL 数组，业务图片需经 `GET /api/v1/admin/files/preview?key=` 安全预览）。
- 严格只读，不修改任何支付/订单状态。

### 5.1 `POST /api/v1/admin/payments/{id}/offline-approve`
- 请求体：`{ "remark": "已核对银行入账" }`（`remark` 可选 ≤255，写入 `verify_remark`）。
- 仅 `channel=OFFLINE_TRANSFER`（否则 `422 PAY_422_001`）；不存在 `404 PAY_404_001`。
- 已 `VERIFIED`/`SUCCESS` → **幂等返回当前记录**（不重复更新 `verify_time`、不重复调用订单回写；即使订单已进入 `PICKING`/`SHIPPED` 也返回 200 当前记录）；`REJECTED/FAILED` → `409 PAY_409_005`；`WAIT_VERIFY/PAYING` → CAS 置 `VERIFIED/SUCCESS` + `verify_by/verify_time/verify_remark`，同事务 `OrderPaymentFacade.markOfflineVerified(orderId, operatorId)`（订单 `PAID_WAIT_PICK`、`offline_verify_status=VERIFIED`、写 `pay_time/paid_amount`、更新 `last_order_at`）。
- 响应 `data`：`PaymentRecordVo`。

### 5.2 `POST /api/v1/admin/payments/{id}/offline-reject`
- 请求体：`{ "remark": "回单金额与订单不符" }`（`remark` **必填**，空白 → `400 COMMON_400_001`，≤255）。
- 仅 `WAIT_VERIFY/PAYING`（否则 `VERIFIED`→`409 PAY_409_005`；`REJECTED/FAILED`→`409 PAY_409_005`）；CAS 置 `REJECTED/FAILED` + `verify_by/verify_time/verify_remark`，同事务 `OrderPaymentFacade.markOfflineRejected(orderId)`（订单 `offline_verify_status=REJECTED`，恢复可超时关单/可重提回单/可改用线上支付）。
- 响应 `data`：`PaymentRecordVo`。

### 5.3 `PaymentRecordVo`
`{ id, paymentNo, orderId, orderNo, storeId, channel, bizType, amount, status, transactionId, outTradeNo, prepayId, offlineVerifyStatus, receiptUrls, payerAccountName, payerAccountNoMask, paidOfflineTime, bankRemark, verifyBy, verifyTime, verifyRemark, notifyTime, closeTime, refundedAmount, createTime, updateTime }`

## 6. 内部服务（供 `OrderRefundTriggerSpi`、Sprint 2 与定时任务调用，不暴露 HTTP）

### 6.1 `OrderRefundTriggerSpi` 实现（`RefundTriggerSpiImpl`）
- `triggerRefund(OrderRefundRequest request)`：
  - 自助秒退（旧 6 参 `OrderRefundRequest`）：`idempotentKey = order:instant-refund:{orderId}`，`outRefundNo = request.refundBizNo()`（`orderNo:cancel`），`bizType=ORDER_CANCEL`，`refundType=ORIGINAL`；按 `orderId + request.payChannel` 查询全部 `SUCCESS/REFUNDED` 支付单：仅一笔直接绑定其 `paymentId`；多笔时严禁 `LIMIT 1` 盲选，按订单快照主渠道 + 实付金额匹配唯一主成功单，仍不唯一则 `ERROR` 告警并拒绝（待人工处理）。
  - 售后退货/破损理赔（`OrderRefundRequest` 扩展字段 `paymentId/returnId/bizType/idempotentKey`）：`paymentId` 必填（`order` 先经 `OrderRefundTriggerSpi.resolvePaidPaymentId(orderId, payChannel)` 显式解析），`idempotentKey = refund:{returnId}:ORIGINAL`，`outRefundNo = returnNo + ":R"`，`bizType = RETURN_GOODS/DAMAGE_REFUND`，落 `biz_refund_record.return_id` 与对应 `biz_type`，精确部分退款金额 `ActualRefund`（与订单 `refunded_amount` 预占上限一致）。
- 订单取消（主动取消/秒退）事务提交后经 `common.spi.OrderPaymentCancellationHook`（payment 实现）对订单下仍 `PAYING` 的线上支付单尽力调用渠道 `closeOrder`（不在此处改本地状态：渠道关单后由补偿查单置 `CLOSED`；关单前已扣款的迟到回调走 `LATE_PAID` 自动原路退款）。
- 退款完结回写：`OrderPaymentFacade.markRefundCompleted` 仅在订单状态为 `REFUNDING` 且 `biz_refund_record.return_id IS NULL`（整单自助秒退）时调用；售后退货/破损理赔退款（`return_id != null`）绝不回写订单为 `REFUNDED`，改为在同事务内调用 `common.spi.ReturnRefundCompletedHook.onReturnRefundCompleted(ReturnRefundCompletedEvent)` 由 `order` 完成退货单 `COMPLETED`；渠道同步返回 `SUCCESS` 的部分退款仅更新退款单与支付单 `refunded_amount`，不回写非 `REFUNDING` 订单。
- 事务 1 落/复用 `biz_refund_record(PENDING)` → **事务外**调用 `PayGateway.refund` → 事务 2 更新 `PROCESSING/SUCCESS/FAILED`。
- 独立通用入口 `RefundService.createRefundAndTrigger(RefundCreateCommand)`：
  `RefundCreateCommand(paymentId, orderId, payChannel, idempotentKey, outRefundNo, amount, bizType, refundType, reason, returnId)`（`returnId` 可选：非空表示售后退货/破损退款，落 `biz_refund_record.return_id` 且退款成功触发 `ReturnRefundCompletedHook`）；`paymentId` **必填**，`RefundTxService.prepareRefund` 以 `SELECT ... FOR UPDATE` 锁定该指定支付单，严格校验 `payment.order_id == orderId`、线上渠道一致、支付单状态 `SUCCESS/REFUNDED` 且非 `OFFLINE_TRANSFER` 后，再按该 `payment_id` 核验累计可退 `refunded_amount + amount <= amount`（`409 PAY_409_004`）；不再按订单盲选支付单。

### 6.2 `PaymentCompensationService`
- `int compensatePendingPayments(LocalDateTime now)`：扫描 `status='PAYING' AND update_time <= now - 3min` 的支付单，事务外调用 `queryOrder(outTradeNo)`：
  - `SUCCESS` → 走与回调相同的幂等入账路径（`biz_notify_log` 幂等键 `pay:notify:{channel}:{transactionId}`）：订单仍 `WAIT_PAY` 时进入 `PAID_WAIT_PICK`；订单已 `CANCELLED`/已由其他方式支付时触发迟到支付自动原路退款（`refund:late-pay:{paymentId}`）；
  - `CLOSED` → CAS 置支付单 `CLOSED`（写 `close_time`）；
  - `NOTPAY/PROCESSING` 或查单异常 → 保持 `PAYING` 待下次重试。
- `int compensateLatePaidPaymentsWithoutRefund()`（兜底扫描）：扫描 `biz_type IN ('ORDER','CREDIT_REPAY')`、`status='SUCCESS'`、线上渠道（`WECHAT_JSAPI/WECHAT_APP/ALIPAY_APP`）、**不存在任何有效退款** `biz_refund_record(status IN ('PENDING','PROCESSING','SUCCESS'))`（仅 `FAILED` 的历史尝试不再屏蔽扫描，由 `RefundService.triggerLatePaymentRefund` 受控重试），且满足任一异常：
  - (a) `ORDER` 关联订单 `CANCELLED`（`EXISTS biz_order.status='CANCELLED'`）；
  - (b) `ORDER` 同订单存在另一笔更早的**有效成功**支付单（`EXISTS biz_payment_record p2 WHERE p2.order_id = p.order_id AND p2.id < p.id AND p2.biz_type = 'ORDER' AND p2.status = 'SUCCESS'`，且 `p2` 不存在 `refund_type='ORIGINAL' AND status='SUCCESS' AND refund_amount >= p2.amount` 的原路全额退款；**已 `REFUNDED` 的 P1 绝不能作为把 P2 也退掉的理由**）；**但订单处于 `REFUNDING + cancel_type='SELF_INSTANT_REFUND'` 多支付单歧义态时不在 SQL 内自动退还**；
  - (c) `ORDER` 订单处于 `REFUNDING` **且仅限整单取消秒退类型 `cancel_type = 'SELF_INSTANT_REFUND'`**（严禁误退 Sprint 2 部分退货 `AFTER_SALE_REFUND`）、订单 `update_time < NOW() - 2 分钟`（2 分钟缓冲，避免与正常同步 `createRefundAndTrigger` 竞态）、且该订单下 `SUCCESS/REFUNDED` 支付单恰好 1 笔；若该支付单已存在 `FAILED` 的 `order:instant-refund:{orderId}` 退款，同样由查单后受控重试路径接管，新尝试沿用 `refund:late-pay:{paymentId}:{seq}` / `{paymentNo}:late:{seq}`（`seq = 现有退款记录数 + 1`，保留旧 FAILED 行审计）；
  - (d) `CREDIT_REPAY` 同还款单存在另一笔更早的**有效成功**支付单（同上 `p2.status='SUCCESS'` 且无原路全额成功退款、且 `p2` 无迟到/重复自动退款记录），且当前支付单 `p` 不是还款单实际核销绑定的主支付（`NOT EXISTS biz_credit_repayment cr WHERE cr.id = p.order_id AND cr.payment_id = p.id`）。
  - (e) 当前支付单 `p` 自身已存在 `FAILED` 的迟到/重复扣款自动退款记录（`refund:late-pay:%`）——覆盖“较早生成的迟到单 P1（id 小）首次自动退款 FAILED”方向，供受控重试与超限告警（`CREDIT_REPAY` 实际核销主支付除外）；
  - 判定“更早有效支付单 p2”时，除 `p2.status = 'SUCCESS'` 且无 `ORIGINAL + SUCCESS + refund_amount >= p2.amount` 原路全额退款外，还必须排除 `p2` 自身已存在任意状态迟到/重复扣款自动退款（`idempotent_key LIKE 'refund:late-pay:%'` 或 `return_id IS NULL AND biz_type IN ('ORDER_CANCEL','CREDIT_REPAY')`）——避免迟到单 P1 的自动退款处于 `PENDING/PROCESSING/FAILED` 时把真正入账的主支付 P2 误判为重复单再次退款。
  - 过滤条件全部下推 SQL 并单批 `LIMIT 200`；无记录时幂等补建 PENDING 自动退款单（`refund:late-pay:{paymentId}`，按 `payment_id` 核验上限）并推进渠道退款发送；已存在 `FAILED` 尝试时复用 `RefundService.triggerLatePaymentRefund`：先 `queryRefund` 旧 `out_refund_no`，渠道 `SUCCESS` 收敛旧单、`PROCESSING` 标记处理中；确认未成功（`NOT_FOUND/CLOSED/ABNORMAL`）且 `retry_count < 5` 时派生新尝试 `out_refund_no={paymentNo}:late:{seq}`、`idempotent_key=refund:late-pay:{paymentId}:{seq}`（`seq` 从 2 起，旧 `FAILED` 行保留审计）；`retry_count >= 5` 停止自动重试并打印 `ERROR ALERT late payment auto refund exhausted ... reason=LATE_REFUND_MAX_AUTO_RETRY`（`casFailed` 将 `last_retry_time` 置空后，首次扫描即告警；同一 FAILED 尝试按 `last_retry_time` 6 小时冷却去重，避免每次调度重复刷告警）；渠道查单异常降级 debug 不消耗重试预算；重复执行幂等不双退。
  - 只读歧义告警：对 `REFUNDING + cancel_type='SELF_INSTANT_REFUND'` 且存在 `>= 2` 笔 `SUCCESS/REFUNDED`（`biz_type=ORDER`）支付单、其中任一支付单缺少足额成功退款的极端异常单，打印 `ERROR` 结构化告警（`ALERT ambiguous refunding order ... orderId/successPaymentCount/reason`，不含敏感明文，扫描 `LIMIT 200`）提示人工介入，**不盲退、不新增 OrderStatus 枚举**。
- 调度入口：`job.scheduler.PlatformMaintenanceScheduler` 通过 `payment.facade.PaymentCompensationFacade` 定时调用 `compensateStalePayments`（每 2 分钟）/ `compensateStaleRefunds`（每 2 分钟）/ `compensateLatePaidPaymentsWithoutRefund`（每 5 分钟），任务入口 MySQL `GET_LOCK('job:<name>', 0)` 多实例互斥并在 `finally` 释放。
- `int compensateStaleRefunds(LocalDateTime now)`：扫描 `status IN ('PENDING','PROCESSING') AND update_time <= now - 3min` 的退款单（含提交后崩溃未发出的 `PENDING`）：
  - 先 `queryRefund(outRefundNo)`：`SUCCESS` → 幂等完结（累计退款 + `markRefundCompleted`）；`PROCESSING` → 更新为 `PROCESSING`；`CLOSED/ABNORMAL` → `FAILED`；`NOT_FOUND` → 以**相同 `out_refund_no`** 重试 `refund`；
  - 网关异常 → `retry_count + 1`、`last_retry_time=now`、保持原状态，**同一退款单绝不换号重退**。

> 说明：渠道退款结果/查单为 `CLOSED/ABNORMAL` 时 `biz_refund_record` 进入 `FAILED`。迟到/重复扣款自动退款可经 `RefundService.triggerLatePaymentRefund` 受控重试（先查单确认未成功再派生 `:late:{seq}` 新尝试，`retry_count >= 5` 停止并 ALERT）；售后退货退款先查单再按 `returnNo:R{attemptSeq}` 受控重试（见 `docs/api/return.md` §5）；`CLOSED` 为终态不自动重试。

### 6.3 幂等键汇总

| 场景 | 幂等键 |
|---|---|
| 发起支付 | `pay:{orderNo}:{channel}:{attemptNo}` |
| 赊销还款线上支付（Sprint 2 Task 2.1） | `pay:{repaymentNo}:{channel}:{attemptNo}`（`biz_type=CREDIT_REPAY`，`order_id=repaymentId`、`order_no=repaymentNo`） |
| 支付回调/补偿入账 | `pay:notify:{channel}:{transactionId}`（`biz_notify_log.idempotent_key`） |
| 退款回调入账 | `pay:notify:{channel}:refund:{outRefundNo}`（`biz_notify_log.idempotent_key`） |
| 迟到支付自动退款 | `refund:late-pay:{paymentId}`（`biz_refund_record.idempotent_key`；`out_refund_no = {paymentNo}:late`）；受控重试派生 `refund:late-pay:{paymentId}:{seq}`（`out_refund_no = {paymentNo}:late:{seq}`，`seq` 从 2 起） |
| 自助秒退退款单 | `order:instant-refund:{orderId}`（`biz_refund_record.idempotent_key`） |
| 通用退款单 | 调用方传入 `refund:{returnId}:{refundType}` 等确定性键；`out_refund_no` 唯一索引二次兜底 |

### 6.4 赊销还款支付接入（Sprint 2 Task 2.1）
- `payment.facade.CreditRepayPaymentFacade.createPayment(CreditRepayPaymentCommand(repaymentId, repaymentNo, storeId, amount, channel, openid))`：供 `credit` 模块发起 `biz_type=CREDIT_REPAY` 支付（金额/单号由 credit 从还款单后端读取）。短事务 `PaymentRecordTxService.prepareCreditRepayPayment` 落/复用 `PAYING` 支付单（同还款单存在其他渠道 `PAYING` → `409 PAY_409_001`）→ 事务外渠道 `createPay` → 短事务 CAS 回写 `prepay_id` / `markPayFailed`。
- `common.spi.CreditRepaymentNotify` 追加 `bizId`（=`biz_payment_record.order_id` 即 repaymentId）与 `storeId` 字段；`PaymentNotifyTxService.settlePaymentSuccess` 在 `casPaid` 成功且 `biz_type=CREDIT_REPAY` 时于同一事务内路由 `CreditRepaymentSpi.onRepaymentSuccess`（回调与 `PaymentCompensationService` 主动查单补偿共用），详见 `docs/api/credit.md` §3.1/§6。

## 7. 错误码（全部引用 `docs/03-ENUMS-AND-ERRORS.md` PAY 段，不新增错误码）

| 错误码 | 场景 |
|---|---|
| `PAY_404_001` | 支付单/退款单/原支付单不存在 |
| `PAY_409_001` | 支付单/退款单/订单状态不允许该操作 |
| `PAY_409_002` | 重复支付回调语义标识（幂等忽略）：同一支付单重复回调（同 `transaction_id`）→ 幂等返回成功不再重复入账；异常重复扣款（订单已离开 `WAIT_PAY`，或订单仍 `WAIT_PAY` 但已有其他 `SUCCESS` 支付单）→ 不再作为对外错误返回，改为本笔 `casPaid` 置 `SUCCESS` + 同事务 outbox `PENDING` 自动原路退款 + `ERROR` 告警，回调仍返回成功应答（微信 200 `SUCCESS` / 支付宝 `success`） |
| `PAY_409_003` | 回调/查单/退款金额与应付（实付）金额不一致（含差 1 分） |
| `PAY_409_004` | 累计退款超过原支付单实付金额 / 支付单可退余额不足 |
| `PAY_409_005` | 对公转账凭证已核销或已驳回（状态不允许）/ 待核销重复提交 |
| `PAY_422_001` | 渠道/参数不合法（含尝试使用 `CREDIT` 作为支付渠道） |
| `PAY_422_002` | 渠道签名或验签失败（含回调防重放超 300s、序列号不匹配、解密失败） |
| `COMMON_400_003` | `CreditRepaymentSpi` 未实现时 `biz_type=CREDIT_REPAY` 回调 fail-closed |
| `ORDER_403_001` | 门店归属校验失败（IDOR：门店 A 操作门店 B 的订单支付/回单） |
| `ORDER_404_001` | 下单关联订单不存在 |
| `ORDER_409_005` | `markPaid` 时订单应付金额与支付金额不一致 |
| `SYS_500_002` | 外部支付渠道调用失败 |
