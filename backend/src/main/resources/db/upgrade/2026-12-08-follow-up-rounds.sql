-- 多轮回访 + 提醒重发（T-13 / T-14）
-- 适用于已执行过旧版 schema.sql 的数据库

ALTER TABLE dv_follow_up
    ADD COLUMN round INT NOT NULL DEFAULT 1 COMMENT '第几轮回访' AFTER answered_at,
    ADD COLUMN remind_count INT NOT NULL DEFAULT 0 COMMENT '已提醒次数，上限 3' AFTER round,
    DROP INDEX uk_post,
    ADD UNIQUE KEY uk_post_round (post_id, round);
