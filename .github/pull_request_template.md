## 改动摘要
<!-- 简要描述本次改动内容与原因 -->

## 目标分支与风险分级
- 目标分支：`main` / `sprint/<name>`
- [ ] `low-risk`（未命中高危路径，CI 全绿 + 审查 APPROVE 后可自动 squash 合并）
- [ ] `high-risk`（命中高危路径：`order/payment/credit/dist/warehouse/auth`、Flyway 迁移、`backend/pom.xml`、workflows、契约文档等）
- [ ] `needs-m4-review`（目标为 `main` 的高危 PR，等待 MiniMax M4 红队总审）
- 是否使用 Sprint 集成分支：是 / 否

## 真实测试结果
- 后端命令：`mvn -B -ntp clean test`（真实 Docker MySQL 8.4 + Redis 7 + ArchUnit `ArchitectureGuardTest`）
  - 退出码：
  - 用例摘要（Tests run / Failures / Errors / Skipped）：
- 前端校验（如涉及）：`pnpm typecheck` / `pnpm build`：
- `code-reviewer` 子 Agent 结论：`VERDICT: APPROVE` / `VERDICT: REQUEST_CHANGES`（自动返修轮数：）

## Flyway 变更确认
- [ ] 本次未修改 Flyway 迁移脚本
- [ ] 本次仅新增新迁移文件（如 `V2__xxx.sql`），未修改任何已提交迁移
- [ ] 迁移/表结构变更已同步 `docs/03-ENUMS-AND-ERRORS.md`

## 敏感信息自查
- [ ] 未包含 `.env`、证书、私钥、真实密钥、token 或手机号明文
- [ ] `secret-scan`（gitleaks）检查通过
- [ ] 仅提交脱敏占位模板（如 `.env.example`）

## M4 审查状态
- [ ] 不适用（`low-risk`）
- [ ] 待 M4 红队审查
- [ ] M4 审查通过（日期 / 结论）
