package com.lukou.decision.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dv_comment")
public class Comment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long postId;
    private Long userId;
    private Long optionId;
    private String content;
    private String outcomeTag;
    private String authorType;
    private Integer status;
    /** 点赞数，冗余计数，由 dv_comment_like 增减维护 */
    private Integer likeCount;
    private LocalDateTime createdAt;

    @TableLogic
    private Integer deleted;
}
