package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lukou.decision.common.BusinessException;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.dto.ReportReq;
import com.lukou.decision.dto.ReportVO;
import com.lukou.decision.entity.Comment;
import com.lukou.decision.entity.Post;
import com.lukou.decision.entity.Report;
import com.lukou.decision.mapper.CommentMapper;
import com.lukou.decision.mapper.PostMapper;
import com.lukou.decision.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 举报。UGC 产品的内容安全兜底：先由用户发现，落库后人工处理。
 * 处理入口在后台，当前只负责收单与去重。
 */
@Service
@RequiredArgsConstructor
public class ReportService {

    private static final Set<String> TYPES = Set.of("post", "comment");

    private final ReportMapper reportMapper;
    private final PostMapper postMapper;
    private final CommentMapper commentMapper;
    private final ContentAuditService audit;
    private final RateLimitService rateLimit;

    @Transactional
    public void create(ReportReq req, Long userId) {
        String type = req.getTargetType() == null ? "" : req.getTargetType().trim().toLowerCase();
        if (!TYPES.contains(type)) {
            throw new BusinessException(400, "不支持的举报类型");
        }

        Long ownerId = resolveOwner(type, req.getTargetId());
        if (Objects.equals(ownerId, userId)) {
            throw new BusinessException(400, "不能举报自己发布的内容");
        }
        audit.check(req.getReason());

        // 同一个人对同一个内容只记一次，避免刷量干扰处理排序
        Long dup = reportMapper.selectCount(new LambdaQueryWrapper<Report>()
                .eq(Report::getTargetType, type)
                .eq(Report::getTargetId, req.getTargetId())
                .eq(Report::getUserId, userId));
        if (dup != null && dup > 0) {
            throw new BusinessException(400, "你已经举报过了，我们会尽快处理");
        }

        Report report = new Report();
        report.setTargetType(type);
        report.setTargetId(req.getTargetId());
        report.setUserId(userId);
        report.setReason(req.getReason().trim());
        report.setHandled(0);
        rateLimit.checkReport(userId);

        reportMapper.insert(report);
    }

    /**
     * 我提交过的举报。用户需要看到处置结果，否则举报在提交那一刻就断掉了。
     */
    public PageResult<ReportVO> mine(Long userId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Page<Report> p = reportMapper.selectPage(new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<Report>()
                        .eq(Report::getUserId, userId)
                        .orderByDesc(Report::getCreatedAt));
        List<Report> records = p.getRecords();
        if (records.isEmpty()) {
            return new PageResult<>(List.of(), p.getTotal(), safePage, safeSize, false);
        }

        Set<Long> postIds = records.stream()
                .filter(r -> "post".equals(r.getTargetType()))
                .map(Report::getTargetId).collect(Collectors.toSet());
        Map<Long, Post> posts = postIds.isEmpty() ? Map.of()
                : postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, x -> x, (a, b) -> a));

        Set<Long> commentIds = records.stream()
                .filter(r -> "comment".equals(r.getTargetType()))
                .map(Report::getTargetId).collect(Collectors.toSet());
        Map<Long, Comment> comments = commentIds.isEmpty() ? Map.of()
                : commentMapper.selectBatchIds(commentIds).stream()
                .collect(Collectors.toMap(Comment::getId, x -> x, (a, b) -> a));

        List<ReportVO> list = new ArrayList<>();
        for (Report r : records) {
            ReportVO vo = new ReportVO();
            vo.setId(r.getId());
            vo.setTargetType(r.getTargetType());
            vo.setTargetId(r.getTargetId());
            vo.setReason(r.getReason());
            vo.setHandled(r.getHandled());
            vo.setAction(r.getAction());
            vo.setHandledAt(r.getHandledAt());
            vo.setCreatedAt(r.getCreatedAt());
            if ("post".equals(r.getTargetType())) {
                Post post = posts.get(r.getTargetId());
                if (post == null) {
                    vo.setTargetTitle("内容已删除");
                    vo.setTargetStatus("已删除");
                } else {
                    vo.setPostId(post.getId());
                    vo.setTargetTitle(post.getTitle());
                    vo.setTargetStatus(post.getStatus());
                }
            } else {
                Comment c = comments.get(r.getTargetId());
                if (c == null) {
                    vo.setTargetTitle("建议已删除");
                    vo.setTargetStatus("已删除");
                } else {
                    vo.setPostId(c.getPostId());
                    vo.setTargetTitle("建议 #" + c.getId());
                    vo.setTargetStatus(Objects.equals(c.getStatus(), 1) ? "正常" : "已隐藏");
                }
            }
            list.add(vo);
        }
        return new PageResult<>(list, p.getTotal(), safePage, safeSize,
                (long) safePage * safeSize < p.getTotal());
    }

    /** 返回被举报内容的作者，用于「不能举报自己」的校验 */
    private Long resolveOwner(String type, Long targetId) {
        if ("post".equals(type)) {
            Post post = postMapper.selectById(targetId);
            if (post == null) {
                throw new BusinessException(404, "被举报的决策不存在");
            }
            return post.getUserId();
        }
        Comment comment = commentMapper.selectById(targetId);
        if (comment == null) {
            throw new BusinessException(404, "被举报的建议不存在");
        }
        return comment.getUserId();
    }
}
