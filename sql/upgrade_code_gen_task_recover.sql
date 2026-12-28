-- 已有 code_gen_task 表增加补偿扫描索引
-- mysql -u root -p --default-character-set=utf8mb4 positive_ai_code < sql/upgrade_code_gen_task_recover.sql

USE positive_ai_code;
SET NAMES utf8mb4;

ALTER TABLE code_gen_task
    ADD INDEX idx_status_updateTime (status, updateTime);
