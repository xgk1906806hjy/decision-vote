package com.lukou.decision.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 接口频控配置。默认按「单用户 + 单动作」小时级滑动窗口限流，
 * 数值取「正常用户碰不到、脚本一刷就撞墙」的量级。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    /** 关闭后所有限流判断直接放行（本地压测 / 排障时可关） */
    private boolean enabled = true;

    /** 发帖：5 次/时 */
    private int postPerHour = 5;

    /** 投票：30 次/时 */
    private int votePerHour = 30;

    /** 发建议：30 次/时 */
    private int commentPerHour = 30;

    /** 提方案：20 次/时 */
    private int solutionPerHour = 20;

    /** 举报：10 次/时 */
    private int reportPerHour = 10;

    /** 点赞 / 收藏等轻操作：120 次/时 */
    private int likePerHour = 120;
}
