# 生产部署、备份恢复、灰度试运行与回滚 Runbook

> 适用系统：饮料生产企业 B2B 整箱订货平台（Spring Boot 4.1.3 + Vue 3 `admin-web` + Uni-app `app-uniapp` 三端 + MySQL 8.4 + Redis 7 + Docker Compose 生产部署）
> 版本：V【1.0】｜生效日期：【YYYY-MM-DD】｜交付对象：甲方 IT / 运维 / 项目负责人
> 占位约定：所有域名、服务器 IP、邮箱、账号、密码、证书、商户号、Webhook 与路径均以【方括号】标注，严禁写入真实敏感信息；所有密钥仅通过环境变量或受控密钥文件注入，不得进入 Git 仓库、镜像层、日志或聊天记录。
> 事实说明：仓库已提供生产部署套件 `deploy/docker-compose.prod.yml`（MySQL/Redis 不发布宿主机端口，仅内部 bridge 网络）、`deploy/nginx/nginx.conf`（强制 HTTPS 443 + 80 ACME/301、限流、安全头、`client_max_body_size 15m`）、`deploy/.env.prod.example`（全占位模板）、`backend/Dockerfile` / `admin-web/Dockerfile`，以及 `deploy/scripts/backup-mysql.sh`、`restore-mysql.sh`、`rollback.sh`；`docker/docker-compose.yml` 仅用于本地开发/测试依赖。真实证书、密钥与 `deploy/.env.prod`、`deploy/certs/` 必须留在生产主机并受 `.gitignore` 隔离，严禁入库。

---

## 1. 上线前核对清单（Checklist）

### 1.1 域名、SSL、防火墙与主机基线

- [ ] 生产域名解析生效：【API 域名，如 https://api.【域名占位】】、【PC 后台域名，如 https://admin.【域名占位】】、【对象存储/文件域名（非公开访问）】；ICP 备案与域名主体与【公司全称】一致。
- [ ] SSL/TLS 证书：【证书颁发机构 / 证书路径 / 到期日占位】，TLS 1.2+，配置自动续期与到期前 30 天告警；HTTP 80 仅用于 ACME 校验与 301 跳转 HTTPS。
- [ ] **防火墙/云安全组仅放行 80/443**；**严禁对公网开放 3306（MySQL）、6379（Redis）、8080（后端直连）、9000（对象存储管理口）、/actuator 全量端点**。MySQL/Redis 不发布宿主机端口，仅置于 Docker 内部 bridge 网络可达；管理端口调试走堡垒机/SSH 隧道并审批留痕。
- [ ] Nginx 反代：`deploy/nginx/nginx.conf` 强制 443 HTTPS（TLS 1.2/1.3，HTTP 80 仅 ACME 校验与 301）；`/api/` → 后端 8080 并传递 `X-Forwarded-*`（后端 `server.forward-headers-strategy=framework`）；`client_max_body_size 15m`（大于后端 `max-request-size=12MB`）；`/api/v1/auth/` 限流 `5r/m`、`/api/v1/files/upload` 限流 `1r/s`；`/actuator/health` 仅内网/容器健康检查访问。
- [ ] 支付回调公网可达且为 HTTPS：`【微信支付结果通知 URL】`、`【微信退款结果通知 URL】`、`【支付宝异步通知 URL】`，已在对应商户平台配置并放通 Nginx 与防火墙；回调接口免 Sa-Token 登录但有签名/验签防重放。
- [ ] **时区与时间同步**：全部主机启用 NTP 同步至 `Asia/Shanghai`；JVM 设置 `-Duser.timezone=Asia/Shanghai`；MySQL 连接初始化 `SET time_zone = '+08:00'`（`application.yml` 已配置 `connection-init-sql`）；Docker 容器 `TZ=Asia/Shanghai`。逾期判定统一用数据库 `CURDATE()`，打卡水印统一用后端服务器时间，禁止依赖客户端时间。
- [ ] JDK 21 LTS 固定；Docker Compose 生产版固定镜像版本 tag（禁止 `:latest`）；日志轮转与磁盘告警（日志不输出手机号明文、密钥、支付回调密文原文）。

### 1.2 甲方外部平台与资质核对

