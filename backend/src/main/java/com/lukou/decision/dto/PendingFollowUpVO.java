package com.lukou.decision.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class PendingFollowUpVO {
    private Long postId;
    private String title;
    private LocalDateTime dueAt;
    /** 第几轮回访，前端展示「第 2 次回访」 */
    private Integer round;
}
