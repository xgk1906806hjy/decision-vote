-- 回访周期可选（T-12）
-- 适用于已执行过旧版 schema.sql 的数据库

ALTER TABLE dv_post
    ADD COLUMN follow_up_months INT NOT NULL DEFAULT 3
        COMMENT '回访周期（月）：1/3/6/12' AFTER status;