| 平台 | 上线前必须确认项（全部占位） |
|---|---|
| 微信开放平台 / 企业微信 | 企业主体【公司全称】、UnionID 打通所需开放平台账号、移动应用 AppID【微信开放平台 AppID】、小程序 AppID【小程序 AppID】、`wechat.auth.enabled` 开关（未接入企业 AppID/Secret 时保持 `false` fail-closed）；App 与小程序同属一个开放平台账号 |
| 微信支付商户号 | 商户号【微信支付商户号】、App 与 JSAPI 支付权限已开通、APIv3 密钥（32 字节）、商户 API 证书与序列号、微信支付平台证书/公钥与序列号、三个回调 URL 已配置；生产不使用 WireMock 仿真与测试商户号 |
| 支付宝开放平台 | AppID【支付宝 AppID】、App 支付签约与 RSA2 公私钥、正式网关 `https://openapi.alipay.com/gateway.do`（**严禁沙箱网关**）、异步通知 URL；小程序端不提供支付宝支付 |
| Apple App Store（大陆区 B2B） | Bundle ID【iOS Bundle ID】、发布证书/描述文件、App Store Connect 隐私政策 URL【隐私政策 URL】、演示门店主账号与演示业务员账号、Export Compliance（`ITSAppUsesNonExemptEncryption = NO`，以最终包复核）、隐私营养标签与《审核备注说明》 |
| 五大 Android 市场（华为/小米/OPPO/vivo/应用宝） | 包名与签名 keystore 一致、应用备案与 privacy policy URL、权限用途声明（定位 `gcj02` 原生 GPS / 相机 / 相册）、账号注销入口可用、无商业地图 SDK 与广告统计 SDK、各市场资质要求（软著/ICP/食品经营相关材料按主体实际提供） |
| 微信小程序 | 服务类目与主体资质、`wx.getLocation` 接口权限申请及降级预案、《用户隐私保护指引》逐项勾选与实际采集一致、首启隐私弹窗同意前不初始化 SDK、账号注销入口 |
| 基础设施/合规 | 对象存储（非公开 bucket 与服务端密钥）、短信服务商【短信服务商与签名模板】、数据备份异地存储【异地备份位置】；《用户隐私政策》与《第三方 SDK 共享清单》发布、Gitleaks 全历史扫描通过、无真实密钥入库 |

### 1.3 数据与发布基线

- [ ] Flyway 迁移 `V1__init.sql` ~ `V12__s3_mobile_support.sql` 按序可应用，`spring.flyway.validate-on-migrate=true`，生产 `application-prod.yml` 开启 `spring.flyway.ignore-missing-migrations=true`（仅用于分支差异/回滚期间不因缺失历史迁移阻断启动审计）；**严禁修改已提交迁移文件，后续变更只能新增 `V13__xxx.sql`**。
- [ ] `sys_config` 9 项默认配置经甲方确认：`MAX_COMMISSION_LEVEL=2`、`auto_receive_days=15`、`customer_public_sea_days=90`、`repay_day_of_month=15`、`bill_cutoff_basis=SHIPPED_AT`、`commission_clawback_policy=PROPORTIONAL`、`credit_grace_days=3`、`visit_distance_threshold_m=500`、`assisted_order_lock_hours=24`；另有 `sfa_mp_location_mode=MANUAL_FALLBACK`。
- [ ] 已完成 §3.2 的**1 次真实备份恢复演练**并签字通过；§4 巡检查询已纳入监控；§5 灰度方案与 0.01 元真单验收项已确认。
- [ ] 生产 Super Admin 初始密码【超级管理员初始密码】由甲方第一时间修改并启用强密码；各角色账号按最小权限分配。

---

## 2. 生产首次部署与 `ProdPaymentConfigValidator` 启动强校验

### 2.1 首次部署顺序

1. 准备【生产部署目录】与环境变量文件（受 `.gitignore` 忽略、权限 `600`），注入数据库、Redis、对象存储、支付等全部密钥；**不要使用仓库 `.env.example` 中的本地占位口令**。
2. 启动 MySQL 8.4 与 Redis 7（生产编排须开启 MySQL binlog，用于 PITR；Redis 按容量设置 `maxmemory` 与淘汰策略，禁止与缓存之外的关键业务状态强耦合），等待 healthcheck 通过。
3. 以 `SPRING_PROFILES_ACTIVE=prod` 启动后端容器：`ProdPaymentConfigValidator`（`@Profile("prod")`, `InitializingBean`）在应用上下文初始化阶段执行强校验，**任一配置不合规直接抛 `IllegalStateException` 阻止启动**，报错仅含字段名与原因，不泄露密钥值。
4. 首次启动由 Flyway 自动建表与种子配置；检查 `flyway_schema_history` 全部成功、无 `validate` 失败。
5. `/actuator/health` 返回 `UP` 后部署 `admin-web` 静态资源并配置 Nginx；最后进行 §5 的 0.01 元真单验收。

**参考命令（占位）**：

```bash
# 仅示例；实际路径、编排文件名与镜像仓库以甲方生产环境为准
cd 【生产部署目录】
cp deploy/.env.prod.example deploy/.env.prod   # 填写全部占位值，证书放入 deploy/certs（或设置 TLS_CERTS_DIR）
docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env.prod up -d --build
docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env.prod ps
docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env.prod logs -f backend
curl -fsS https://【API 域名】/actuator/health
```

### 2.2 `ProdPaymentConfigValidator` 强校验参数清单（逐项核对）

