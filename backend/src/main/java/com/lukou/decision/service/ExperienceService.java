package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lukou.decision.entity.Experience;
import com.lukou.decision.mapper.ExperienceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 经历档案的场景匹配。
 *
 * <p>经历档案（「我在职场这件事上做过什么选择、结果如何」）是「过来人」身份的唯一凭证。
 * T-15 之前它只是个人主页上的展示，没有进入任何算法；这里把「谁在哪几个场景上有亲历」
 * 抽成一个可复用的查询，供建议排序（F08）和相似推荐（F10）加权使用。</p>
 */
@Service
@RequiredArgsConstructor
public class ExperienceService {

    private final ExperienceMapper experienceMapper;

    /**
     * 批量查「用户 → 其经历档案覆盖的场景标签集合」。
     * 一次 SQL 取全量再在内存聚合，避免对每条建议/每个案例各查一次。
     */
    public Map<Long, Set<String>> scenesOf(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        List<Experience> list = experienceMapper.selectList(new LambdaQueryWrapper<Experience>()
                .in(Experience::getUserId, userIds));
        Map<Long, Set<String>> map = new HashMap<>();
        for (Experience e : list) {
            List<String> tags = SceneService.tags(e.getScene());
            if (tags.isEmpty()) {
                continue;
            }
            map.computeIfAbsent(e.getUserId(), k -> new HashSet<>()).addAll(tags);
        }
        return map;
    }

    /**
     * 这批用户里，哪些在给定场景（逗号分隔的多标签）上有亲历经历。
     *
     * @param sceneTags 决策帖的 scene 字段，如「职场,考研」
     */
    public Set<Long> experiencedUsers(Collection<Long> userIds, String sceneTags) {
        Set<String> targets = new HashSet<>(SceneService.tags(sceneTags));
        if (targets.isEmpty()) {
            return Set.of();
        }
        Set<Long> result = new HashSet<>();
        scenesOf(userIds).forEach((userId, scenes) -> {
            for (String s : scenes) {
                if (targets.contains(s)) {
                    result.add(userId);
                    return;
                }
            }
        });
        return result;
    }
}
