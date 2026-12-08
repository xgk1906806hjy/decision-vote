-- ============================================================
-- 路口（decision_vote）数据库结构
-- MySQL 8.0+，字符集 utf8mb4
-- ============================================================

CREATE DATABASE IF NOT EXISTS decision_vote
    DEFAULT CHARACTER SET utf8mb4
    DEFAULT COLLATE utf8mb4_unicode_ci;

USE decision_vote;

-- 用户表
CREATE TABLE IF NOT EXISTS dv_user (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    openid      VARCHAR(64)  NOT NULL COMMENT '微信 openid',
    nickname    VARCHAR(64)  DEFAULT NULL,
    avatar      VARCHAR(512) DEFAULT NULL,
    bio         VARCHAR(255) DEFAULT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted     TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_openid (openid)
) ENGINE = InnoDB COMMENT ='用户';

-- 经历档案：用户主动声明的「我做过哪些选择、结果如何」
CREATE TABLE IF NOT EXISTS dv_experience (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL,
    scene       VARCHAR(64)  NOT NULL COMMENT '场景，如 考研/辞职/异地恋/买房',
    choice      VARCHAR(128) NOT NULL COMMENT '当时怎么选的',
    years_ago   INT          NOT NULL DEFAULT 0 COMMENT '距今几年',
    outcome     VARCHAR(16)  NOT NULL COMMENT 'worth=值得 regret=后悔 watching=观察中',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_user (user_id),
    KEY idx_scene (scene)
) ENGINE = InnoDB COMMENT ='经历档案';