| 环境变量 / 配置项 | 生产要求 | 常见失败原因 |
|---|---|---|
| `PAY_MOCK_ENABLED` → `pay.mock.enabled` | 必须为 `false`（`application.yml` 默认 `true`，**必须显式覆盖**） | prod 禁止 `MockPayGateway`，启动直接失败 |
| `WECHAT_PAY_MODE` → `wechat.pay.mode` | `REAL` | 仍为 `MOCK` |
| `WECHAT_PAY_BASE_URL` → `wechat.pay.base-url` | `https://api.mch.weixin.qq.com`（或该官方地址前缀） | 指向本地 WireMock `127.0.0.1:8089` 等非官方地址 |
| `WECHAT_PAY_NOTIFY_URL`、`WECHAT_PAY_REFUND_NOTIFY_URL` | 公网 `https://`，不得含 `localhost`、`127.*`、`10.*`、`192.168.*`、`169.254.*`、`172.16~31.*` | 使用内网/回环地址，微信回调无法可达 |
| `WECHAT_PAY_API_V3_KEY` → `wechat.pay.api-v3-key` | **恰好 32 字节**，且不得包含 `test` / `mock` / `placeholder` | 长度不足、含占位/测试特征 |
| `WECHAT_PAY_MCHID`、`WECHAT_PAY_APP_ID`、`WECHAT_PAY_APP_APP_ID` | 非空，且不得为测试占位 `1900000001`、`wx0000000000000001`、`wx0000000000000002` | 沿用 `.env.example` 仿真值；注意 `app-id` 为小程序 JSAPI、`app-app-id` 为 App |
| `WECHAT_PAY_MERCHANT_SERIAL_NO`、`WECHAT_PAY_PLATFORM_SERIAL_NO` | 非空，不得为 `TESTMCHSERIAL001`、`PUB_KEY_ID_TEST0001`，平台序列号不得含 `TEST` | 证书序列号填错或测试值未换 |
| `WECHAT_PAY_MERCHANT_PRIVATE_KEY`、`WECHAT_PAY_PLATFORM_PUBLIC_KEY` | 可解析的 PKCS#8 RSA 私钥（**完整 CRT 私钥**）与 X.509 RSA 公钥，**模长 ≥ 2048 位**；平台公钥不得等于商户私钥推导出的公钥 | 密钥格式错误（如 PKCS#1 未转 PKCS#8）、模长不足、**商户私钥与平台公钥误配** |
| `ALIPAY_GATEWAY_URL` → `alipay.gateway-url` | `https://` 且不得含 `sandbox` / `alipaydev` | 仍指向 `openapi-sandbox.dl.alipaydev.com` |
| `ALIPAY_APP_ID` → `alipay.app-id` | 非空且不得为测试占位 `2021000000000001` | 沙箱 AppID 未替换 |
| `ALIPAY_MERCHANT_PRIVATE_KEY`、`ALIPAY_PUBLIC_KEY` | 可解析 RSA 私钥与支付宝公钥，模长 ≥ 2048 位 | 商户私钥/支付宝公钥填反或格式错误 |
| `WECHAT_AUTH_ENABLED` → `wechat.auth.enabled` | 接入企业微信开放平台 AppID/Secret 后设 `true`；未接入保持 `false`（fail-closed） | 提前开启导致微信一键登录返回 `COMMON_400_003` |
| `APP_JOBS_ENABLED` → `app.jobs.enabled` | `true`（生产/ dev 默认开启；仅测试可设 `false`） | 多实例均开启时由 MySQL `GET_LOCK` 互斥，需确认 DB 连接正常 |
| `OPS_ALERT_WEBHOOK_URL` → `ops.alert.webhook-url` | 运维告警群机器人 Webhook（钉钉/企微 text 消息）；留空时巡检异常仅打印 `ERROR ALERT` 日志 | 告警内容不含密钥/手机号 |
| `JAVA_OPTS` | 默认 `-Xms1g -Xmx2g -Duser.timezone=Asia/Shanghai`；按宿主机内存与同机容器预算调整（建议不超过可用内存 60%） | 与后端导出并发信号量、Nginx 上传限制配套防 OOM |
| `TLS_CERTS_DIR` / `WEB_HTTP_PORT` / `WEB_HTTPS_PORT` | 默认 `./certs` / `80` / `443`；`deploy/certs/` 内需有 `fullchain.pem` 与 `privkey.pem`（只读挂载到容器） | 证书目录严禁提交仓库 |

> 安全红线：以上密钥一律由环境变量/受控密钥文件注入，日志与报错只出现字段名与原因；严禁在控制台 `echo $WECHAT_PAY_API_V3_KEY` 或把密钥写入工单、日志、备份脚本。

### 2.3 启动后冒烟与定时任务确认

