package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.dto.NoticeVO;
import com.lukou.decision.entity.Notice;
import com.lukou.decision.mapper.NoticeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 站内通知。触发点很少（采纳、收建议、举报处置），因此不做消息队列，
 * 直接同步插入；失败不阻断主流程，由调用方决定是否吞掉异常。
 */
@Service
@RequiredArgsConstructor
public class NoticeService {

    public static final String TYPE_ADOPTED = "solution_adopted";
    public static final String TYPE_COMMENT = "comment_reply";
    public static final String TYPE_REPORT = "report_handled";

    private final NoticeMapper noticeMapper;

    /**
     * 写一条通知。接收者为空或就是操作者本人时直接跳过——给自己发通知没有意义。
     */
    public void push(Long toUserId, Long actorId, String type, String title, String content,
                     String targetType, Long targetId, Long postId) {
        if (toUserId == null || Objects.equals(toUserId, actorId)) {
            return;
        }
        Notice n = new Notice();
        n.setUserId(toUserId);
        n.setType(type);
        n.setTitle(title);
        n.setContent(content);
        n.setTargetType(targetType);
        n.setTargetId(targetId);
        n.setPostId(postId);
        noticeMapper.insert(n);
    }

    public PageResult<NoticeVO> page(Long userId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Page<Notice> p = noticeMapper.selectPage(new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<Notice>()
                        .eq(Notice::getUserId, userId)
                        .orderByDesc(Notice::getCreatedAt));
        List<NoticeVO> list = p.getRecords().stream().map(n -> {
            NoticeVO vo = new NoticeVO();
            vo.setId(n.getId());
            vo.setType(n.getType());
            vo.setTitle(n.getTitle());
            vo.setContent(n.getContent());
            vo.setTargetType(n.getTargetType());
            vo.setTargetId(n.getTargetId());
            vo.setPostId(n.getPostId());
            vo.setRead(n.getReadAt() != null);
            vo.setCreatedAt(n.getCreatedAt());
            return vo;
        }).collect(Collectors.toList());
        return new PageResult<>(list, p.getTotal(), safePage, safeSize,
                (long) safePage * safeSize < p.getTotal());
    }

    public long unreadCount(Long userId) {
        Long count = noticeMapper.selectCount(new LambdaQueryWrapper<Notice>()
                .eq(Notice::getUserId, userId)
                .isNull(Notice::getReadAt));
        return count == null ? 0 : count;
    }

    /** 标记已读：传 ids 只标这些，不传则全部已读 */
    public int markRead(Long userId, List<Long> ids) {
        UpdateWrapper<Notice> uw = new UpdateWrapper<Notice>()
                .eq("user_id", userId)
                .isNull("read_at")
                .set("read_at", LocalDateTime.now());
        if (ids != null && !ids.isEmpty()) {
            uw.in("id", ids);
        }
        return noticeMapper.update(null, uw);
    }
}
