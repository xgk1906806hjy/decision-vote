package com.lukou.decision.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class NoticeVO {

    private Long id;
    private String type;
    private String title;
    private String content;
    private String targetType;
    private Long targetId;
    private Long postId;
    private boolean read;
    private LocalDateTime createdAt;
}