1. `/actuator/health` = `UP`；`flyway_schema_history` 无失败记录。
2. 登录 `【PC 管理后台地址】`，逐角色核对菜单可见性（管理员/销售经理/仓库/财务）与门店列表、订单列表只读查询。
3. 确认 `PlatformMaintenanceScheduler` 关键任务按周期运行（每任务入口以 `GET_LOCK('job:<name>',0)` 互斥，多实例抢不到锁时日志 `scheduled job skipped, lock not acquired` 属正常）：
   - 每 2 分钟：支付单查单补偿、退款单补偿；每 5 分钟：迟到/异常支付漏建退款兜底扫描；
   - 每 1 分钟：订单超时关单；每 10 分钟：发货满 15 天自动收货；
   - 每日 00:05 赊销逾期扫描与锁单；08:10 催收提醒（T-3/T-0/逾期）；03:00 客户公海回收（90 天无复购）；00:15 佣金售后期满解锁；**04:00 资金/库存守恒只读巡检**（`GET_LOCK('job:reconcile',0)`，异常触发 Webhook/ERROR ALERT，不修改任何账本）。

---

## 3. 备份策略与恢复演练

### 3.1 `backup-mysql.sh` 定时任务配置

> 仓库已提供 `deploy/scripts/backup-mysql.sh`（`mysqldump --single-transaction --routines --triggers` + gzip + 默认 30 天保留 + 可选 OSS 上传钩子注释；通过 `deploy/.env.prod` 读取 `MYSQL_ROOT_PASSWORD`/`MYSQL_DATABASE`）、`deploy/scripts/restore-mysql.sh`（必须显式传入 `--confirm-restore <backup.sql.gz>` 防误覆盖）与 `deploy/scripts/rollback.sh`（按 Tag 回滚并轮询 `/actuator/health`，见 §6）；运维在【生产主机】复制/挂载 `deploy/` 目录并按需加入 crontab（例如 02:30 调用仓库脚本），附录 A 仅作为甲方定制化备份脚本的参考模板。

- **执行时间**：每日 **02:30**（避开 00:05 逾期扫描、00:15 佣金解锁与 03:00 公海回收窗口），金额/订单高峰后执行。
- **备份内容**：
  1. MySQL 8.4 全库逻辑备份：`mysqldump --single-transaction --routines --triggers --set-gtid-purged=OFF --default-character-set=utf8mb4`，gzip 压缩并记录 binlog 位点（支持按时间点恢复 PITR）；
  2. 对象存储业务文件（门头照、营业执照、拜访打卡原图与水印图、对公回单、退货/破损照片、电子发票 PDF）按周期同步至【异地备份存储占位】；
  3. 如启用 Redis 持久化，按同样策略备份其 RDB/AOF 文件。
- **保留与异地**：本地保留【30】天，异地副本保留【90】天；文件名含日期与校验值（SHA256），每日校验非零字节与可解压，失败立即告警到【运维告警邮箱 / 企业微信机器人 Webhook 占位】。
- **凭据**：数据库口令从权限 `600` 的受控文件读取，**禁止明文写入脚本、crontab 注释或 Git**。
- **crontab 示例（占位）**：

```cron
# 【生产主机】每日 02:30 执行，日志与失败告警由脚本内部处理
30 2 * * * cd 【生产部署目录】 && bash deploy/scripts/backup-mysql.sh >> /var/log/beverage-backup.log 2>&1
```

### 3.2 上线前必须执行的 1 次真实备份恢复演练

> 在【演练隔离环境】执行，**严禁在生产库上做恢复演练**。演练未通过不得上线。

| 步骤 | 操作 | 通过标准 |
|---|---|---|
| 1 | 对生产执行 1 次完整备份（§3.1 脚本手动触发），记录文件大小与 `sha256sum` | 退出码 0、文件非空、SHA256 留档 |
| 2 | 在演练环境以**同版本 MySQL 8.4** 新建空库 `beverage_restore_drill`，导入该备份 | 导入无报错；`flyway_schema_history` 与生产一致 |
| 3 | 只读核对核心表行数：`biz_store`、`biz_order`、`biz_order_item`、`biz_payment_record`、`biz_refund_record`、`biz_credit_account`、`biz_credit_ledger`、`biz_commission_ledger`、`biz_stock_log`、`biz_invoice_request` | 与生产快照行数一致（允许演练窗口内新增记录有据可查） |
| 4 | 只读核对不变量：授信账户 `available_amount = total_credit - used_amount - frozen_amount`；库存 `available_qty = physical_qty - locked_qty`；各账本 `idempotent_key` 无重复 | 差异为 0 |
| 5 | 启动后端指向演练库，检查 `/actuator/health`；登录后台抽查 3 笔订单、1 个授信账户、1 个仓库库存与 1 张开票申请。若用 `prod` profile 须注入与生产同格式的合法支付配置（或用隔离 profile + `PAY_MOCK_ENABLED=true`），**演练环境严禁发起任何真实资金交易** | 页面展示与备份快照一致，Flyway `validate-on-migrate` 通过 |
| 6 | 在演练库做 1 笔演练写操作（如新建测试调拨单），确认可正常写入后清理演练库与临时备份文件 | 无残留敏感文件 |
| 7 | 记录演练时间、RTO 实测耗时、RPO（每日备份→最长 24 小时 + binlog）、执行人与复核人【演练负责人 / 复核人占位】并签字归档 | 归档完成，方可进入上线/灰度 |

