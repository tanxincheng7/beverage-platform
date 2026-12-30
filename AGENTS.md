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

## 6. GitHub Flow 与四层自动化审查流水线

### 6.1 分支模型
- **`main` 为受保护分支，严禁直推**（首个 Sprint 0 基线初始化推送除外）；所有变更必须经 Pull Request 合入。
- **低风险任务**：从 `main` 切出任务分支，命名 `<feat|fix|docs|chore|test>/<scope>-<desc>`（小写连字符，如 `feat/order-recalc`），开发完成后开 PR → `main`。
- **高危模块多任务开发**：使用 **Sprint 集成分支 `sprint/<sprint-name>`**（如 `sprint/s1-order-core`）：
  - 每个单任务 PR 基于并合入 `sprint/<sprint-name>`（自动 squash 合并，不污染 `main`）；
  - Sprint 收口时开 **1 个汇总 PR** → `main`，并打 `needs-m4-review` 标签，**批量贴给 MiniMax M4 红队审查一次**，通过后再合入 `main`。
  - 高危路径清单（由 `.github/workflows/pr-risk-label.yml` 自动判定）：`backend/src/main/java/**/order/**`、`payment/**`、`credit/**`、`dist/**`、`warehouse/**`、`auth/**`、`backend/src/main/resources/db/migration/**`、`backend/src/test/java/**/ArchitectureGuardTest.java`、`backend/pom.xml`、`.github/workflows/**`、`AGENTS.md`、`CLAUDE.md`、`.claude/**`、`docs/01-BUSINESS-RULES.md`、`docs/review-checklist.md`。

### 6.2 Conventional Commits 规范
- 提交信息统一格式：`<type>(<scope>): <subject>`（`type` ∈ `feat|fix|docs|chore|test|refactor|perf|build|ci`，`subject` 小写英文 + 简明动词短语；正文可选，说明“为什么”）。
- PR 标题与合并后的 squash 提交信息保持一致；PR 描述必须按 `.github/pull_request_template.md` 填写真实测试结果。

### 6.3 四层自动化防线
1. **第一层：确定性机器门禁**（零主观、必过才进入下一层）
   - `mvn -B -ntp clean test`（真实 MySQL 8.4 + Redis 7 + ArchUnit 架构守卫 `ArchitectureGuardTest`）；
   - 若涉及前端改动：`pnpm typecheck` / `pnpm build`（对应工程目录）；
   - Gitleaks 开源 CLI 全历史/PR 密钥扫描（`secret-scan` workflow）；
   - Flyway 迁移脚本只增不改校验（人工 + 审查清单）。
2. **第二层：隔离上下文只读 `code-reviewer` 子 Agent**
   - 通过 `.claude/agents/code-reviewer.md` 定义，工具仅 `Read, Grep, Glob, Bash`（禁止 Edit/Write），不看施工过程推理，仅基于 `git diff <baseRef>...HEAD` 与 `docs/review-checklist.md` 15 条硬规则走查；
   - 固定输出 `VERDICT: APPROVE` 或 `VERDICT: REQUEST_CHANGES`，`BLOCKER`/`MAJOR` ≥ 1 必须 `REQUEST_CHANGES`。
3. **第三层：硬熔断**
   - 测试失败或审查 `REQUEST_CHANGES` → 自动修复后重新执行第一、二层；
   - **自动返修最多 3 轮**；第 3 轮仍不通过必须立即硬停止并汇报残留问题，**绝不强推、绝不伪造通过、绝不降低门禁标准**。
4. **第四层：分级自动合并 / Sprint 级 M4 总审**
   - 目标分支 `main` + 标签 `low-risk`（且**不含** `high-risk` / `needs-m4-review`）+ CI 全绿 + 审查 `APPROVE` → `gh pr merge --squash --delete-branch` 自动合并；
   - 目标分支 `sprint/*` + CI 全绿 + 审查 `APPROVE` → 自动 squash 合入 Sprint 集成分支（高危变动留待 Sprint 收口统一汇总 PR 提交 M4 红队审查）；
   - 目标分支 `main` 且含 `high-risk` / `needs-m4-review` 标签 → **停止自动合并**，输出给 M4 红队审查的精简摘要与 `git diff` 范围命令，等待人工/M4 放行。
   - 一键流水线命令见 `.claude/commands/auto-task.md`（`/auto-task`）。

### 6.4 反作弊铁律（零容忍）
严禁以下任何为绕过门禁而做的行为：
- 删除、跳过、注释或弱化已有测试断言，或伪造 Mock/测试数据让用例“假通过”；
- 修改、放宽、删除 `ArchitectureGuardTest` 规则或 `backend/pom.xml` 中的 ArchUnit 依赖；
- 修改、删减 `docs/review-checklist.md` 审查条目，或引导 `code-reviewer` 放水；
- 滥用 `@SuppressWarnings` / `@Disabled` / `-DskipTests` / `continue-on-error` 掩盖真实错误；
- 跳过 CI 检查、强制推送（`--force`）受保护分支、绕过 PR 直推 `main`。
