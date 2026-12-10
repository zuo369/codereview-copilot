# clients/jetbrains — 模块 B：JetBrains 插件

Java + IntelliJ Platform SDK（Gradle）。负责任务：

1. 插件工程（build.gradle.kts、plugin.xml、runIde）
2. 令牌设置（PasswordSafe）
3. Action（评审选区、评审当前文件、项目扫描）
4. 上下文采集（PSI/Editor 读取代码与 git 信息）
5. API 客户端（HTTP + SSE 解析）
6. 结果展示（Inspection 检查项 + ToolWindow 面板）
7. Java DTO 契约测试（与 `shared/contracts/` 示例报文对齐）

完整任务清单见 [项目架构说明书](../../docs/项目架构说明书.md) 第 9.4 节（B1-1 ~ B1-7）。

## 工程初始化步骤（B1-1）

```bash
cd clients/jetbrains
# 使用 IntelliJ Platform Plugin Template 或手写 Gradle 工程：
# build.gradle.kts 配置 intellij { version.set("2023.3") } + patchPluginXml
# src/main/resources/META-INF/plugin.xml 声明 action / inspection / toolWindow
./gradlew runIde   # 启动调试 IDE
```

## 依赖约定

- 接口以 `shared/contracts/` 为准；Java DTO 手写，配套反序列化示例报文（`examples/`）的单元测试；
- 联调前使用模块 C 提供的 mock 服务。

## 提交前自测

- `./gradlew build` 通过（含 pluginVerifier 可选）；
- `./gradlew runIde` 启动后三个 Action 可见且执行无异常。
