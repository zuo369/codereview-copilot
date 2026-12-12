-- ============================================================
-- H2（MODE=MySQL）测试用 DDL：表与列必须与 resources/db/schema.sql 保持一致，
-- 由 SchemaConsistencyTest 校验两者不会漂移。仅用于单元/集成测试，不用于生产。
-- ============================================================

CREATE TABLE IF NOT EXISTS `user` (
    `id`            BIGINT        NOT NULL AUTO_INCREMENT,
    `username`      VARCHAR(64)   NOT NULL,
    `password_hash` VARCHAR(100)  NOT NULL,
    `email`         VARCHAR(128)  DEFAULT NULL,
    `created_at`    TIMESTAMP(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    CONSTRAINT `uk_user_username` UNIQUE (`username`)
);

CREATE TABLE IF NOT EXISTS `api_token` (
    `id`         BIGINT      NOT NULL AUTO_INCREMENT,
    `user_id`    BIGINT      NOT NULL,
    `token_hash` CHAR(64)    NOT NULL,
    `name`       VARCHAR(64) NOT NULL,
    `expires_at` TIMESTAMP(3) DEFAULT NULL,
    PRIMARY KEY (`id`),
    CONSTRAINT `uk_api_token_hash` UNIQUE (`token_hash`),
    CONSTRAINT `fk_api_token_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
);

CREATE INDEX IF NOT EXISTS `idx_api_token_user` ON `api_token` (`user_id`);

CREATE TABLE IF NOT EXISTS `repository` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`        BIGINT       NOT NULL,
    `name`           VARCHAR(128) NOT NULL,
    `remote_url`     VARCHAR(512) DEFAULT NULL,
    `default_branch` VARCHAR(128) NOT NULL DEFAULT 'main',
    PRIMARY KEY (`id`),
    CONSTRAINT `uk_repository_user_name` UNIQUE (`user_id`, `name`),
    CONSTRAINT `fk_repository_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
);

CREATE INDEX IF NOT EXISTS `idx_repository_user` ON `repository` (`user_id`);

CREATE TABLE IF NOT EXISTS `review_task` (
    `id`                BIGINT         NOT NULL AUTO_INCREMENT,
    `user_id`           BIGINT         NOT NULL,
    `repository_id`     BIGINT         DEFAULT NULL,
    `trigger_type`      VARCHAR(16)    NOT NULL,
    `status`            VARCHAR(32)    NOT NULL DEFAULT 'QUEUED',
    `model_id`          VARCHAR(64)    DEFAULT NULL,
    `prompt_tokens`     INT            NOT NULL DEFAULT 0,
    `completion_tokens` INT            NOT NULL DEFAULT 0,
    `cost`              DECIMAL(10, 4) NOT NULL DEFAULT 0,
    `duration_ms`       BIGINT         DEFAULT NULL,
    `created_at`        TIMESTAMP(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `finished_at`       TIMESTAMP(3)   DEFAULT NULL,
    PRIMARY KEY (`id`),
    CONSTRAINT `fk_review_task_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`),
    CONSTRAINT `fk_review_task_repository` FOREIGN KEY (`repository_id`) REFERENCES `repository` (`id`) ON DELETE SET NULL
);

CREATE INDEX IF NOT EXISTS `idx_review_task_user_created` ON `review_task` (`user_id`, `created_at`);
CREATE INDEX IF NOT EXISTS `idx_review_task_status` ON `review_task` (`status`);

CREATE TABLE IF NOT EXISTS `review_finding` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `task_id`      BIGINT       NOT NULL,
    `file_path`    VARCHAR(512) NOT NULL,
    `start_line`   INT          NOT NULL,
    `end_line`     INT          NOT NULL,
    `severity`     VARCHAR(16)  NOT NULL,
    `category`     VARCHAR(32)  NOT NULL,
    `title`        VARCHAR(255) NOT NULL,
    `message`      TEXT         NOT NULL,
    `suggestion`   TEXT         NOT NULL,
    `agent_source` VARCHAR(64)  NOT NULL,
    PRIMARY KEY (`id`),
    CONSTRAINT `fk_review_finding_task` FOREIGN KEY (`task_id`) REFERENCES `review_task` (`id`) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS `idx_review_finding_task` ON `review_finding` (`task_id`);

CREATE TABLE IF NOT EXISTS `review_rule` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`         BIGINT       NOT NULL,
    `name`            VARCHAR(64)  NOT NULL,
    `description`     VARCHAR(512) DEFAULT NULL,
    `severity`        VARCHAR(16)  NOT NULL DEFAULT 'MINOR',
    `enabled`         TINYINT      NOT NULL DEFAULT 1,
    `prompt_fragment` TEXT         NOT NULL,
    PRIMARY KEY (`id`),
    CONSTRAINT `uk_review_rule_user_name` UNIQUE (`user_id`, `name`),
    CONSTRAINT `fk_review_rule_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
);

CREATE INDEX IF NOT EXISTS `idx_review_rule_user` ON `review_rule` (`user_id`);

CREATE TABLE IF NOT EXISTS `usage_daily` (
    `id`       BIGINT         NOT NULL AUTO_INCREMENT,
    `user_id`  BIGINT         NOT NULL,
    `date`     DATE           NOT NULL,
    `requests` INT            NOT NULL DEFAULT 0,
    `tokens`   BIGINT         NOT NULL DEFAULT 0,
    `cost`     DECIMAL(10, 4) NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    CONSTRAINT `uk_usage_daily_user_date` UNIQUE (`user_id`, `date`),
    CONSTRAINT `fk_usage_daily_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
);
