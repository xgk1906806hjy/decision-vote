package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.dto.CaseStatsVO;
import com.lukou.decision.dto.CaseVO;
import com.lukou.decision.dto.SceneStatVO;
import com.lukou.decision.entity.FollowUp;
import com.lukou.decision.entity.Option;
import com.lukou.decision.entity.Post;
import com.lukou.decision.entity.Vote;
import com.lukou.decision.mapper.CommentMapper;
import com.lukou.decision.mapper.FollowUpMapper;
import com.lukou.decision.mapper.OptionMapper;
import com.lukou.decision.mapper.PostMapper;
import com.lukou.decision.mapper.VoteMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CaseService {

    private static final Map<String, String> OUTCOME_LABEL = Map.of(
            "worth", "值得", "regret", "后悔", "watching", "观察中");

    private final FollowUpMapper followUpMapper;
    private final PostMapper postMapper;
    private final OptionMapper optionMapper;
    private final VoteMapper voteMapper;
    private final CommentMapper commentMapper;
    private final ExperienceService experienceService;

    /**
     * 案例库：已回访（有结局）的决策，按场景、关键词、结局筛选。
     * outcome 取 worth / regret / watching / unknown（unknown 表示结局未填），空表示不限。
     */
    public PageResult<CaseVO> list(int page, int size, String scene, String keyword, String outcome) {
        List<FollowUp> answered = latestAnswered();
        if (answered.isEmpty()) {
            return new PageResult<>(List.of(), 0, page, size, false);
        }

        List<Long> postIds = answered.stream().map(FollowUp::getPostId).collect(Collectors.toList());
        Map<Long, Post> postMap = postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, p -> p, (a, b) -> a));

        List<CaseVO> all = new ArrayList<>();
        for (FollowUp fu : answered) {
            Post post = postMap.get(fu.getPostId());
            if (post == null || post.getDeleted() != null && post.getDeleted() == 1) {
                continue;
            }
            if (scene != null && !scene.isBlank()
                    && !SceneService.tags(post.getScene()).contains(scene.trim())) {
                continue;
            }
            if (keyword != null && !keyword.isBlank()
                    && !post.getTitle().contains(keyword) && !post.getContent().contains(keyword)) {
                continue;
            }
            if (!matchOutcome(fu, outcome)) {
                continue;
            }
            all.add(toCase(post, fu, 0));
        }

        int from = Math.min((page - 1) * size, all.size());
        int to = Math.min(from + size, all.size());
        return new PageResult<>(all.subList(from, to), all.size(), page, size, to < all.size());
    }

    /**
     * 每帖只取最新一轮已答的回访记录。多轮追踪后同一帖会有多行（round 1/2/3），
     * 不去重会让案例库出现重复卡片、统计口径翻倍。
     */
    private List<FollowUp> latestAnswered() {
        List<FollowUp> all = followUpMapper.selectList(new LambdaQueryWrapper<FollowUp>()
                .isNotNull(FollowUp::getAnsweredAt)
                .orderByDesc(FollowUp::getAnsweredAt));
        Map<Long, FollowUp> byPost = new LinkedHashMap<>();
        for (FollowUp fu : all) {
            FollowUp prev = byPost.get(fu.getPostId());
            if (prev == null || FollowUpService.roundOf(fu) > FollowUpService.roundOf(prev)) {
                byPost.put(fu.getPostId(), fu);
            }
        }
        List<FollowUp> result = new ArrayList<>(byPost.values());
        // 取到最大轮后顺序会乱，按回访时间重新倒序，保证案例库「最近有结果」的排前面
        result.sort(Comparator.comparing(FollowUp::getAnsweredAt).reversed());
        return result;
    }

    /**
     * 结局匹配：outcome 为空表示不限；unknown 专指「已回访但没选结局」。
     */
    private boolean matchOutcome(FollowUp fu, String outcome) {
        if (outcome == null || outcome.isBlank()) {
            return true;
        }
        String actual = fu.getOutcome();
        boolean blank = actual == null || actual.isBlank();
        if ("unknown".equals(outcome.trim())) {
            return blank;
        }
        return !blank && outcome.trim().equals(actual);
    }

    /**
     * 相似决策推荐：同场景的案例优先，其次作者本人亲历过该场景的（更可信），
     * 最后按标题关键词重合度。
     *
     * <p>T-15：经历档案从「个人主页的装饰」变成排序因子——一个真在职场里做过选择的人
     * 写下的结局，比只凭观察写的人更值得参考，所以给 +25 的权重。</p>
     */
    public List<CaseVO> similar(String scene, String keyword, int limit) {
        PageResult<CaseVO> base = list(1, 200, scene, null, null);
        List<CaseVO> cases = new ArrayList<>(base.getList());

        // 一次查出这批作者的亲历场景，避免逐条查库
        Map<Long, Set<String>> authorScenes = experienceService.scenesOf(
                cases.stream().map(CaseVO::getAuthorId).filter(Objects::nonNull)
                        .collect(Collectors.toSet()));

        for (CaseVO c : cases) {
            int score = (scene != null && SceneService.tags(c.getScene()).contains(scene.trim())) ? 60 : 0;
            if (keyword != null && !keyword.isBlank() && c.getTitle() != null) {
                int hit = 0;
                for (char ch : keyword.toCharArray()) {
                    if (c.getTitle().indexOf(ch) >= 0) {
                        hit++;
                    }
                }
                score += Math.min(hit * 5, 40);
            }
            Set<String> own = authorScenes.get(c.getAuthorId());
            if (own != null && !Collections.disjoint(own, SceneService.tags(c.getScene()))) {
                c.setAuthorExperienced(true);
                score += 25;
            }
            c.setSimilarity(score);
        }
        return cases.stream()
                .sorted(Comparator.comparingInt(CaseVO::getSimilarity).reversed()
                        .thenComparing(CaseVO::getAnsweredAt,
                                Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .collect(Collectors.toList());
    }

    /**
     * 案例库聚合统计：当前场景（或全部）的结局分布 + 各场景案例量。
     * 只统计已回访且未删除的决策；outcome 为空的记录计入 total，不计入三类比例。
     */
    public CaseStatsVO stats(String scene) {
        List<FollowUp> answered = latestAnswered();
        CaseStatsVO result = new CaseStatsVO();
        result.setScenes(List.of());
        if (answered.isEmpty()) {
            return result;
        }

        List<Long> postIds = answered.stream().map(FollowUp::getPostId).collect(Collectors.toList());
        Map<Long, Post> postMap = postMapper.selectBatchIds(postIds).stream()
                .collect(Collectors.toMap(Post::getId, p -> p, (a, b) -> a));

        int total = 0, worth = 0, regret = 0, watching = 0, unknown = 0;
        Map<String, SceneStatVO> sceneMap = new LinkedHashMap<>();
        for (FollowUp fu : answered) {
            Post post = postMap.get(fu.getPostId());
            if (post == null || post.getDeleted() != null && post.getDeleted() == 1) {
                continue;
            }
            // 多标签：每个标签各计一次场景分布；全局统计按「命中任一标签」过滤
            List<String> postTags = SceneService.tags(post.getScene());
            if (postTags.isEmpty()) {
                postTags = List.of("其他");
            }
            String outcome = fu.getOutcome() == null ? "" : fu.getOutcome();
            for (String key : postTags) {
                SceneStatVO s = sceneMap.computeIfAbsent(key, k -> {
                    SceneStatVO vo = new SceneStatVO();
                    vo.setScene(k);
                    return vo;
                });
                s.setTotal(s.getTotal() + 1);
                switch (outcome) {
                    case "worth" -> { s.setWorth(s.getWorth() + 1); }
                    case "regret" -> { s.setRegret(s.getRegret() + 1); }
                    case "watching" -> { s.setWatching(s.getWatching() + 1); }
                    default -> { }
                }
            }

            if (scene == null || scene.isBlank() || postTags.contains(scene.trim())) {
                total++;
                switch (outcome) {
                    case "worth" -> worth++;
                    case "regret" -> regret++;
                    case "watching" -> watching++;
                    default -> unknown++;
                }
            }
        }

        result.setTotal(total);
        result.setWorth(worth);
        result.setRegret(regret);
        result.setWatching(watching);
        result.setUnknown(unknown);
        int known = worth + regret + watching;
        result.setWorthRate(percent(worth, known));
        result.setRegretRate(percent(regret, known));
        result.setWatchingRate(percent(watching, known));

        for (SceneStatVO s : sceneMap.values()) {
            int sceneKnown = s.getWorth() + s.getRegret() + s.getWatching();
            s.setWorthRate(percent(s.getWorth(), sceneKnown));
            s.setRegretRate(percent(s.getRegret(), sceneKnown));
        }
        List<SceneStatVO> scenes = sceneMap.values().stream()
                .sorted(Comparator.comparingInt(SceneStatVO::getTotal).reversed())
                .limit(6)
                .collect(Collectors.toList());
        result.setScenes(scenes);
        return result;
    }

    private int percent(int part, int total) {
        return total == 0 ? 0 : Math.round(part * 100f / total);
    }

    private CaseVO toCase(Post post, FollowUp fu, int similarity) {
        CaseVO vo = new CaseVO();
        vo.setPostId(post.getId());
        vo.setTitle(post.getTitle());
        vo.setContent(post.getContent());
        vo.setScene(post.getScene());
        vo.setOutcome(fu.getOutcome());
        vo.setOutcomeLabel(OUTCOME_LABEL.getOrDefault(fu.getOutcome(), "已有结局"));
        vo.setOutcomeNote(fu.getNote());
        vo.setAnsweredAt(fu.getAnsweredAt());
        vo.setSimilarity(similarity);
        vo.setAuthorId(post.getUserId());

        if (fu.getChoseOptionId() != null) {
            Option chosen = optionMapper.selectById(fu.getChoseOptionId());
            vo.setChosenLabel(chosen == null ? null : chosen.getLabel());
        }

        List<Vote> votes = voteMapper.selectList(new LambdaQueryWrapper<Vote>()
                .eq(Vote::getPostId, post.getId()));
        vo.setVoteCount(votes.size());

        Long comments = commentMapper.selectCount(new LambdaQueryWrapper<com.lukou.decision.entity.Comment>()
                .eq(com.lukou.decision.entity.Comment::getPostId, post.getId()));
        vo.setCommentCount(comments == null ? 0 : comments.intValue());
        return vo;
    }
}