---

## 4. 每日凌晨资金/库存守恒巡检告警处理流程

> 本流程为运维**只读核查 + 受控补差**机制，不替代业务对账。巡检时间建议每日 **04:00**（在 00:05/00:15/03:00 定时任务与 02:30 备份之后），告警推送至【运维告警渠道占位】。

### 4.1 只读核对项（全部为 SELECT，禁止写操作）

| 核对域 | 核对口径（只读 SQL 思路） | 允许/异常判定 |
|---|---|---|
| 授信账户 | `available_amount = total_credit - used_amount - frozen_amount`；`status` 与 `overdue_locked`/`manual_frozen` 投影一致（`overdue_locked=1→OVERDUE_LOCKED`，否则 `manual_frozen=1→FROZEN`，否则 `NORMAL`） | 差异必须为 0；投影不一致即告警 |
| 授信账本 | `biz_credit_ledger` 按 `account_id` 汇总变动与账户 `used/frozen/available` 快照对齐；`idempotent_key` 唯一（数据库唯一索引兜底） | 差异为 0；唯一键冲突须查根因 |
| 支付与订单 | `biz_payment_record(SUCCESS, biz_type=ORDER)` 与 `biz_order.paid_amount`；`biz_refund_record(SUCCESS)` 合计与 `biz_order.refunded_amount`；`offline_verify_status=VERIFIED` 的订单须处于 `PAID_WAIT_PICK` 及之后且禁止自助秒退 | 差异为 0；`PAYING/PROCESSING` 属在途，等待补偿 |
| 预存款 | `biz_prepay_account.balance` 与 `biz_prepay_ledger.balance_after` 末条及汇总一致 | 差异为 0 |
| 佣金/提现 | `frozen_withdraw_amount` 与 `PENDING_REVIEW` 提现单金额合计一致；`available_balance` 与 `EARN/REVERSAL/PAYOUT/ADJUST` 流水对齐；负余额须有对应退货 `REVERSAL` 依据 | `available_balance < 0` 允许挂账但须有依据；`frozen` 差异为 0 |
| 库存 | `available_qty = physical_qty - locked_qty`、`locked_qty <= physical_qty`、四项数量 `>=0`；`SUM(biz_stock_log.change_qty)` 与 `physical_qty` 对齐（注意 `ORDER_LOCK/ORDER_RELEASE/RETURN_SCRAP_IN` 的 `change_qty=0`，数量记在 `remark`） | 任一差异或负值即 P0 告警 |
| 开票占用 | `biz_invoice_request_order` 对应申请状态仅 `SUBMITTED/PROCESSING/ISSUED`，无 `REJECTED/RED_FLUSHED` 残留占用 | 残留即告警 |
| 任务健康 | 应用日志检索 `scheduled job failed`；确认 `GET_LOCK` 未长期持锁 | 失败任务须排查，`lock not acquired` 在多实例下属正常 |

### 4.2 告警出现时的处置流程

1. **先只读取证（不写库）**：记录告警时间、差异金额/箱数、涉及的 `orderNo / storeId / accountId / bizNo / idempotent_key`，导出对应账本与流水只读快照，保留应用日志。
2. **排除在途与延迟**：检查是否处于支付/退款回调延时或补偿窗口（补偿每 2 分钟、迟到退款兜底每 5 分钟），等待 2~5 分钟再次只读复核；在途 `PAYING/PROCESSING` 不视为已收敛差异。
3. **定位根因**：按「渠道重复回调 / 并发 CAS 冲突 / 业务审批误操作 / 代码缺陷」分类，核对 `biz_notify_log` 回调日志与幂等键；**严禁仅凭差异数字直接改结果表**。
4. **受控补差（只增不删）**：
   - 授信/额度差异：经财务审批后新增带唯一幂等键的 `CREDIT_ADJUST` / 预存款 `ADJUST` 流水，备注关联审批单号与差异来源；
   - 佣金差异：新增 `ADJUST` 人工调整流水，**严禁清零负余额或改写 `EARN`/`REVERSAL` 历史行**；
   - 库存差异：使用后台库存调整（`adjust`，唯一 `bizNo` + 盘亏/盘盈备注）生成 `ADJUST` 流水，使 `physical/available` 与账实一致，禁止直接 UPDATE 库存表；
   - 支付/退款差异：走渠道查单与受控 `retry-refund`，绝不手工把支付单置 `SUCCESS`。
5. **双人复核与闭环**：财务/运维双人复核补差流水与幂等键，登记事件台账（根因、补差单号、审批人、恢复时间）；若根因为代码缺陷，保留现场并按 §6.3 Hotfix 流程修复，不得以「改库补差」掩盖 Bug。
6. **升级条件**：差异涉及真实资金且 30 分钟内无法收敛、出现负库存、重复扣款/重复退款 → 立即暂停灰度/放量并通知项目负责人，评估是否按 §6 回滚。

