package com.lukou.decision.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dv_follow_up")
public class FollowUp {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long postId;
    private Long userId;
    private Long choseOptionId;
    private String outcome;
    private String note;
    private LocalDateTime dueAt;
    private LocalDateTime answeredAt;
    /**
     * 第几轮回访，从 1 开始。一条帖子可以有「3 个月 / 6 个月 / 1 年」多轮追踪，
     * 每轮一行，唯一键 (post_id, round)。
     */
    private Integer round;
    /** 最近一次订阅消息提醒时间，为空表示还没催过 */
    private LocalDateTime remindedAt;
    /** 已提醒次数，上限 3 次（间隔 2 天），防止用户忽略后被反复打扰 */
    private Integer remindCount;
    private LocalDateTime createdAt;
}
