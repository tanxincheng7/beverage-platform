---
description: 一键全自动开发任务流水线（写码 → 门禁 → 隔离审查 → 自动返修≤3轮 → 提交推送 → PR → 按风险分级收口）
argument-hint: <目标分支 main|sprint/name> <任务分支名或任务描述>
---

# /auto-task — 全自动任务流水线

参数（`$ARGUMENTS`）：
- 第 1 段：目标分支 `BASE_BRANCH`（`main` 或 `sprint/<name>`，默认 `main`）
- 其余：任务分支名（`<feat|fix|docs|chore|test>/<scope>-<desc>`）或任务描述

开始前必须先完整阅读：`AGENTS.md`（含 §6 GitHub Flow 与反作弊铁律）、`CLAUDE.md`、`docs/01-BUSINESS-RULES.md`、`docs/02-ARCHITECTURE.md`、`docs/03-ENUMS-AND-ERRORS.md`、`docs/review-checklist.md`。

## 流水线步骤（严格依序执行）

### 0. 解析参数与初始化
1. 解析 `$ARGUMENTS` 得到 `BASE_BRANCH` 与任务分支名（若给的是任务描述，按 Conventional 规范生成 `<type>/<scope>-<desc>`）。
2. 检查工作区必须干净：`git status --short` 为空；否则立即停止并汇报（不得 stash/丢弃他人改动）。
3. 同步目标分支：`git fetch origin` → `git switch <BASE_BRANCH>`（不存在则 `git switch -c <BASE_BRANCH> origin/<BASE_BRANCH>`）→ `git pull --ff-only origin <BASE_BRANCH>`。
4. 切出任务分支：`git switch -c <TASK_BRANCH> origin/<BASE_BRANCH>`。

### 1. 严格按范围实现
- 只修改本任务 Prompt 明确指定的范围；不顺手重构无关模块；遇到契约冲突或信息缺失立即停下汇报。
- 涉及 DB 的集成测试必须跑真实 MySQL 8（Docker `mysql-test`）与 Redis 7；严禁 H2 / 伪造 Mock 掩盖真实 Bug。
- 所有新增/修改文本文件保持 UTF-8 + LF；状态/渠道/错误码引用 `docs/03` 枚举。

### 2. 本地确定性门禁（每轮返修后都必须完整重跑）
- 后端改动：`docker compose -f docker/docker-compose.yml up -d mysql-test redis`（未启动时）→ `cd backend && mvn -B -ntp clean test`（包含 ArchUnit `ArchitectureGuardTest`）。
- 若存在前端改动且工程已初始化：对应目录 `pnpm typecheck` / `pnpm build`。
- 记录真实退出码与用例数；**任何一步失败都算本轮失败**。

### 3. 隔离上下文只读审查（子 Agent）
- 使用 Agent 工具调用 `code-reviewer` 子 Agent（`.claude/agents/code-reviewer.md`），Prompt 中明确给出：`baseRef=origin/<BASE_BRANCH>`、本次任务范围与相关契约文件清单，要求其仅基于 `git diff origin/<BASE_BRANCH>...HEAD` 与 `docs/review-checklist.md` 审查。
- 不要向它提供施工过程推理或“已通过”的暗示，保持独立对抗性。
- 原样记录其首行 `VERDICT: APPROVE` 或 `VERDICT: REQUEST_CHANGES` 与全部问题列表。

### 4. 硬熔断与自动返修循环
- 设 `ROUND = 0`。
- 当（门禁失败 或 `VERDICT == REQUEST_CHANGES`）时：
  1. `ROUND = ROUND + 1`；
  2. 若 `ROUND > 3` → **立即硬停止**：不得提交/推送/合并，汇报每轮门禁输出、审查问题清单与残留风险，交由人工/M4 决策；
  3. 仅修复审查/测试指出的问题（禁止删改测试断言、放宽 ArchUnit、修改 `docs/review-checklist.md` 或跳过测试）；
  4. `git add -A && git commit`（Conventional 修复提交）后回到第 2 步重新跑门禁与审查。
- 退出条件：门禁全绿 **且** `VERDICT == APPROVE`。

### 5. 提交与 PR
1. 按 Conventional Commits 整理提交（`<type>(<scope>): <subject>`）；若分支仅 1 个未推送的初始提交可 `git commit --amend` 修正信息，否则追加修复提交（不 force push）。
2. `git push -u origin <TASK_BRANCH>`。
3. 创建 PR 并套用模板（不要使用 `--fill`，避免模板被提交信息覆盖）：先按 `.github/pull_request_template.md` 生成填写完成的正文文件（如 `/tmp/pr-body.md`），再执行
   `gh pr create --base <BASE_BRANCH> --head <TASK_BRANCH> --title "<type>(<scope>): <subject>" --body-file /tmp/pr-body.md`
   （正文必须补齐：改动摘要、目标分支与风险分级、真实测试结果、Flyway 变更确认、敏感信息自查、M4 审查状态）。
4. 若修改了业务分支，确认风险标签 workflow 已运行：`gh pr view --json labels`。
5. 等待检查：`gh pr checks --watch`（或轮询 `gh pr checks <pr>` 直到全部检查结束），记录每个 check 的真实状态。

### 6. 自动收口规则（仅在门禁 + 审查 + CI 全部真实通过后才允许）
读取 PR 标签（`gh pr view --json labels,baseRefName`）：
- **目标分支为 `main` 且标签为 `low-risk` 且不含 `high-risk` / `needs-m4-review`** 且 CI 全绿且审查 `APPROVE` →
  `gh pr merge <pr> --squash --delete-branch`
- **目标分支为 `sprint/*`** 且 CI 全绿且审查 `APPROVE` →
  `gh pr merge <pr> --squash --delete-branch`（高危变动留在 Sprint 集成分支，待 Sprint 收口统一汇总 PR 提交 M4 审查）
- **目标分支为 `main` 且含 `high-risk` 或 `needs-m4-review` 标签** → **禁止合并**，输出给 MiniMax M4 红队审查用的精简摘要，并给出复查命令：
  ```
  git fetch origin
  git diff origin/main...origin/<TASK_BRANCH> --stat
  git diff origin/main...origin/<TASK_BRANCH>
  ```
- 若 CI 失败或标签状态不明：不合并，按第 4 步逻辑修复并重新推送（同样受 3 轮总熔断限制），仍不行则停止汇报。

### 7. 收尾汇报
按 `AGENTS.md §5` 的 4 项格式汇报：新增/修改文件列表、执行的命令与真实结果（含每轮门禁用例数、`code-reviewer` VERDICT、PR 链接与各 check 状态）、与契约的差异/风险/待拍板项、建议下一步动作。
