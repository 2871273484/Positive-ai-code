-- 已有库增加代码生成异步任务表
-- mysql -u root -p --default-character-set=utf8mb4 positive_ai_code < sql/upgrade_code_gen_task.sql

USE positive_ai_code;
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS code_gen_task
(
    id           bigint auto_increment comment 'id' primary key,
    userId       bigint                             not null comment '提交用户 id',
    appId        bigint                             null comment '应用 id，创建任务完成后回填',
    taskType     varchar(32)                        not null comment 'CREATE / GENERATE',
    status       varchar(32)                        not null comment 'QUEUED / RUNNING / DONE / FAILED',
    message      text                               not null comment '创建 prompt 或生成消息',
    errorMessage varchar(1024)                      null comment '失败原因',
    createTime   datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime   datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete     tinyint  default 0                 not null comment '是否删除',
    INDEX idx_userId (userId),
    INDEX idx_appId (appId),
    INDEX idx_status (status),
    INDEX idx_status_updateTime (status, updateTime)
) comment '代码生成异步任务' collate = utf8mb4_unicode_ci;
