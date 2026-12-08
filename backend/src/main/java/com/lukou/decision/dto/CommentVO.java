package com.lukou.decision.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CommentVO {

    private Long id;
    private String userName;
    private String avatar;
    private String content;
    private String outcomeTag;
    private String authorType;
    private String optionLabel;
    private Integer likeCount;
    private Boolean liked;
    private LocalDateTime createdAt;
    /** 是否为当前查看者自己发的，前端据此显示删除入口 */
    private Boolean mine;
    /** 该建议者在本文场景上有经历档案（T-15），前端显示「亲历此场景」标识 */
    private Boolean experienced;
}