---

## 5. 1~2 周灰度试运行方案（真实跑单）

### 5.1 灰度范围与准入

- **人员**：3~5 名业务员【灰度业务员账号占位】+ 10 家熟识小超市【灰度门店主账号占位】，均由甲方指定并完成门店认证审核。
- **额度与风控**：灰度门店授信额度设小额上限【灰度授信额度占位】；灰度期间通过运营侧控制放量与新增注册，避免无准备的大规模真实资金压力。
- **环境**：连接真实微信支付/支付宝商户号，所有资金均为**真实小额交易**，独立对账台账；后端与数据库使用生产实例（或甲方指定的灰度实例），与生产备份/监控/巡检策略一致。
- **每日例会**：核对前一日订单、支付、退款、授信、库存、打卡与告警清单，当日问题当日闭环。

### 5.2 阶段安排（建议 10~14 天）

| 阶段 | 天数 | 场景 | 出口条件 |
|---|---|---|---|
| D0 真单验收 | 1 天 | 0.01 元微信（JSAPI/App）、0.01 元支付宝（App）真单支付与退款；线上还款真单；对公小额回单核销；首启隐私弹窗与 SDK 延迟初始化；账号注销流程 | 全部真单成功、回调与账本一致 |
| D1~D3 现结主链路 | 3 天 | 门店认证、4 级价格与区域限售、整箱下单、支付、配货锁单、改派仓库、241mm×140mm 三联实打、出库发货、自有货车签收回传/15 天自动收货 | 现结订单全链路无差异 |
| D4~D7 赊销与售后 | 4 天 | 授信开户/调额/冻结解冻、模式 A 代下单与老板确认、出库归集次月 15 号账单、整箱退货与破损理赔、赠品欠款、良品/报损分流入仓、四路退款结算 | 账单/账本/库存守恒无未闭环差异 |
| D8~D10 外勤/票据/分销/报表 | 3 天 | App 拜访打卡（`gcj02` + 后端时间水印）、异常打卡与首次坐标审核、开票申请→上传 PDF→蓝票红冲、二级推广奖励解锁与线下财务打款（含负余额拦截验证）、5 张 Excel 导出与脱敏核对 | 各角色 SOP 跑通，导出脱敏合格 |
| D11~D14 稳定与放量 | 2~4 天 | 连续观察、压力与告警复核、平台审核进度跟随（App Store / 小程序 / 五大安卓市场） | 连续 3 天零 P0/P1、巡检零未闭环差异 → 批准放量 |

### 5.3 真实跑单核对表（逐项签字）

| # | 验收项 | 预期结果 | 实际结果 / 签字占位 |
|---|---|---|---|
| 1 | 0.01 元微信支付 JSAPI（小程序）真单 | 回调验签成功，订单 `PAID_WAIT_PICK`，`biz_payment_record=SUCCESS` | 【结果 / 签字】 |
| 2 | 0.01 元微信支付 App 真单 | 同上，App 端调起与返回正常 | 【结果 / 签字】 |
| 3 | 0.01 元支付宝支付 App 真单 | 正式网关支付成功、回调验签与订单状态一致 | 【结果 / 签字】 |
| 4 | 0.01 元线上退款真单（微信/支付宝各 1 笔） | 原路退回成功，退款单 `SUCCESS`，订单 `refunded_amount` 一致 | 【结果 / 签字】 |
| 5 | 对公转账上传回单 → 财务核销 | 核销后订单 `PAID_WAIT_PICK`，**老板自助秒退被拒** | 【结果 / 签字】 |
| 6 | 4 级专属价与区域防串货 | 单店价 > 等级区域价 > 阶梯价 > 基础价；`DENY` 区域不可下单，价格快照正确 | 【结果 / 签字】 |
| 7 | 开始配货锁单 + 老板取消 | `PICKING` 后取消返回 `409 ORDER_409_002` | 【结果 / 签字】 |
| 8 | 人工改派仓库 | 原仓释放、新仓锁定成功；目标仓库存不足时整笔回滚 | 【结果 / 签字】 |
| 9 | `241mm × 140mm` 三联连续纸实打 | 三联对齐、Code128 可扫、赠品 0.00 元、明细合计=头金额、`print_count` +1 | 【结果 / 签字】 |
| 10 | 出库发货 + 自有货车签收回传 | `SHIPPED` → `RECEIVED`，签收凭证保存；赊销单归集账单且到期日为次月 15 号 | 【结果 / 签字】 |
| 11 | 整箱退货 / 破损理赔 | 良品 `GOOD_STOCK` 入可售、报损 `SCRAP_STOCK` 仅入 `scrap_qty`；退款与账本一致 | 【结果 / 签字】 |
| 12 | 买赠退货与赠品欠款 | 差额记 `UNPAID` 欠款、实退不为负；财务标记 `PAID/OFFSET` 留审计 | 【结果 / 签字】 |
| 13 | 开票申请 → 上传 PDF → 红冲 | 发票号唯一；有效开票期间退货被 `RETURN_409_001` 拦截；红冲后释放订单 | 【结果 / 签字】 |
| 14 | 拜访打卡与首次坐标审核 | 水印为后端服务器时间、坐标 `gcj02`；超距/降级进 `PENDING_REVIEW`；坐标锁定不可覆盖 | 【结果 / 签字】 |
| 15 | 二级推广奖励提现打款 | 双条件解锁后线下打款生成 `PAYOUT`；负余额/在途退货命中 `409 DIST_409_005` 被拦截 | 【结果 / 签字】 |
| 16 | 5 张 Excel 报表导出 | 跨度 ≤93 天、≤50,000 行；手机号/银行卡脱敏、公式注入转义正确 | 【结果 / 签字】 |
| 17 | 每日凌晨守恒巡检 | 连续 3 天零未闭环差异 | 【结果 / 签字】 |
| 18 | 各平台审核状态 | App Store / 微信小程序 / 五大安卓市场提审材料与演示账号有效 | 【结果 / 签字】 |

