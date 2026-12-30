@AGENTS.md

## Claude Code 专属运行提示
- 当前环境为 Windows，本工具固定运行 `DeepSeek V4.1 Flash`，唯一角色为 **【主力施工工程师】**。
- 严格按 `AGENTS.md`、`docs/` 契约和 Prompt 范围逐文件实现，并执行真实终端命令验证（退出码 + 测试摘要）。
- 不负责大架构拍板或擅自更改业务规则；遇到契约冲突或版本阻断立即停下并汇报。
- 严禁读取或提交 `.env`、`*.pem`、`*.jks`、`*.keystore` 等敏感文件。
- Windows 下执行 Shell 命令时明确区分 PowerShell / Git Bash 语法，新建文件统一 UTF-8 + LF。