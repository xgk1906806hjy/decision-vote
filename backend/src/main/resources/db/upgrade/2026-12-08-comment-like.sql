-- 建议点赞 + 建议分页（T-08）
-- 适用于已执行过旧版 schema.sql 的数据库

ALTER TABLE dv_comment
    ADD COLUMN like_count INT NOT NULL DEFAULT 0 COMMENT '点赞数，冗余计数' AFTER status;

CREATE TABLE IF NOT EXISTS dv_comment_like (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    comment_id BIGINT   NOT NULL,
    user_id    BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_comment_user (comment_id, user_id),
    KEY idx_comment (comment_id)
) ENGINE = InnoDB COMMENT ='建议点赞';
