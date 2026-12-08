package com.lukou.decision.service;

import com.lukou.decision.common.BusinessException;
import com.lukou.decision.config.RateLimitProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轻量接口频控：单机内存滑动窗口，按「用户 + 动作」计数。
 *
 * <p>产品侧要防的是「脚本刷帖 / 刷票 / 刷举报」和「小号互采刷星星」，不是抗 DDoS，
 * 所以不上 Redis、不做分布式，够用且零依赖。多实例部署时各算各的，误差可接受；
 * 真要全局精确再换 Redis + Lua。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RateLimitService {

    /** 超过这么多 key 就做一次全量清理，防止长尾用户把内存撑大 */
    private static final int SWEEP_THRESHOLD = 20000;

    private final RateLimitProperties props;
    private final Map<String, Deque<Long>> windows = new ConcurrentHashMap<>();

    public void checkPost(Long userId) {
        check(userId, "post", props.getPostPerHour(), "发帖");
    }

    public void checkVote(Long userId) {
        check(userId, "vote", props.getVotePerHour(), "投票");
    }

    public void checkComment(Long userId) {
        check(userId, "comment", props.getCommentPerHour(), "发建议");
    }

    public void checkSolution(Long userId) {
        check(userId, "solution", props.getSolutionPerHour(), "提方案");
    }

    public void checkReport(Long userId) {
        check(userId, "report", props.getReportPerHour(), "举报");
    }

    public void checkLike(Long userId) {
        check(userId, "like", props.getLikePerHour(), "点赞或收藏");
    }

    /**
     * 计数 +1；超限抛 429。窗口固定为 1 小时。
     *
     * @param action 动作标识，用于隔离不同接口的计数
     * @param limit  每小时上限
     * @param label  提示语里的动作名，如「发帖」
     */
    public void check(Long userId, String action, int limit, String label) {
        if (!props.isEnabled() || userId == null || limit <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long windowMillis = 60L * 60L * 1000L;
        long from = now - windowMillis;
        String key = userId + ":" + action;
        Deque<Long> hits = windows.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (hits) {
            while (!hits.isEmpty() && hits.peekFirst() <= from) {
                hits.pollFirst();
            }
            if (hits.size() >= limit) {
                throw new BusinessException(429, label + "太频繁了，每小时最多 " + limit + " 次，请稍后再试");
            }
            hits.addLast(now);
        }
        if (windows.size() > SWEEP_THRESHOLD) {
            sweep(from);
        }
    }

    /** 清掉窗口已空的 key，避免长期运行后 map 无限增长 */
    private void sweep(long from) {
        int before = windows.size();
        windows.entrySet().removeIf(e -> {
            Deque<Long> q = e.getValue();
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst() <= from) {
                    q.pollFirst();
                }
                return q.isEmpty();
            }
        });
        log.debug("频控窗口清理：{} -> {}", before, windows.size());
    }

    /** 测试与运维用：清空全部计数 */
    public void reset() {
        windows.clear();
    }
}
