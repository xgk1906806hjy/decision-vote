package com.lukou.decision.dto;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 后台「待复核头像」条目（T-20）。微信异步审核返回 review 时头像先放行，
 * 但需要人工看一眼——这里把那条记录连同用户信息一起吐给后台。
 */
@Data
public class MediaReviewVO {

    private Long id;
    private Long userId;
    private String userName;
    /** 送审图片的站内路径，后台直接拼域名预览 */
    private String mediaPath;
    /** 微信给的建议：review / risky */
    private String suggest;
    /** 0=待回调 1=通过 2=违规已重置 3=检测失败 */
    private Integer status;
    private LocalDateTime createdAt;
}
