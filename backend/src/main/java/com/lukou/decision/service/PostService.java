package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lukou.decision.common.BusinessException;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.dto.*;
import com.lukou.decision.entity.*;
import com.lukou.decision.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PostService {

    /** 回访周期可选项（月） */
    private static final Set<Integer> FOLLOW_UP_MONTHS = Set.of(1, 3, 6, 12);

    private final PostMapper postMapper;
    private final OptionMapper optionMapper;
    private final VoteMapper voteMapper;
    private final CommentMapper commentMapper;
    private final UserMapper userMapper;
    private final FollowUpMapper followUpMapper;
    private final CommentLikeMapper commentLikeMapper;
    private final ContentAuditService audit;
    private final SceneService sceneService;
    private final ExperienceService experienceService;
    private final RateLimitService rateLimit;

    @Transactional
    public Long create(CreatePostReq req, Long userId) {
        List<String> options = req.getOptions() == null ? List.of() : req.getOptions();
        List<String> clean = options.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.toList());
        if (clean.size() < 2) {
            throw new BusinessException("至少要有两个不同的选项");
        }
        if (clean.size() > 6) {
            throw new BusinessException("选项最多 6 个");
        }
        if (clean.stream().anyMatch(s -> s.length() > 40)) {
            throw new BusinessException("单个选项最多 40 字");
        }
        // 场景标签：支持多选（1–3 个），存逗号分隔；旧客户端单 scene 字段兼容
        List<String> rawTags = req.getScenes();
        if (rawTags == null || rawTags.isEmpty()) {
            rawTags = req.getScene() == null || req.getScene().isBlank()
                    ? List.of() : List.of(req.getScene());
        }
        List<String> tags = rawTags.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.toList());
        if (tags.isEmpty()) {
            throw new BusinessException("请选择所属场景");
        }
        if (tags.size() > 3) {
            throw new BusinessException("场景标签最多选 3 个");
        }
        tags.forEach(sceneService::normalize);
        tags.forEach(audit::check);
        String scene = String.join(",", tags);
        audit.check(req.getTitle());
        audit.check(req.getContent());
        clean.forEach(audit::check);

        // 回访周期只允许四档，其余按默认 3 个月处理，避免脏参数写进计划
        int followUpMonths = 3;
        if (req.getFollowUpMonths() != null && FOLLOW_UP_MONTHS.contains(req.getFollowUpMonths())) {
            followUpMonths = req.getFollowUpMonths();
        }

        // 频控放在全部校验之后：参数不合法不该消耗额度（T-16）
        rateLimit.checkPost(userId);

        Post post = new Post();
        post.setUserId(userId);
        post.setTitle(req.getTitle().trim());
        post.setContent(req.getContent().trim());
        post.setScene(scene);
        post.setAnonymous(req.getAnonymous() == null ? 0 : req.getAnonymous());
        post.setStatus("open");
        post.setFollowUpMonths(followUpMonths);
        post.setViewCount(0);
        if (req.getDeadlineHours() != null && req.getDeadlineHours() > 0) {
            post.setDeadline(LocalDateTime.now().plusHours(req.getDeadlineHours()));
        }
        postMapper.insert(post);

        int sort = 0;
        for (String label : clean) {
            Option o = new Option();
            o.setPostId(post.getId());
            o.setLabel(label);
            o.setSortNo(sort++);
            optionMapper.insert(o);
        }

        // 建第 1 轮回访计划：按用户选的周期提醒帖主回来填结果
        FollowUp fu = new FollowUp();
        fu.setPostId(post.getId());
        fu.setUserId(userId);
        fu.setRound(1);
        fu.setDueAt(LocalDateTime.now().plusMonths(followUpMonths));
        followUpMapper.insert(fu);

        return post.getId();
    }

    /**
     * 信息流。sort=latest（默认）按时间倒序；sort=hot 按「票数×3 + 建议数×2 + 新鲜度」加权。
     *
     * 热度用内存排序而不是 SQL：候选窗口固定 300 条，量级小；
     * 换成 SQL 需要两个相关子查询，索引不友好，收益不抵复杂度。
     */
    public PageResult<PostCardVO> feed(int page, int size, String scene, Long userId, String sort) {
        if ("hot".equalsIgnoreCase(sort)) {
            return hotFeed(page, size, scene, userId);
        }
        LambdaQueryWrapper<Post> qw = new LambdaQueryWrapper<>();
        if (scene != null && !scene.isBlank()) {
            // 多标签逗号分隔，命中其中任一即算
            qw.apply("FIND_IN_SET({0}, scene)", scene.trim());
        }
        qw.orderByDesc(Post::getCreatedAt);

        Page<Post> p = postMapper.selectPage(new Page<>(page, size), qw);
        List<PostCardVO> cards = buildCards(p.getRecords(), userId);
        return new PageResult<>(cards, p.getTotal(), page, size, page * size < p.getTotal());
    }

    /** 热度流：取最近 300 条候选，算分后内存分页 */
    private PageResult<PostCardVO> hotFeed(int page, int size, String scene, Long userId) {
        LambdaQueryWrapper<Post> qw = new LambdaQueryWrapper<>();
        if (scene != null && !scene.isBlank()) {
            qw.apply("FIND_IN_SET({0}, scene)", scene.trim());
        }
        qw.orderByDesc(Post::getCreatedAt).last("limit 300");

        List<PostCardVO> cards = buildCards(postMapper.selectList(qw), userId);
        LocalDateTime now = LocalDateTime.now();
        cards.sort(Comparator.comparingInt((PostCardVO c) -> {
            int score = c.getTotalVoteCount() * 3 + c.getCommentCount() * 2;
            if (c.getCreatedAt() != null) {
                long hours = java.time.Duration.between(c.getCreatedAt(), now).toHours();
                // 三天内线性衰减：刚发的加 72 分，三天后归零
                score += (int) Math.max(0, 72 - hours);
            }
            return score;
        }).reversed());

        int from = Math.min((page - 1) * size, cards.size());
        int to = Math.min(from + size, cards.size());
        return new PageResult<>(cards.subList(from, to), cards.size(), page, size, to < cards.size());
    }

    /**
     * 删除自己发起的决策。软删（deleted=1），保留投票与方案记录，
     * 避免破坏他人的参与记录；信息流、详情、案例统计都会自动过滤。
     */
    @Transactional
    public void delete(Long postId, Long userId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(404, "这个话题不存在或已删除");
        }
        if (!Objects.equals(post.getUserId(), userId)) {
            throw new BusinessException(403, "只能删除自己发起的决策");
        }
        postMapper.deleteById(postId);
    }

    public PostDetailVO detail(Long postId, Long userId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(404, "这个话题不存在或已删除");
        }
        postMapper.update(null, new UpdateWrapper<Post>()
                .eq("id", postId)
                .setSql("view_count = view_count + 1"));

        PostCardVO card = buildCards(List.of(post), userId).get(0);
        PostDetailVO vo = new PostDetailVO();
        copy(card, vo);
        vo.setContent(post.getContent());
        vo.setAuthor(Objects.equals(post.getUserId(), userId));

        // 评论：首屏只带前 20 条，其余由 /posts/{id}/comments 分页拉取
        // 排序与分页接口共用一条 SQL：本场景有亲历经历的建议者置顶（T-15）
        List<Comment> comments = commentMapper.pageByPostWithExperience(
                postId, sceneOf(post), 0, 20);
        vo.setComments(buildComments(comments, userId, sceneOf(post)));
        vo.setCommentsHasMore(vo.getCommentCount() > comments.size());

        // 回访结果：多轮追踪下展示「最新一轮已答」的结果，未答的下一轮只标记为可继续更新
        List<FollowUp> followUps = followUpMapper.selectList(new LambdaQueryWrapper<FollowUp>()
                .eq(FollowUp::getPostId, postId)
                .orderByDesc(FollowUp::getRound));
        FollowUp answered = null;
        boolean hasPendingRound = false;
        for (FollowUp f : followUps) {
            if (f.getAnsweredAt() != null && answered == null) {
                answered = f;
            } else if (f.getAnsweredAt() == null) {
                hasPendingRound = true;
            }
        }
        if (answered != null) {
            int round = FollowUpService.roundOf(answered);
            vo.setChosenOptionId(answered.getChoseOptionId());
            vo.setOutcome(answered.getOutcome());
            vo.setOutcomeNote(answered.getNote());
            vo.setOutcomeSlot(round <= 1 ? "已回访" : "第 " + round + " 次回访");
            vo.setFollowUpRound(round);
        }
        vo.setFollowUpOpen(hasPendingRound || FollowUpService.roundOf(answered) < FollowUpService.MAX_ROUND);
        return vo;
    }

    public PageResult<PostCardVO> myPosts(Long userId, int page, int size) {
        LambdaQueryWrapper<Post> qw = new LambdaQueryWrapper<Post>()
                .eq(Post::getUserId, userId)
                .orderByDesc(Post::getCreatedAt);
        Page<Post> p = postMapper.selectPage(new Page<>(page, size), qw);
        return new PageResult<>(buildCards(p.getRecords(), userId), p.getTotal(), page, size,
                page * size < p.getTotal());
    }

    public PageResult<PostCardVO> myVoted(Long userId, int page, int size) {
        Page<Vote> vp = voteMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<Vote>().eq(Vote::getUserId, userId).orderByDesc(Vote::getCreatedAt));
        List<Long> postIds = vp.getRecords().stream().map(Vote::getPostId).collect(Collectors.toList());
        if (postIds.isEmpty()) {
            return new PageResult<>(List.of(), vp.getTotal(), page, size, false);
        }
        List<Post> posts = postMapper.selectBatchIds(postIds);
        Map<Long, Post> order = posts.stream().collect(Collectors.toMap(Post::getId, p -> p));
        List<Post> sorted = postIds.stream().map(order::get).filter(Objects::nonNull)
                .collect(Collectors.toList());
        return new PageResult<>(buildCards(sorted, userId), vp.getTotal(), page, size,
                page * size < vp.getTotal());
    }

    // ---------------- 内部组装 ----------------

    /** 批量组装卡片：选项、票数、盲投判定、评论数一次查完。收藏列表也复用。 */
    public List<PostCardVO> buildCards(List<Post> posts, Long userId) {
        if (posts == null || posts.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> postIds = posts.stream().map(Post::getId).collect(Collectors.toList());

        Map<Long, List<Option>> optionMap = optionMapper.selectList(new LambdaQueryWrapper<Option>()
                        .in(Option::getPostId, postIds).orderByAsc(Option::getSortNo))
                .stream().collect(Collectors.groupingBy(Option::getPostId));

        Map<Long, List<VoteStatRow>> statMap = voteMapper.statByPostIds(postIds)
                .stream().collect(Collectors.groupingBy(VoteStatRow::getPostId));

        Map<Long, Integer> commentMap = commentMapper.countByPostIds(postIds)
                .stream().collect(Collectors.toMap(CountRow::getPostId, CountRow::getCnt, (a, b) -> a));

        Map<Long, Long> myVoteMap = new HashMap<>();
        if (userId != null) {
            voteMapper.selectList(new LambdaQueryWrapper<Vote>()
                            .in(Vote::getPostId, postIds).eq(Vote::getUserId, userId))
                    .forEach(v -> myVoteMap.put(v.getPostId(), v.getOptionId()));
        }

        Set<Long> userIds = posts.stream().map(Post::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = userMapper.selectBatchIds(userIds)
                .stream().collect(Collectors.toMap(User::getId, u -> u));

        List<PostCardVO> result = new ArrayList<>();
        for (Post post : posts) {
            PostCardVO vo = new PostCardVO();
            vo.setId(post.getId());
            vo.setTitle(post.getTitle());
            vo.setSummary(truncate(post.getContent(), 60));
            vo.setScene(post.getScene());
            boolean anonymous = post.getAnonymous() != null && post.getAnonymous() == 1;
            vo.setAnonymous(anonymous);
            User author = userMap.get(post.getUserId());
            if (anonymous) {
                vo.setAuthorName("匿名旅人");
                vo.setAuthorAvatar(null);
            } else {
                vo.setAuthorName(author == null ? "路过的旅人" : author.getNickname());
                vo.setAuthorAvatar(author == null ? null : author.getAvatar());
            }
            vo.setCreatedAt(post.getCreatedAt());
            vo.setDeadline(post.getDeadline());
            vo.setStatus(effectiveStatus(post));

            List<VoteStatRow> rows = statMap.getOrDefault(post.getId(), List.of());
            Map<Long, Integer> cntById = rows.stream()
                    .collect(Collectors.toMap(VoteStatRow::getOptionId, VoteStatRow::getCnt, Integer::sum));
            int total = cntById.values().stream().mapToInt(Integer::intValue).sum();

            // 盲投：未投票且未截止时，只暴露参与人数，不暴露分布
            boolean revealed = (userId != null && Objects.equals(post.getUserId(), userId))
                    || (userId != null && myVoteMap.containsKey(post.getId()))
                    || "closed".equals(vo.getStatus());

            List<OptionVO> optionVOs = new ArrayList<>();
            for (Option o : optionMap.getOrDefault(post.getId(), List.of())) {
                OptionVO ov = new OptionVO();
                ov.setId(o.getId());
                ov.setLabel(o.getLabel());
                if (revealed) {
                    int c = cntById.getOrDefault(o.getId(), 0);
                    ov.setCount(c);
                    ov.setPercent(total == 0 ? 0 : Math.round(c * 100f / total));
                } else {
                    ov.setCount(0);
                    ov.setPercent(0);
                }
                optionVOs.add(ov);
            }
            vo.setOptions(optionVOs);
            vo.setTotalVoteCount(total);
            vo.setVoteCount(total);
            vo.setBlind(!revealed);
            vo.setCommentCount(commentMap.getOrDefault(post.getId(), 0));
            vo.setMyOptionId(myVoteMap.get(post.getId()));
            result.add(vo);
        }
        return result;
    }

    private List<CommentVO> buildComments(List<Comment> comments, Long viewerId, String scene) {
        if (comments.isEmpty()) {
            return new ArrayList<>();
        }
        // T-15：本场景有亲历经历的建议者置顶，其次过来人优先，同组内时间倒序
        Set<Long> userIds = comments.stream().map(Comment::getUserId).collect(Collectors.toSet());
        Set<Long> experiencedIds = experienceService.experiencedUsers(userIds, scene);
        List<Comment> ordered = new ArrayList<>(comments);
        ordered.sort(Comparator
                .comparing((Comment c) -> experiencedIds.contains(c.getUserId()) ? 0 : 1)
                .thenComparing(c -> "experienced".equals(c.getAuthorType()) ? 0 : 1)
                .thenComparing(Comment::getCreatedAt, Comparator.reverseOrder()));

        Map<Long, User> userMap = userMapper.selectBatchIds(userIds)
                .stream().collect(Collectors.toMap(User::getId, u -> u));

        List<Long> optionIds = comments.stream().map(Comment::getOptionId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, String> optionLabel = optionIds.isEmpty() ? Map.of()
                : optionMapper.selectBatchIds(optionIds).stream()
                .collect(Collectors.toMap(Option::getId, Option::getLabel));

        // 当前查看者点过赞的建议，用于渲染 ♥ 状态
        Set<Long> likedIds = new HashSet<>();
        if (viewerId != null) {
            List<Long> commentIds = comments.stream().map(Comment::getId).collect(Collectors.toList());
            commentLikeMapper.selectList(new LambdaQueryWrapper<CommentLike>()
                            .eq(CommentLike::getUserId, viewerId)
                            .in(CommentLike::getCommentId, commentIds))
                    .forEach(l -> likedIds.add(l.getCommentId()));
        }

        List<CommentVO> list = new ArrayList<>();
        for (Comment c : ordered) {
            CommentVO vo = new CommentVO();
            vo.setId(c.getId());
            User u = userMap.get(c.getUserId());
            vo.setUserName(u == null ? "路过的旅人" : u.getNickname());
            vo.setAvatar(u == null ? null : u.getAvatar());
            vo.setContent(c.getContent());
            vo.setOutcomeTag(c.getOutcomeTag());
            vo.setAuthorType(c.getAuthorType());
            vo.setOptionLabel(c.getOptionId() == null ? null : optionLabel.get(c.getOptionId()));
            vo.setLikeCount(c.getLikeCount() == null ? 0 : c.getLikeCount());
            vo.setLiked(likedIds.contains(c.getId()));
            vo.setCreatedAt(c.getCreatedAt());
            vo.setMine(Objects.equals(c.getUserId(), viewerId));
            vo.setExperienced(experiencedIds.contains(c.getUserId()));
            list.add(vo);
        }
        return list;
    }

    /**
     * 建议分页：详情首屏只带前 20 条，翻页走这个接口。
     * 排序与首屏一致——过来人优先，其次时间倒序，这样翻页不会出现顺序错乱。
     */
    public PageResult<CommentVO> commentPage(Long postId, int page, int size, Long viewerId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(404, "这个话题不存在或已删除");
        }
        String scene = sceneOf(post);
        List<Comment> records = commentMapper.pageByPostWithExperience(
                postId, scene, (page - 1) * size, size);
        Long total = commentMapper.selectCount(new LambdaQueryWrapper<Comment>()
                .eq(Comment::getPostId, postId)
                .eq(Comment::getStatus, 1));
        return new PageResult<>(buildComments(records, viewerId, scene), total,
                page, size, (long) page * size < total);
    }

    /** 帖子的场景标签串，供经历档案匹配使用；为空时 SQL 里的 FIND_IN_SET 恒为 0，不加权 */
    private static String sceneOf(Post post) {
        return post.getScene() == null ? "" : post.getScene();
    }

    private String effectiveStatus(Post post) {
        if (post.getDeadline() != null && LocalDateTime.now().isAfter(post.getDeadline())) {
            return "closed";
        }
        return post.getStatus();
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private void copy(PostCardVO from, PostDetailVO to) {
        to.setId(from.getId());
        to.setTitle(from.getTitle());
        to.setSummary(from.getSummary());
        to.setScene(from.getScene());
        to.setAnonymous(from.isAnonymous());
        to.setAuthorName(from.getAuthorName());
        to.setAuthorAvatar(from.getAuthorAvatar());
        to.setVoteCount(from.getVoteCount());
        to.setCommentCount(from.getCommentCount());
        to.setStatus(from.getStatus());
        to.setDeadline(from.getDeadline());
        to.setCreatedAt(from.getCreatedAt());
        to.setOptions(from.getOptions());
        to.setMyOptionId(from.getMyOptionId());
        to.setTotalVoteCount(from.getTotalVoteCount());
        to.setBlind(from.isBlind());
    }
}
