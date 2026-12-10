# server — Spring Boot 业务后端（模块化单体）

## 包范围与模块归属

```
server/src/main/java/cn/csu/crc/
├── auth/        # 模块 B：登录、JWT、设备令牌
├── review/      # 模块 B：评审任务生命周期、findings 落库、SSE 推送
├── rule/        # 模块 B：规则 CRUD
├── usage/       # 模块 B：用量统计
├── scan/        # 模块 C：扫描任务、进度、报告聚合
├── gateway/     # 模块 C：AgentGateway 接口与实现（Agent 客户端、模型策略）
├── common/      # 模块 B 初始化，全员可用：统一响应体、错误码、异常、拦截器
└── config/      # 模块 B 初始化：安全、Redis、MyBatis、线程池
```

**模块 B ↔ C 边界**：`review` 面向 `gateway` 的 `AgentGateway` 接口编程，实现由模块 C 提供；联调前使用模块 C 的 mock 实现。

完整任务清单见 [项目架构说明书](../../docs/项目架构说明书.md) 第 9.4 节（B2-1 ~ B2-8）与 9.5 节（C1-2、C3-1）。

## 工程状态（C3-1 已初始化最小骨架）

模块 C 于 C3-1 已初始化最小 Spring Boot 工程（`pom.xml` + 启动类 `CrcServerApplication`，
Spring Boot 3.5.6 / Java 17 / Web + Test），供 scan 模块独立编译与单测。
**模块 B 的 B2-1 直接在本工程基础上扩展**（补充 MyBatis / MySQL / Redis 依赖与
`config` / `common` 包），无需重新生成工程。

```bash
cd server
mvn test              # 单测（scan 模块 20 个用例）
mvn spring-boot:run   # 启动，端口 8081（scan 默认 mock 网关，见 application.yml）
```

## 关键约定

- 统一响应体 `{code, message, data}`；错误码分段：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统；
- 数据库表结构见架构说明书 4.6 节（7 张表）；
- Redis 键规范：`cr:cache:review:{hash}`、`cr:task:{id}:status`、`cr:sse:{taskId}`、`cr:ratelimit:{userId}`；
- 内部调用 Agent 服务携带 `INTERNAL_TOKEN`。

## 提交前自测

- `mvn test` 通过；
- 接口自测集合（Apifox/Postman）覆盖本次改动；
- 涉及 SQL 变更时提交迁移脚本与说明。
