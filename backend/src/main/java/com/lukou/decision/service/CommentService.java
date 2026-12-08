package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lukou.decision.common.BusinessException;
import com.lukou.decision.dto.CommentReq;
import com.lukou.decision.dto.CommentVO;
import com.lukou.decision.entity.Comment;
import com.lukou.decision.entity.CommentLike;
import com.lukou.decision.entity.Post;
import com.lukou.decision.entity.User;
import com.lukou.decision.mapper.CommentLikeMapper;
import com.lukou.decision.mapper.CommentMapper;
import com.lukou.decision.mapper.PostMapper;
import com.lukou.decision.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Service
@RequiredArgsConstructor
public class CommentService {

    private static final Set<String> TAGS = Set.of("worth", "regret", "watching");
    private static final Set<String> AUTHOR_TYPES = Set.of("experienced", "passerby");

    private final CommentMapper commentMapper;
    private final CommentLikeMapper likeMapper;
    private final PostMapper postMapper;
    private final UserMapper userMapper;
    private final ContentAuditService audit;
    private final NoticeService noticeService;
    private final RateLimitService rateLimit;

    @Transactional
    public CommentVO create(Long postId, CommentReq req, Long userId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(404, "这个话题不存在");
        }
        if (req.getOutcomeTag() != null && !TAGS.contains(req.getOutcomeTag())) {
            throw new BusinessException("结果标签不合法");
        }
        String authorType = req.getAuthorType() == null ? "passerby" : req.getAuthorType();
        if (!AUTHOR_TYPES.contains(authorType)) {
            throw new BusinessException("回答者身份不合法");
        }
        audit.check(req.getContent());

        rateLimit.checkComment(userId);

        Comment c = new Comment();
        c.setPostId(postId);
        c.setUserId(userId);
        c.setOptionId(req.getOptionId());
        c.setContent(req.getContent().trim());
        c.setOutcomeTag(req.getOutcomeTag());
        c.setAuthorType(authorType);
        c.setStatus(1);
        c.setLikeCount(0);
        commentMapper.insert(c);

        noticeService.push(post.getUserId(), userId, NoticeService.TYPE_COMMENT,
                "你的决策收到一条新建议",
                truncate(c.getContent(), 40),
                "comment", c.getId(), postId);

        CommentVO vo = new CommentVO();
        vo.setId(c.getId());
        User u = userMapper.selectById(userId);
        vo.setUserName(u == null ? "路过的旅人" : u.getNickname());
        vo.setAvatar(u == null ? null : u.getAvatar());
        vo.setContent(c.getContent());
        vo.setOutcomeTag(c.getOutcomeTag());
        vo.setAuthorType(c.getAuthorType());
        vo.setCreatedAt(c.getCreatedAt());
        return vo;
    }

    /**
     * 建议点赞：同一用户重复调用视为取消（与方案点赞一致）。
     * 返回 true 表示当前是「已点赞」状态。
     */
    @Transactional
    public boolean like(Long commentId, Long userId) {
        Comment c = commentMapper.selectById(commentId);
        if (c == null || (c.getStatus() != null && c.getStatus() == 0)) {
            throw new BusinessException(404, "这条建议不存在");
        }
        rateLimit.checkLike(userId);

        CommentLike like = new CommentLike();
        like.setCommentId(commentId);
        like.setUserId(userId);
        try {
            likeMapper.insert(like);
            likeMapper.incrementLike(commentId);
            return true;
        } catch (DuplicateKeyException e) {
            likeMapper.delete(new LambdaQueryWrapper<CommentLike>()
                    .eq(CommentLike::getCommentId, commentId)
                    .eq(CommentLike::getUserId, userId));
            likeMapper.decrementLike(commentId);
            return false;
        }
    }

    /**
     * 删除自己的建议。软删（deleted=1），列表查询由 @TableLogic 自动过滤。
     */    @Transactional
    public void delete(Long commentId, Long userId) {
        Comment c = commentMapper.selectById(commentId);
        if (c == null) {
            throw new BusinessException(404, "这条建议不存在或已删除");
        }
        if (!java.util.Objects.equals(c.getUserId(), userId)) {
            throw new BusinessException(403, "只能删除自己提交的建议");
        }
        commentMapper.deleteById(commentId);
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