### 5.4 灰度熔断条件

出现以下任一情形立即暂停放量并启动回滚/修复：重复扣款或重复退款；账本/库存守恒差异 30 分钟内未收敛；负可售库存；支付回调连续失败；生产启动强校验失败或配置误配；P0 崩溃；密钥或手机号明文泄露。

---

## 6. 1 分钟紧急镜像回滚流程与 Hotfix 处置

### 6.1 回滚前置（发布时即落实）

- 每次发布前将当前稳定后端镜像打明确 tag 并保留至少 2 个历史版本：`【镜像仓库】/beverage-backend:prod-YYYYMMDD-HHMM`；前端静态资源保留上一版目录软链。
- **Flyway 铁律**：应用回滚**不回滚数据库迁移**（V1~V12 及新增迁移只增不改、须保持向后兼容）；若新版已执行新迁移且必须回退应用，须由研发评估兼容性并走专门数据修复预案，**严禁直接删改迁移文件或手工删 `flyway_schema_history` 记录**。`deploy/scripts/rollback.sh` 会先查询当前 `flyway_schema_history` 最高已迁移版本并与目标镜像声明版本（Dockerfile `LABEL org.beverage.flyway-max-version` 或 `--target-migration=`）比较，目标更低时直接中止；且必须显式传入 `--confirm-schema-compatible` 才允许回滚。

### 6.2 1 分钟紧急回滚步骤

```bash
# 1) 确认当前版本与故障（值班负责人决策）
cd 【生产部署目录】
docker compose -f 【生产编排文件】 ps
docker compose -f 【生产编排文件】 logs --tail=200 backend

# 2) 使用回滚脚本切换至上一稳定镜像 tag（脚本先校验 Flyway 兼容性并重建 backend/admin-web）
#    若原部署未使用 deploy/docker-compose.prod.yml，可先人工查询 flyway_schema_history 最高版本并确认目标镜像兼容
bash deploy/scripts/rollback.sh 【上一稳定版本 tag，如 prod-YYYYMMDD-HHMM】 --confirm-schema-compatible
# 目标镜像未声明迁移版本或需显式指定时：
# bash deploy/scripts/rollback.sh 【tag】 --confirm-schema-compatible --target-migration=12

# 3) 30 秒内验证（rollback.sh 内部已轮询 /actuator/health）
curl -fsS https://【API 域名】/actuator/health
docker compose -f deploy/docker-compose.prod.yml --env-file deploy/.env.prod logs --tail=100 backend
```

1. 验证管理后台登录与 1 笔只读查询（订单/库存）正常；若前端静态包为故障源，切回上一版 `admin-web` 目录并刷新 CDN/缓存。
2. 小程序与 App 已发布版本无法 1 分钟回退，须通过服务端兼容与平台新版本/热修复处理；同步告知各端用户与审核渠道。
3. 通知甲方业务群与项目负责人，登记故障事件单（触发时间、影响范围、回滚耗时、当前镜像 tag）。

### 6.3 Hotfix 标准处置步骤

1. **分支**：从 `main` 切 `fix/<scope>-<desc>`；涉及 `order/**`、`payment/**`、`credit/**`、`dist/**`、`warehouse/**`、`auth/**`、`db/migration/**` 等高危路径按 AGENTS.md 走 Sprint 集成分支与 M4 红队总审，**严禁直推 `main`**。
2. **修复与测试**：只修当前缺陷、不顺手重构；补充回归用例；执行 `mvn -B -ntp clean test`（真实 MySQL 8.4 + Redis 7 + ArchUnit 守卫）、前端 `pnpm typecheck` / `pnpm build`、Gitleaks 扫描。**严禁删除/弱化断言、跳过测试或 `@Disabled` 掩盖问题**。
3. **审查与合并**：PR → 确定性门禁 → 只读 `code-reviewer` 审查 `APPROVE` → 按标签合并；涉及数据库仅新增 `V{n+1}__xxx.sql`。
4. **发布**：打新镜像 tag → 先在演练/灰度环境验证核心链路与守恒巡检 → 生产发布 → 观察 30 分钟告警与回调日志。
5. **复盘**：输出根因、检测/恢复时长、是否产生资金或库存补差（含幂等键与审批单号）、防复发措施并归档。

