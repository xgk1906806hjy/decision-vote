package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lukou.decision.common.BusinessException;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.dto.PostCardVO;
import com.lukou.decision.entity.Favorite;
import com.lukou.decision.entity.Post;
import com.lukou.decision.mapper.FavoriteMapper;
import com.lukou.decision.mapper.PostMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 收藏。当前只收藏决策帖；表结构留了 target_type，后续要收案例/建议不用改表。
 */
@Service
@RequiredArgsConstructor
public class FavoriteService {

    private static final String TYPE_POST = "post";

    private final FavoriteMapper favoriteMapper;
    private final PostMapper postMapper;
    private final PostService postService;
    private final RateLimitService rateLimit;

    /** 切换收藏状态，返回切换后的结果 */
    @Transactional
    public boolean toggle(Long postId, Long userId) {
        Post post = postMapper.selectById(postId);
        if (post == null) {
            throw new BusinessException(404, "这个话题不存在或已删除");
        }
        Favorite existing = favoriteMapper.selectOne(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getUserId, userId)
                .eq(Favorite::getTargetType, TYPE_POST)
                .eq(Favorite::getTargetId, postId)
                .last("limit 1"));
        if (existing != null) {
            favoriteMapper.deleteById(existing.getId());
            return false;
        }
        Favorite f = new Favorite();
        f.setUserId(userId);
        f.setTargetType(TYPE_POST);
        f.setTargetId(postId);
        try {
            rateLimit.checkLike(userId);

            favoriteMapper.insert(f);
            return true;
        } catch (DuplicateKeyException e) {
            // 并发重复点击：已经存在就算已收藏，不报错
            return true;
        }
    }

    public boolean isFavorited(Long postId, Long userId) {
        if (userId == null) {
            return false;
        }
        Long count = favoriteMapper.selectCount(new LambdaQueryWrapper<Favorite>()
                .eq(Favorite::getUserId, userId)
                .eq(Favorite::getTargetType, TYPE_POST)
                .eq(Favorite::getTargetId, postId));
        return count != null && count > 0;
    }

    /**
     * 我的收藏：按收藏时间倒序。已被删除的帖子跳过，避免列表里出现打不开的条目。
     */
    public PageResult<PostCardVO> page(Long userId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(50, Math.max(1, size));
        Page<Favorite> p = favoriteMapper.selectPage(new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<Favorite>()
                        .eq(Favorite::getUserId, userId)
                        .eq(Favorite::getTargetType, TYPE_POST)
                        .orderByDesc(Favorite::getCreatedAt));
        List<Long> postIds = p.getRecords().stream()
                .map(Favorite::getTargetId).collect(Collectors.toList());
        if (postIds.isEmpty()) {
            return new PageResult<>(List.of(), p.getTotal(), safePage, safeSize, false);
        }
        // 保持收藏顺序：先按 id 批量取，再按 postIds 顺序重排
        List<Post> posts = postMapper.selectBatchIds(postIds);
        List<Post> ordered = postIds.stream()
                .map(id -> posts.stream().filter(x -> Objects.equals(x.getId(), id)).findFirst().orElse(null))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        List<PostCardVO> cards = postService.buildCards(ordered, userId);
        return new PageResult<>(cards, p.getTotal(), safePage, safeSize,
                (long) safePage * safeSize < p.getTotal());
    }
}
