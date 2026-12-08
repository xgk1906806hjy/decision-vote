package com.lukou.decision.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
public class PostDetailVO extends PostCardVO {

    private String content;
    private boolean author;
    private List<CommentVO> comments;
    /** 首屏只带前 20 条，是否还有更多 */
    private boolean commentsHasMore;
    /** 当前查看者是否收藏了这条决策 */
    private boolean favorited;
    /**
     * 帖主最终选择（回访结果），没有填过则为 null
     */
    private Long chosenOptionId;
    private String outcome;
    private String outcomeNote;
    private String outcomeSlot;
    /** 当前展示的是第几轮回访结果（多轮追踪，1 表示首次回访） */
    private Integer followUpRound;
    /** 是否还有下一轮待回访（帖主可继续更新近况） */
    private boolean followUpOpen;
}
