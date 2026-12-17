# 09 发布时清理旧版本归档

**Type:** maintenance
**Status:** resolved
**Blocked by:** None

## 验收标准

- AGENTS.md 明确每次发布新版本时清空旧版本的 APK 和 ZIP。
- 在核验 1.2.2 后执行，保留当前版本及无关文件，保留历史标签。

## Comments

## Answer

已更新 AGENTS.md，按发布流程核验 v1.2.2 后运行 Complete-Delivery.ps1，移除 7 个旧 APK 和 4 个旧 ZIP。交付目录仅保留 1.2.2 调试包，历史 Git 标签完整。
