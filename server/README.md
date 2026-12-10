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

## 工程初始化步骤（B2-1）

```bash
cd server
# 可用 Spring Initializr 生成：Maven + Java 17 + Spring Web + MyBatis + MySQL Driver + Redis
./mvnw spring-boot:run   # 端口 8081
```

## 关键约定

- 统一响应体 `{code, message, data}`；错误码分段：1xxx 认证、2xxx 参数、3xxx 任务、4xxx 模型服务、5xxx 系统；
- 数据库表结构见架构说明书 4.6 节（7 张表）；
- Redis 键规范：`cr:cache:review:{hash}`、`cr:task:{id}:status`、`cr:sse:{taskId}`、`cr:ratelimit:{userId}`；
- 内部调用 Agent 服务携带 `INTERNAL_TOKEN`。

## 提交前自测

- `./mvnw test` 通过；
- 接口自测集合（Apifox/Postman）覆盖本次改动；
- 涉及 SQL 变更时提交迁移脚本与说明。
