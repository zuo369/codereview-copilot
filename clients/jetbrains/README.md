# clients/jetbrains — 模块 B：JetBrains 插件

Java 17 + IntelliJ Platform SDK 2023.3（Gradle 8.7）。实现 B1-1 ~ B1-7：

1. 插件工程（`build.gradle.kts`、`plugin.xml`、`runIde`）
2. 令牌设置（设置页 + PasswordSafe）
3. Action（评审选区、评审当前文件、项目扫描）
4. 上下文采集（Editor/PSI 读取代码与 git 分支/提交）
5. API 客户端（HTTP + SSE 解析，断线重连 1 次 → 轮询降级）
6. 结果展示（ToolWindow 结果面板 + Inspection 编辑器高亮）
7. Java DTO 契约测试（与 `shared/contracts/examples/` 示例报文对齐）

## 目录结构

```
clients/jetbrains/
├── build.gradle.kts / settings.gradle.kts / gradle.properties
├── gradle/wrapper/            # Gradle 8.7 wrapper
└── src/
    ├── main/java/cn/csu/crc/jetbrains/
    │   ├── action/            # 三个评审动作 + 基类（上下文组装 → 后台执行）
    │   ├── inspection/        # CodeReviewInspection：findings → 编辑器高亮
    │   ├── model/             # 契约 DTO（ApiResponse / ReviewCreateRequest / Finding / SSE 事件…）
    │   ├── service/           # ReviewApiClient（HTTP+SSE）、SseParser、TokenService、
    │   │                      # ContextCollector（选区/文件/git）、ReviewTaskExecutor
    │   ├── settings/          # TokenSettingsState + TokenSettingsConfigurable（设置页）
    │   └── toolwindow/        # ReviewSessionService（会话快照）+ 工具窗口
    ├── main/resources/META-INF/plugin.xml
    └── test/java/…            # ContractDeserializationTest、SseParserTest
```

## 构建

```bash
cd clients/jetbrains
./gradlew test          # 契约测试 + SSE 解析测试
./gradlew buildPlugin   # 产出 build/distributions/codereview-copilot-jetbrains-0.1.0.zip
./gradlew runIde        # 启动沙盒 IDE 调试
```

首次构建会从 JetBrains 仓库下载 IntelliJ Community 2023.3（约 600MB）。

## 使用

1. 后端启动（`server/`，默认 `http://127.0.0.1:8081`），在 Web 端登录后创建设备令牌（`crc_` 前缀）；
2. IDE 中打开 **Settings > Tools > CodeReview Copilot**：填写服务地址与设备令牌，可选严重级别阈值、规则 ID、默认仓库 ID，点「测试连接」验证（调用 `GET /api/v1/auth/me`）；
3. 触发评审：
   - 编辑器右键 **评审选区**（仅有选区时可用，trigger=`selection`）；
   - 编辑器/项目树右键 **评审当前文件**（trigger=`file`）；
   - **Tools > 项目扫描评审**（采集最多 20 个源码文件，trigger=`scan`）；
4. 右侧 **CodeReview Copilot** 窗口实时显示阶段进度（stage 事件）、流式意见（finding 事件）与 summary；双击意见行跳转到对应文件行号；
5. 评审完成后编辑器内以 Inspection 高亮问题（BLOCKER→错误、MAJOR→错误/警告、MINOR→弱警告、INFO→信息）。

## 与后端的协议对齐

- 创建任务：`POST /api/v1/reviews` → HTTP 202 `{reviewId, streamUrl}`（`ApiResponse` 信封），`repository` 仅在设置中配置了仓库 ID 时提交；
- 事件流：`GET {streamUrl}`（`text/event-stream`），事件 `stage / finding / done / error / ping`，未知事件忽略；
- 断线处理：重连 1 次，仍失败则每秒轮询 `GET /api/v1/reviews/{id}` 直至 `DONE` / `ERROR`（上限 300s）；
- 错误码：1xxx 认证（提示更新令牌）、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统。

## 提交前自测

```bash
./gradlew test      # 全绿
./gradlew buildPlugin
```

`runIde` 冒烟：设置页保存令牌 → 选区评审 → 结果窗口出现阶段进度 → 完成后出现意见且编辑器高亮。

## 已知限制

- SSE 订阅使用 `Authorization: Bearer` 头（`java.net.http.HttpClient`），无需后端 `?access_token=` 兼容路径；
- 令牌保存在 IDE PasswordSafe（操作系统钥匙串），不写入 `codereview-copilot.xml` 明文；
- Inspection 基于当前会话快照做文件相对路径匹配，仅在评审完成后重新触发 Inspection 才更新高亮（编辑器重开/重析后生效）。
