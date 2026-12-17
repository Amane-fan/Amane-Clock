## Agent skills

### 任务管理

本项目采用本地 Markdown 文件管理需求、开发任务和问题，
统一存放在 `.scratch/` 目录下。

详细规范见 `docs/agents/issue-tracker.md`。

### 领域文档

本项目采用单领域架构，使用根目录的 `GLOSSARY.md`
管理领域术语，使用 `docs/adr/` 记录架构决策。

详细规范见 `docs/agents/domain.md`。

### 版本交付

- 所有交付 APK 统一归档到仓库根目录的 `build/delivery/`，按 `Amane-Clock-<versionName>-<构建类型>.apk` 命名，例如 `Amane-Clock-1.1.0-debug.apk`。
- 同版本、同构建类型重新构建时更新对应文件。向用户提供归档后的 APK 路径。
- 每次发布新版本时，核验新 APK 和附注标签后，执行 `./Complete-Delivery.ps1 -Version <versionName>` 清空 `build/delivery/` 中旧版本的 APK 和 ZIP，保留当前版本及其他无关文件。
- 每个交付版本都必须有对应的 Git 附注标签 `v<versionName>`，例如 `v1.1.0`。标签必须指向生成该版本 APK 的提交。
- 交付前核对 APK 版本、归档文件名和标签指向。已有同名标签时不得覆盖或移动，若交付代码有变更，应递增版本号并创建新标签。

### 语言规范

- 与用户交流时使用简体中文。
- 需求文档、开发任务、架构决策和项目说明使用简体中文。
- 代码注释使用简体中文。
- 代码标识符遵循 Kotlin 和 Android 的英文命名规范。
- 保留工具所需的英文关键字和字段名称。
