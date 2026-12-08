package com.lukou.decision.job;

import com.lukou.decision.service.AvatarCleanupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 头像孤儿清理定时任务（T-19）。
 *
 * <p>凌晨 4:30 跑——这时没人换头像，删错了也不会立刻被用户看到。
 * 任务幂等：没有孤儿文件时只做一次目录扫描，不产生任何写操作。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AvatarCleanupJob {

    private final AvatarCleanupService avatarCleanupService;

    @Scheduled(cron = "${app.upload.avatar-clean-cron:0 30 4 * * ?}")
    public void clean() {
        try {
            avatarCleanupService.clean();
        } catch (Exception e) {
            log.error("头像孤儿清理任务执行失败", e);
        }
    }
}