-- 决策帖
CREATE TABLE IF NOT EXISTS dv_post (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NOT NULL,
    title         VARCHAR(120) NOT NULL,
    content       TEXT         NOT NULL,
    scene         VARCHAR(200) DEFAULT NULL COMMENT '所属场景，多标签逗号分隔（最多3个）',
    anonymous     TINYINT      NOT NULL DEFAULT 0 COMMENT '1=匿名展示',
    deadline      DATETIME     DEFAULT NULL COMMENT '投票截止',
    status        VARCHAR(16)  NOT NULL DEFAULT 'open' COMMENT 'open/closed',
    follow_up_months INT       NOT NULL DEFAULT 3 COMMENT '回访周期（月）：1/3/6/12',
    view_count    INT          NOT NULL DEFAULT 0,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    deleted       TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_status_created (status, created_at),
    KEY idx_scene (scene),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT ='决策帖';

-- 选项
CREATE TABLE IF NOT EXISTS dv_option (
    id        BIGINT       NOT NULL AUTO_INCREMENT,
    post_id   BIGINT       NOT NULL,
    label     VARCHAR(120) NOT NULL,
    sort_no   INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_post (post_id)
) ENGINE = InnoDB COMMENT ='选项';

-- 投票（一个用户对一个帖只能投一次）
CREATE TABLE IF NOT EXISTS dv_vote (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    post_id    BIGINT   NOT NULL,
    option_id  BIGINT   NOT NULL,
    user_id    BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_post_user (post_id, user_id),
    KEY idx_option (option_id)
) ENGINE = InnoDB COMMENT ='投票记录';

-- 评论 / 过来人建议
CREATE TABLE IF NOT EXISTS dv_comment (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    post_id     BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    option_id   BIGINT       DEFAULT NULL COMMENT '支持哪个选项',
    content     VARCHAR(1000) NOT NULL,
    outcome_tag VARCHAR(16)  DEFAULT NULL COMMENT '给建议的人自己的结果：worth/regret/watching',
    author_type VARCHAR(16)  NOT NULL DEFAULT 'passerby' COMMENT 'experienced=我经历过 passerby=我只是路过',
    status      TINYINT      NOT NULL DEFAULT 1 COMMENT '1=正常 0=隐藏',
    like_count  INT          NOT NULL DEFAULT 0 COMMENT '点赞数，冗余计数',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_post_created (post_id, created_at),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT ='评论建议';

-- 决策回访：帖主事后回填结果，形成「决策—结果」数据资产
CREATE TABLE IF NOT EXISTS dv_follow_up (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    post_id        BIGINT      NOT NULL,
    user_id        BIGINT      NOT NULL,
    chose_option_id BIGINT     DEFAULT NULL COMMENT '最终选了哪个',
    outcome        VARCHAR(16) DEFAULT NULL COMMENT 'worth/regret/watching',
    note           VARCHAR(1000) DEFAULT NULL,
    due_at         DATETIME    DEFAULT NULL COMMENT '计划回访时间',
    answered_at    DATETIME    DEFAULT NULL,
    reminded_at    DATETIME    DEFAULT NULL COMMENT '最近一次订阅消息提醒时间',
    round          INT         NOT NULL DEFAULT 1 COMMENT '第几轮回访，支持 3 个月 / 1 年多次追踪',
    remind_count   INT         NOT NULL DEFAULT 0 COMMENT '已提醒次数，上限 3',
    created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_post_round (post_id, round),
    KEY idx_due (answered_at, due_at)
) ENGINE = InnoDB COMMENT ='决策回访';

-- 一次性订阅消息额度：用户每授权一次 +1，每成功发送一条 -1
CREATE TABLE IF NOT EXISTS dv_subscribe (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    user_id    BIGINT      NOT NULL,
    tmpl_id    VARCHAR(64) NOT NULL COMMENT '模板别名，当前只有 follow-up',
    remain     INT         NOT NULL DEFAULT 0 COMMENT '剩余可发送次数',
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_tmpl (user_id, tmpl_id)
) ENGINE = InnoDB COMMENT ='订阅消息额度';

-- 举报
CREATE TABLE IF NOT EXISTS dv_report (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    target_type VARCHAR(16)  NOT NULL COMMENT 'post/comment',
    target_id   BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    reason      VARCHAR(255) NOT NULL,
    handled     TINYINT      NOT NULL DEFAULT 0,
    action      VARCHAR(16)  DEFAULT NULL COMMENT 'hide=隐藏内容 dismiss=驳回举报',
    handled_at  DATETIME     DEFAULT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_target (target_type, target_id),
    KEY idx_handled_created (handled, created_at)
) ENGINE = InnoDB COMMENT ='举报';

-- ============================================================
-- 增量：方案 / 采纳 / 星星标签 所需表
-- ============================================================

-- 方案：用户为某个决策提供的第三条路
CREATE TABLE IF NOT EXISTS dv_solution (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    post_id      BIGINT       NOT NULL,
    user_id      BIGINT       NOT NULL,
    content      VARCHAR(1000) NOT NULL COMMENT '方案内容',
    adopted      TINYINT      NOT NULL DEFAULT 0 COMMENT '1=被发起者采纳',
    like_count   INT          NOT NULL DEFAULT 0 COMMENT '点赞数，冗余便于排序',
    status       TINYINT      NOT NULL DEFAULT 1 COMMENT '1=正常 0=隐藏',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_post (post_id, adopted),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT ='用户提供的方案';

-- 方案点赞：一个用户对一个方案只能赞一次
CREATE TABLE IF NOT EXISTS dv_solution_like (
    id          BIGINT   NOT NULL AUTO_INCREMENT,
    solution_id BIGINT   NOT NULL,
    user_id     BIGINT   NOT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_solution_user (solution_id, user_id)
) ENGINE = InnoDB COMMENT ='方案点赞';

-- 建议点赞：一人一条一次，重复点赞视为取消
CREATE TABLE IF NOT EXISTS dv_comment_like (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    comment_id BIGINT   NOT NULL,
    user_id    BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_comment_user (comment_id, user_id),
    KEY idx_comment (comment_id)
) ENGINE = InnoDB COMMENT ='建议点赞';

-- 用户星星与系统标签：采纳一次得一颗星，并按场景累计标签
CREATE TABLE IF NOT EXISTS dv_user_credit (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    scene       VARCHAR(64) NOT NULL COMMENT '场景，来自被采纳方案所属帖子',
    stars       INT         NOT NULL DEFAULT 0 COMMENT '该场景累计获采纳次数',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_scene (user_id, scene),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT ='用户场景星星';

-- 追加字段：用户总星星数、需要升级脚本（此处给出 DDL 便于手工执行）
-- ALTER TABLE dv_user ADD COLUMN stars INT NOT NULL DEFAULT 0 COMMENT '获采纳总次数';

-- ============================================================
-- 增量：头像异步送审（mediaCheckAsync）
-- ============================================================

-- 头像送审记录：上传时提交拿 trace_id，微信回调回填结果，违规则重置头像
CREATE TABLE IF NOT EXISTS dv_media_check (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    trace_id    VARCHAR(64)  NOT NULL COMMENT '微信异步审核任务 ID',
    user_id     BIGINT       NOT NULL,
    media_path  VARCHAR(512) NOT NULL COMMENT '送审图片的站内路径',
    suggest     VARCHAR(16)  DEFAULT NULL COMMENT '回调结果 pass/review/risky',
    status      TINYINT      NOT NULL DEFAULT 0 COMMENT '0=待回调 1=通过 2=违规已重置 3=检测失败',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_trace (trace_id),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT ='头像异步送审记录';

-- ============================================================
-- 增量：站内通知（T-07）
-- ============================================================

-- 站内通知：方案被采纳、决策收到建议、举报被处置。
-- 只做站内，不依赖订阅消息额度；target 用于点击跳转。
CREATE TABLE IF NOT EXISTS dv_notice (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL COMMENT '接收者',
    type        VARCHAR(32)  NOT NULL COMMENT 'solution_adopted/comment_reply/report_handled',
    title       VARCHAR(64)  NOT NULL,
    content     VARCHAR(255) DEFAULT NULL,
    target_type VARCHAR(16)  DEFAULT NULL COMMENT 'post/comment',
    target_id   BIGINT       DEFAULT NULL COMMENT '跳转目标：帖子 id 或建议 id',
    post_id     BIGINT       DEFAULT NULL COMMENT '统一跳转入口：所属帖子 id',
    read_at     DATETIME     DEFAULT NULL COMMENT '非空表示已读',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_user_created (user_id, created_at),
    KEY idx_user_read (user_id, read_at)
) ENGINE = InnoDB COMMENT ='站内通知';

-- ============================================================
-- 增量：收藏（T-10）
-- ============================================================

-- 收藏：当前只收藏决策帖，target_type 预留扩展
CREATE TABLE IF NOT EXISTS dv_favorite (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    user_id     BIGINT      NOT NULL,
    target_type VARCHAR(16) NOT NULL DEFAULT 'post',
    target_id   BIGINT      NOT NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_target (user_id, target_type, target_id),
    KEY idx_user_created (user_id, created_at)
) ENGINE = InnoDB COMMENT ='收藏';

-- ============================================================
-- 增量：回访周期可选（T-12）
-- ============================================================

-- ALTER TABLE dv_post ADD COLUMN follow_up_months INT NOT NULL DEFAULT 3 COMMENT '回访周期（月）';
