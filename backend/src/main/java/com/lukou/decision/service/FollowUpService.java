package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lukou.decision.common.BusinessException;
import com.lukou.decision.dto.FollowUpReq;
import com.lukou.decision.dto.PendingFollowUpVO;
import com.lukou.decision.entity.FollowUp;
import com.lukou.decision.entity.Post;
import com.lukou.decision.mapper.FollowUpMapper;
import com.lukou.decision.mapper.PostMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 回访计划：帖主在决策到期后回来填「最终选了什么 + 后不后悔」。
 *
 * <p>多轮追踪（T-13）：一条帖子最多追 {@link #MAX_ROUND} 轮，每轮一行
 * {@code dv_follow_up}，唯一键 {@code (post_id, round)}。答完一轮后自动排下一轮待答记录，
 * 到期由 {@link FollowUpReminderService} 催办；用户主动提前更新近况时，直接写进当前
 * 待答的那一轮，不会无限开新轮。</p>
 */
@Service
@RequiredArgsConstructor
public class FollowUpService {

    private static final Set<String> TAGS = Set.of("worth", "regret", "watching");
    /** 一条帖子最多追 3 轮，再多就是打扰了 */
    public static final int MAX_ROUND = 3;
    private static final int DEFAULT_MONTHS = 3;

    private final FollowUpMapper followUpMapper;
    private final PostMapper postMapper;

    /**
     * 提交回访结果。写入「当前待答的那一轮」；当前轮已答过则视为再次更新近况，
     * 在未达上限时新开一轮。
     */
    @Transactional
    public void submit(Long postId, FollowUpReq req, Long userId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(404, "这个话题不存在");
        }
        if (!Objects.equals(post.getUserId(), userId)) {
            throw new BusinessException(403, "只有发起人可以填写结果");
        }
        if (req.getOutcome() != null && !TAGS.contains(req.getOutcome())) {
            throw new BusinessException("结果标签不合法");
        }

        FollowUp cur = latest(postId);
        int round;
        if (cur == null) {
            round = 1;
            FollowUp fu = new FollowUp();
            fu.setPostId(postId);
            fu.setUserId(userId);
            fu.setRound(round);
            applyAnswer(fu, req);
            followUpMapper.insert(fu);
        } else if (cur.getAnsweredAt() == null) {
            // 到期未答 / 已排好待答的那一轮：直接写答案
            round = roundOf(cur);
            applyAnswer(cur, req);
            followUpMapper.updateById(cur);
        } else if (roundOf(cur) < MAX_ROUND) {
            // 本轮已答过，用户又回来更新近况：新开一轮，新答案记在最新轮
            round = roundOf(cur) + 1;
            FollowUp fu = new FollowUp();
            fu.setPostId(postId);
            fu.setUserId(userId);
            fu.setRound(round);
            applyAnswer(fu, req);
            followUpMapper.insert(fu);
        } else {
            // 已追满 3 轮：只更新最后一轮，不再扩张
            round = roundOf(cur);
            applyAnswer(cur, req);
            followUpMapper.updateById(cur);
        }

        scheduleNextRound(post, userId, round);
    }

    /**
     * 到期且还没填回访的帖子，用于「我的」页提醒。
     */
    public List<PendingFollowUpVO> pending(Long userId) {
        List<FollowUp> list = followUpMapper.selectList(new LambdaQueryWrapper<FollowUp>()
                .eq(FollowUp::getUserId, userId)
                .isNull(FollowUp::getAnsweredAt)
                .isNotNull(FollowUp::getDueAt)
                .le(FollowUp::getDueAt, LocalDateTime.now())
                .orderByAsc(FollowUp::getDueAt)
                .last("limit 20"));
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> postIds = list.stream().map(FollowUp::getPostId).collect(Collectors.toList());
        Map<Long, String> titleMap = postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, Post::getTitle, (a, b) -> a));

        List<PendingFollowUpVO> result = new ArrayList<>();
        for (FollowUp f : list) {
            PendingFollowUpVO vo = new PendingFollowUpVO();
            vo.setPostId(f.getPostId());
            vo.setTitle(titleMap.getOrDefault(f.getPostId(), "已删除的话题"));
            vo.setDueAt(f.getDueAt());
            vo.setRound(roundOf(f));
            result.add(vo);
        }
        return result;
    }

    /**
     * 取一条帖子最新一轮的回访记录（round 最大）。
     * 详情页、案例库都要用它，否则多轮记录会让同一帖重复出现或展示成旧结局。
     */
    public FollowUp latest(Long postId) {
        return followUpMapper.selectOne(new LambdaQueryWrapper<FollowUp>()
                .eq(FollowUp::getPostId, postId)
                .orderByDesc(FollowUp::getRound)
                .last("limit 1"));
    }

    /** 兼容历史数据：round 为空时按第 1 轮处理 */
    public static int roundOf(FollowUp fu) {
        return fu == null || fu.getRound() == null || fu.getRound() < 1 ? 1 : fu.getRound();
    }

    /**
     * 答完一轮后安排下一轮待答记录。已达上限或下一轮已存在时跳过，
     * 避免同一帖出现多条待答（唯一键也会挡住）。
     */
    private void scheduleNextRound(Post post, Long userId, int answeredRound) {
        if (answeredRound >= MAX_ROUND) {
            return;
        }
        int nextRound = answeredRound + 1;
        Long exists = followUpMapper.selectCount(new LambdaQueryWrapper<FollowUp>()
                .eq(FollowUp::getPostId, post.getId())
                .eq(FollowUp::getRound, nextRound));
        if (exists != null && exists > 0) {
            return;
        }
        int months = post.getFollowUpMonths() == null || post.getFollowUpMonths() < 1
                ? DEFAULT_MONTHS : post.getFollowUpMonths();
        FollowUp next = new FollowUp();
        next.setPostId(post.getId());
        next.setUserId(userId);
        next.setRound(nextRound);
        next.setDueAt(LocalDateTime.now().plusMonths(months));
        followUpMapper.insert(next);
    }

    private void applyAnswer(FollowUp fu, FollowUpReq req) {
        fu.setChoseOptionId(req.getChoseOptionId());
        fu.setOutcome(req.getOutcome());
        fu.setNote(req.getNote());
        fu.setAnsweredAt(LocalDateTime.now());
    }
}
