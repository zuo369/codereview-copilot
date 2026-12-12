-- ============================================================
-- 初始化数据（幂等，仅插入缺失记录，不覆盖已有数据）
-- 演示账号：admin / admin123（BCrypt cost=10；正式环境务必修改）
-- 由 spring.sql.init 在启动时执行（见 application.yml），模块 B 维护
-- ============================================================

INSERT IGNORE INTO `user` (`username`, `password_hash`, `email`)
VALUES ('admin', '$2a$10$eHbK70L2Gundg2wiCmKC4eOe1UDI2HAMgEDNydzA9xj7KKQLaWO0W', 'admin@example.com');

-- 默认评审规则（归属 admin；规则名唯一，重复执行不会重复插入）
INSERT IGNORE INTO `review_rule` (`user_id`, `name`, `description`, `severity`, `enabled`, `prompt_fragment`)
SELECT `id`, '空指针与空引用检查', '检查可能为 null 的返回值、入参与集合元素被直接使用', 'BLOCKER', 1,
       '重点检查空指针与空引用风险：可能返回 null 的方法调用、未校验的入参、Optional 与集合元素的误用；发现后给出可执行的修复写法。'
FROM `user`
WHERE `username` = 'admin';

INSERT IGNORE INTO `review_rule` (`user_id`, `name`, `description`, `severity`, `enabled`, `prompt_fragment`)
SELECT `id`, '资源未释放检查', '检查文件流、数据库连接、锁等资源是否在异常路径下也能释放', 'MAJOR', 1,
       '检查资源管理：文件流、网络连接、数据库会话、显式锁是否使用 try-with-resources 或 finally 释放；异常路径是否会泄漏资源。'
FROM `user`
WHERE `username` = 'admin';

INSERT IGNORE INTO `review_rule` (`user_id`, `name`, `description`, `severity`, `enabled`, `prompt_fragment`)
SELECT `id`, '敏感信息与日志泄漏检查', '检查密钥、令牌、密码等敏感数据是否被硬编码或写入日志', 'MAJOR', 1,
       '检查敏感信息处理：密钥/令牌/密码是否硬编码、是否出现在日志或异常堆栈、是否随响应体外泄；给出脱敏与配置化建议。'
FROM `user`
WHERE `username` = 'admin';
