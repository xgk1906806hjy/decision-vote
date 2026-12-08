-- 收藏（T-10）
-- 适用于已执行过旧版 schema.sql 的数据库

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
