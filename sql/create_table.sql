-- 创建库
create database if not exists positive_ai_code;

-- 切换库
use positive_ai_code;

-- 用户表
-- 以下是建表语句

-- 用户表
create table if not exists user
(
    id           bigint auto_increment comment 'id' primary key,
    userAccount  varchar(256)                           not null comment '账号',
    userPassword varchar(512)                           not null comment '密码（BCrypt 哈希）',
    userName     varchar(256)                           null comment '用户昵称',
    userAvatar   varchar(1024)                          null comment '用户头像',
    userProfile  varchar(512)                           null comment '用户简介',
    userRole     varchar(256) default 'user'            not null comment '用户角色：user/admin',
    editTime     datetime     default CURRENT_TIMESTAMP not null comment '编辑时间',
    createTime   datetime     default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime   datetime     default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete     tinyint      default 0                 not null comment '是否删除',
    vipExpireTime datetime     null comment '会员过期时间',
    vipCode       varchar(128) null comment '会员兑换码',
    vipNumber     bigint       null comment '会员编号',
    shareCode     varchar(20)  DEFAULT NULL COMMENT '分享码',
    inviteUser    bigint       DEFAULT NULL COMMENT '邀请用户 id',
        UNIQUE KEY uk_userAccount (userAccount),
    INDEX idx_userName (userName)
) comment '用户' collate = utf8mb4_unicode_ci;

-- 案例广场分类标签（后台可管理）
create table if not exists app_category
(
    id         bigint auto_increment comment 'id' primary key,
    name       varchar(64)                        not null comment '分类名称',
    sortOrder  int      default 0                 not null comment '排序，越小越靠前',
    createTime datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete   tinyint  default 0                 not null comment '是否删除',
    UNIQUE KEY uk_category_name (name),
    INDEX idx_sortOrder (sortOrder)
) comment '应用分类标签' collate = utf8mb4_unicode_ci;

-- 默认分类
insert into app_category (name, sortOrder)
select * from (
    select '工具' as name, 10 as sortOrder union all
    select '网站', 20 union all
    select '数据分析', 30 union all
    select '活动页面', 40 union all
    select '管理平台', 50 union all
    select '用户应用', 60 union all
    select '个人管理', 70 union all
    select '游戏', 80
) as seed
where not exists (select 1 from app_category limit 1);

-- 应用表
create table app
(
    id           bigint auto_increment comment 'id' primary key,
    appName      varchar(256)                       null comment '应用名称',
    cover        varchar(512)                       null comment '应用封面',
    initPrompt   text                               null comment '应用初始化的 prompt',
    codeGenType  varchar(64)                        null comment '代码生成类型（枚举）',
    deployKey    varchar(64)                        null comment '部署标识',
    deployedTime datetime                           null comment '部署时间',
    priority     int      default 0                 not null comment '优先级',
    categoryId   bigint                             null comment '案例广场分类 id',
    userId       bigint                             not null comment '创建用户id',
    editTime     datetime default CURRENT_TIMESTAMP not null comment '编辑时间',
    createTime   datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime   datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete     tinyint  default 0                 not null comment '是否删除',
    UNIQUE KEY uk_deployKey (deployKey), -- 确保部署标识唯一
    INDEX idx_appName (appName),         -- 提升基于应用名称的查询性能
    INDEX idx_userId (userId),           -- 提升基于用户 ID 的查询性能
    INDEX idx_categoryId (categoryId)
) comment '应用' collate = utf8mb4_unicode_ci;

-- 已有库升级（可重复执行时忽略报错）
-- ALTER TABLE app ADD COLUMN categoryId bigint null comment '案例广场分类 id' after priority;
-- ALTER TABLE app ADD INDEX idx_categoryId (categoryId);

-- 对话历史表
create table chat_history
(
    id          bigint auto_increment comment 'id' primary key,
    message     text                               not null comment '消息',
    messageType varchar(32)                        not null comment 'user/ai',
    appId       bigint                             not null comment '应用id',
    userId      bigint                             not null comment '创建用户id',
    createTime  datetime default CURRENT_TIMESTAMP not null comment '创建时间',
    updateTime  datetime default CURRENT_TIMESTAMP not null on update CURRENT_TIMESTAMP comment '更新时间',
    isDelete    tinyint  default 0                 not null comment '是否删除',
    parentId   bigint  null comment '父消息id（用于上下文关联）',
    INDEX idx_appId (appId),                       -- 提升基于应用的查询性能
    INDEX idx_createTime (createTime),             -- 提升基于时间的查询性能
    INDEX idx_appId_createTime (appId, createTime) -- 游标查询核心索引
) comment '对话历史' collate = utf8mb4_unicode_ci;

-- 代码生成异步任务（RocketMQ 消费状态）
create table if not exists code_gen_task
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