---

## 附录 A：定制化 `backup-mysql.sh` 参考模板（仓库已提供 `deploy/scripts/backup-mysql.sh`，本附录仅作甲方定制参考）

```bash
#!/usr/bin/env bash
# 【生产主机】MySQL 8.4 每日备份脚本模板；所有敏感信息使用占位符或受控文件
set -Eeuo pipefail

BACKUP_DIR="【备份目录占位，如 /opt/backups/mysql】"
RETENTION_DAYS=30
DB_NAME="【生产库名占位】"
MYSQL_DEFAULTS_FILE="【权限 600 的 my.cnf 凭据文件路径占位】"
ALERT_WEBHOOK="【运维告警 Webhook 占位】"
REMOTE_TARGET="【异地备份存储目标占位】"
LOCK_FILE="${BACKUP_DIR}/.backup.lock"
STAMP="$(date +%Y%m%d-%H%M%S)"
OUT="${BACKUP_DIR}/${DB_NAME}-${STAMP}.sql.gz"

mkdir -p "${BACKUP_DIR}"
exec 9>"${LOCK_FILE}"
flock -n 9 || { echo "another backup is running"; exit 1; }

cleanup() { rm -f "${LOCK_FILE}"; }
trap cleanup EXIT

alert() {
  # TODO: 按甲方告警渠道实现；严禁在告警消息中包含任何数据库口令
  curl -fsS -X POST -H 'Content-Type: application/json' \
    -d "{\"msg\":\"beverage backup failed: $1\"}" "${ALERT_WEBHOOK}" || true
}
trap 'alert "unexpected error at line $LINENO"' ERR

mysqldump --defaults-extra-file="${MYSQL_DEFAULTS_FILE}" \
  --single-transaction --routines --triggers --set-gtid-purged=OFF \
  --default-character-set=utf8mb4 --flush-logs --master-data=2 \
  "${DB_NAME}" | gzip -9 > "${OUT}"

test -s "${OUT}"
gzip -t "${OUT}"
sha256sum "${OUT}" > "${OUT}.sha256"

# 异地同步（按甲方实际方式替换）
# rsync -avz --delete "${BACKUP_DIR}/" "${REMOTE_TARGET}/" || alert "remote sync failed"

find "${BACKUP_DIR}" -type f -name "${DB_NAME}-*.sql.gz*" \
  -mtime +"${RETENTION_DAYS}" -delete
echo "backup ok: ${OUT}"
```

> 说明：`--flush-logs --master-data=2` 需生产 MySQL 开启 binlog 且备份账号具备相应权限；如使用云托管 MySQL，改用其官方备份 API 并同样落实「真实恢复演练 + 异地副本 + 失败告警」。

## 附录 B：生产关键环境变量核对表（仅列名，不填值）

`SPRING_PROFILES_ACTIVE`、`APP_JOBS_ENABLED`、`APP_MYSQL_DEV_URL`（生产按编排覆盖）、`APP_MYSQL_USER`、`APP_MYSQL_DEV_PASSWORD`、`REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`PAY_MOCK_ENABLED`、`WECHAT_AUTH_ENABLED`、`WECHAT_PAY_MODE`、`WECHAT_PAY_BASE_URL`、`WECHAT_PAY_MCHID`、`WECHAT_PAY_APP_ID`、`WECHAT_PAY_APP_APP_ID`、`WECHAT_PAY_MERCHANT_SERIAL_NO`、`WECHAT_PAY_PLATFORM_SERIAL_NO`、`WECHAT_PAY_MERCHANT_PRIVATE_KEY`、`WECHAT_PAY_PLATFORM_PUBLIC_KEY`、`WECHAT_PAY_API_V3_KEY`、`WECHAT_PAY_NOTIFY_URL`、`WECHAT_PAY_REFUND_NOTIFY_URL`、`ALIPAY_APP_ID`、`ALIPAY_GATEWAY_URL`、`ALIPAY_NOTIFY_URL`、`ALIPAY_MERCHANT_PRIVATE_KEY`、`ALIPAY_PUBLIC_KEY`、`APP_IMAGE_TAG`、`APP_STORAGE_TYPE`、`APP_STORAGE_LOCAL_DIR`（或对应 OSS 环境变量）、`OPS_ALERT_WEBHOOK_URL`、`TLS_CERTS_DIR`、`WEB_HTTP_PORT`、`WEB_HTTPS_PORT`、`JAVA_OPTS`。
