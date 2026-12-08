-- 站内通知（T-07）
-- 适用于已执行过旧版 schema.sql 的数据库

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
