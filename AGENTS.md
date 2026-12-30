# AGENTS.md — 饮料生产企业 B2B 订货 + SFA + 二级分销 + 赊销系统（全局工程铁律）

> 本文件是所有本地 AI Agent（MiniMax M4 / DeepSeek V4.1 Flash）的最高工程约束。
> 每次执行任务前必须先阅读本文件与 `docs/01-BUSINESS-RULES.md`；凡与本文件冲突的做法，一律停下上报，不得自行发挥。

## 1. 仓库结构（Monorepo）
- `docs/`：冻结业务规则（01）、技术架构（02）、枚举与错误码（03）、按模块滚动编写的接口契约（`api/`）
- `backend/`：Java 21 + Spring Boot 模块化单体 + MyBatis-Plus + Flyway
- `admin-web/`：Vue 3 + Vite + TypeScript + Element Plus（PC 管理后台）
- `app-uniapp/`：Uni-app Vue 3 + TypeScript + Pinia（iOS / Android / 微信小程序；兼容 CLI 构建，前期不强依赖 HBuilderX）
- `docker/`：本地开发与测试用 Docker Compose（MySQL 8.x / Redis 7.x / 后端服务 / Nginx）

## 2. 技术栈与环境约束
- 开发机：Windows；所有文本、SQL、Shell、Dockerfile **必须使用 UTF-8 + LF 换行**（通过 `.gitattributes` 强制约束）。
- 数据库与中间件：MySQL 8.x（InnoDB）、Redis 7.x、业务服务统一通过 Docker 运行和测试。
- **严禁**使用 H2 内存库假装验证并发 SQL、行锁、JSON 或 Flyway 迁移脚本；涉及 DB 的核心集成测试必须跑真实 MySQL 8。
- JDK 固定 **JDK 21 LTS**。Spring Boot 具体大版本（4.x 还是 3.5.16 兜底）以 `docs/02-ARCHITECTURE.md` 经依赖兼容校验后的拍板版本为准，锁死后不得随意升降级。
- **严禁**随意修改已提交的 Flyway 迁移文件（如 `V1__init.sql`）；后续变更只能新增 `V2__xxx.sql`。
- **严禁**在代码中引入高德/百度/腾讯等需要商业授权费（5万+/年）的地图底图或逆地理编码 SDK。

## 3. 资金、并发与数据安全红线（零容忍）
1. **金额类型与舍入**：数据库统一 `DECIMAL(12,2)`；Java 统一 `BigDecimal`，除法/比例计算必须显式指定 `RoundingMode.HALF_UP` 且保留 2 位小数；**严禁使用 `float` / `double` 表示金额**。
2. **后端重算**：下单、改单、退货、赠品扣减、佣金计算、运费计算一律以后端查询数据库后的重算结果为准，**严禁信任前端传入的任何金额、单价、折扣、库存或权限字段**。
3. **记账式账本**：`biz_credit_ledger`（授信流水）与 `biz_commission_ledger`（佣金流水）均为**只增不删**账本，必须带唯一幂等键 `idempotent_key`；冲正/退货追回/人工调整只能插新流水（负数）。
4. **并发控制**：库存锁定/扣减、配货锁单 vs 自助秒退、授信额度冻结/释放必须使用**条件 `UPDATE`（原子 CAS / 乐观锁 `version`）并校验影响行数 `== 1`**；禁止无保护的“先 `SELECT` 再 `UPDATE`”。
5. **事务边界**：避免 `@Transactional` 同类自调用导致代理失效；禁止在事务内发起远程 HTTP 调用（支付下单/查单/退款/短信/OSS 上传）；资金状态变更与外部调用分离（先落库/锁状态，再调外部，依赖回调+查单补偿）。
6. **多租户/多门店与越权防护**：不得写死 `user.store_id`；业务请求必须从服务端校验过的鉴权上下文读取 `userId`、`currentStoreId` 与门店成员角色；所有按 ID 查询/操作订单、账单、回单、退货的接口必须校验归属权（防 IDOR）。
7. **坐标系一致性**：门店档案坐标与业务员拜访打卡坐标**统一使用 `gcj02`**；水印时间戳**必须使用后端服务器时间**。
8. **秘钥与隐私安全**：严禁在源码、日志或 Git 提交中硬编码任何真实密钥、私钥、APIv3Key、OSS Secret 或手机号明文日志；开发期支付仅使用 Mock / 支付宝沙箱 / 自建协议仿真证书（统一放 `.gitignore` 忽略目录或测试资源）。

## 4. 编码与测试规范
- 所有状态值、渠道、角色、错误码必须引用 `docs/03-ENUMS-AND-ERRORS.md` 中的定义，严禁散落魔法字符串。
- 涉及以下模块的代码变更完成后，**必须运行真实构建/测试命令**并返回真实退出码与关键摘要：
  - 后端：`mvn test` / 对应模块 `mvn test -Dtest=...`
  - 管理后台：`pnpm typecheck` 与 `pnpm build`
  - 客户端：`pnpm typecheck`（及对应目标端编译校验）
- **严禁**为了“让测试通过”而删除/弱化已有断言、跳过测试或伪造 Mock 返回掩盖真实 Bug。
- 任务边界原则：每次只修改当前 Prompt 明确指定的范围，不顺手“顺便重构”无关模块；遇到与契约冲突或信息缺失时，立即停下并输出疑问清单。

## 5. Agent 任务完成汇报格式（固定）
每次任务结束必须按以下 4 项精简汇报：
1. `新增/修改文件列表`（逐项一行说明改动）
2. `执行的命令与真实结果`（命令 + 成功/失败 + 关键数字如通过用例数）
3. `与契约的差异/风险/待拍板项`（无则写“无”）
4. `建议下一步动作`