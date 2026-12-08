package com.lukou.decision.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dv_notice")
public class Notice {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 接收者 */
    private Long userId;
    /** solution_adopted / comment_reply / report_handled */
    private String type;
    private String title;
    private String content;
    /** post / comment */
    private String targetType;
    private Long targetId;
    /** 统一跳转入口：所属帖子 id */
    private Long postId;
    private LocalDateTime readAt;
    private LocalDateTime createdAt;
}
