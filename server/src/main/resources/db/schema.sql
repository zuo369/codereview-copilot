-- ============================================================
-- CodeReview Copilot 业务库 DDL（MySQL 8.0+，模块 B 维护）
-- 对应《项目架构说明书》4.6 节 7 张表；本脚本幂等，可重复执行。
-- 默认库名 codereview，由 spring.sql.init 在启动时自动执行（见 application.yml）。
-- ============================================================

-- 1. 用户账号
CREATE TABLE IF NOT EXISTS `user` (
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '用户 ID',
    `username`      VARCHAR(64)  NOT NULL COMMENT '登录名',
    `password_hash` VARCHAR(100) NOT NULL COMMENT '密码哈希（BCrypt，不存明文）',
    `email`         VARCHAR(128) DEFAULT NULL COMMENT '邮箱',
    `created_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_user_username` (`username`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用户账号';

-- 2. 插件设备令牌（仅存哈希）
CREATE TABLE IF NOT EXISTS `api_token` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT COMMENT '令牌 ID',
    `user_id`    BIGINT      NOT NULL COMMENT '所属用户',
    `token_hash` CHAR(64)    NOT NULL COMMENT 'SHA-256(令牌明文) 十六进制，不存明文',
    `name`       VARCHAR(64) NOT NULL COMMENT '令牌名称（设备/用途）',
    `expires_at` DATETIME(3) DEFAULT NULL COMMENT '过期时间，NULL 表示长期有效',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_api_token_hash` (`token_hash`),
    KEY `idx_api_token_user` (`user_id`),
    CONSTRAINT `fk_api_token_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '插件设备令牌';

-- 3. 受管仓库
CREATE TABLE IF NOT EXISTS `repository` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '仓库 ID',
    `user_id`        BIGINT       NOT NULL COMMENT '所属用户',
    `name`           VARCHAR(128) NOT NULL COMMENT '仓库名称',
    `remote_url`     VARCHAR(512) DEFAULT NULL COMMENT '远端地址（HTTPS/SSH）',
    `default_branch` VARCHAR(128) NOT NULL DEFAULT 'main' COMMENT '默认分支',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_repository_user_name` (`user_id`, `name`),
    KEY `idx_repository_user` (`user_id`),
    CONSTRAINT `fk_repository_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '受管仓库';

-- 4. 评审任务（选区/文件/保存/扫描共用）
CREATE TABLE IF NOT EXISTS `review_task` (
    `id`                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '任务 ID',
    `user_id`           BIGINT        NOT NULL COMMENT '所属用户',
    `repository_id`     BIGINT        DEFAULT NULL COMMENT '所属仓库，插件未关联仓库时为空',
    `trigger_type`      VARCHAR(16)   NOT NULL COMMENT 'SELECTION / FILE / SAVE / SCAN',
    `status`            VARCHAR(32)   NOT NULL DEFAULT 'QUEUED' COMMENT 'QUEUED→CONTEXT_BUILD→RAG_RETRIEVE→AGENT_REASONING→REVIEW_GENERATE→DONE/ERROR',
    `model_id`          VARCHAR(64)   DEFAULT NULL COMMENT '本次使用的模型标识',
    `prompt_tokens`     INT           NOT NULL DEFAULT 0 COMMENT '输入 token 数',
    `completion_tokens` INT           NOT NULL DEFAULT 0 COMMENT '输出 token 数',
    `cost`              DECIMAL(10, 4) NOT NULL DEFAULT 0 COMMENT '估算费用（元）',
    `duration_ms`       BIGINT        DEFAULT NULL COMMENT '总耗时（毫秒）',
    `created_at`        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    `finished_at`       DATETIME(3)   DEFAULT NULL COMMENT '完成时间',
    PRIMARY KEY (`id`),
    KEY `idx_review_task_user_created` (`user_id`, `created_at`),
    KEY `idx_review_task_status` (`status`),
    CONSTRAINT `fk_review_task_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`),
    CONSTRAINT `fk_review_task_repository` FOREIGN KEY (`repository_id`) REFERENCES `repository` (`id`) ON DELETE SET NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '评审任务';

-- 5. 评审意见明细
CREATE TABLE IF NOT EXISTS `review_finding` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '意见 ID',
    `task_id`      BIGINT       NOT NULL COMMENT '所属评审任务',
    `file_path`    VARCHAR(512) NOT NULL COMMENT '仓库相对路径',
    `start_line`   INT          NOT NULL COMMENT '起始行（从 1 起）',
    `end_line`     INT          NOT NULL COMMENT '结束行（从 1 起）',
    `severity`     VARCHAR(16)  NOT NULL COMMENT 'BLOCKER / MAJOR / MINOR / INFO',
    `category`     VARCHAR(32)  NOT NULL COMMENT 'BUG / SECURITY / PERFORMANCE / MAINTAINABILITY / STYLE',
    `title`        VARCHAR(255) NOT NULL COMMENT '一句话问题描述',
    `message`      TEXT         NOT NULL COMMENT '问题详情与依据',
    `suggestion`   TEXT         NOT NULL COMMENT '修改建议',
    `agent_source` VARCHAR(64)  NOT NULL COMMENT '产出该意见的 Agent 标识',
    PRIMARY KEY (`id`),
    KEY `idx_review_finding_task` (`task_id`),
    CONSTRAINT `fk_review_finding_task` FOREIGN KEY (`task_id`) REFERENCES `review_task` (`id`) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '评审意见明细';

-- 6. 自定义评审规则
CREATE TABLE IF NOT EXISTS `review_rule` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '规则 ID',
    `user_id`         BIGINT       NOT NULL COMMENT '所属用户',
    `name`            VARCHAR(64)  NOT NULL COMMENT '规则名称',
    `description`     VARCHAR(512) DEFAULT NULL COMMENT '规则说明',
    `severity`        VARCHAR(16)  NOT NULL DEFAULT 'MINOR' COMMENT '默认严重级别',
    `enabled`         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用：1 启用、0 停用',
    `prompt_fragment` TEXT         NOT NULL COMMENT '注入评审提示词的规则片段',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_review_rule_user_name` (`user_id`, `name`),
    KEY `idx_review_rule_user` (`user_id`),
    CONSTRAINT `fk_review_rule_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '自定义评审规则';

-- 7. 用量按日聚合
CREATE TABLE IF NOT EXISTS `usage_daily` (
    `id`       BIGINT         NOT NULL AUTO_INCREMENT COMMENT '记录 ID',
    `user_id`  BIGINT         NOT NULL COMMENT '所属用户',
    `date`     DATE           NOT NULL COMMENT '统计日期',
    `requests` INT            NOT NULL DEFAULT 0 COMMENT '调用次数',
    `tokens`   BIGINT         NOT NULL DEFAULT 0 COMMENT 'token 总数',
    `cost`     DECIMAL(10, 4) NOT NULL DEFAULT 0 COMMENT '费用（元）',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_usage_daily_user_date` (`user_id`, `date`),
    CONSTRAINT `fk_usage_daily_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '用量按日聚合';
