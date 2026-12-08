package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lukou.decision.config.UploadProperties;
import com.lukou.decision.entity.User;
import com.lukou.decision.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 头像孤儿清理（T-19）。
 *
 * <p>用户每换一次头像都会在 {@code uploads/avatar/yyyyMM/} 下留一个新文件，旧文件不会自动消失，
 * 只增不删跑一年就是几百 MB 的无用图片。这里按「是否仍被任何 {@code dv_user.avatar} 引用」
 * 判定孤儿，并且只删超过 N 天（默认 7 天）的文件——留足窗口，避免用户刚上传、
 * 前端还没提交资料就被删掉。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AvatarCleanupService {

    private final UploadProperties props;
    private final UserMapper userMapper;

    /**
     * 扫一遍头像目录，删掉无引用且过期的文件。
     *
     * @return 统计结果，便于定时任务日志与管理端手动触发核对
     */
    public Result clean() {
        Path root = Paths.get(props.getDir(), "avatar").toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            return new Result(0, 0, 0, 0, "avatar 目录不存在");
        }

        Set<String> referenced = referencedPaths();
        Instant cutoff = Instant.now().minus(Math.max(1, props.getAvatarCleanDays()), ChronoUnit.DAYS);

        int scanned = 0, deleted = 0, kept = 0, failed = 0;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(Files::isRegularFile).collect(Collectors.toList());
        } catch (IOException e) {
            log.error("扫描头像目录失败 root={}", root, e);
            return new Result(0, 0, 0, 0, "扫描失败");
        }

        for (Path file : files) {
            scanned++;
            String relative = "/uploads/" + root.relativize(file).toString().replace('\\', '/');
            if (referenced.contains(relative)) {
                kept++;
                continue;
            }
            try {
                FileTime modified = Files.getLastModifiedTime(file);
                if (modified.toInstant().isAfter(cutoff)) {
                    // 新文件先留着：可能刚上传还没落库
                    kept++;
                    continue;
                }
                Files.delete(file);
                deleted++;
            } catch (IOException e) {
                failed++;
                log.warn("删除孤儿头像失败 file={}", file, e);
            }
        }
        log.info("头像清理完成：扫描 {}，删除 {}，保留 {}，失败 {}", scanned, deleted, kept, failed);
        return new Result(scanned, deleted, kept, failed, "ok");
    }

    /**
     * 所有仍被引用的头像相对路径。
     * 只取非空 avatar，兼容「相对路径」与「配了 CDN 前缀的完整 URL」两种存法——统一截到 /uploads/ 之后。
     */
    private Set<String> referencedPaths() {
        List<User> users = userMapper.selectList(new LambdaQueryWrapper<User>()
                .select(User::getId, User::getAvatar)
                .isNotNull(User::getAvatar));
        Set<String> result = new HashSet<>();
        for (User u : users) {
            String avatar = u.getAvatar();
            if (avatar == null || avatar.isBlank()) {
                continue;
            }
            int idx = avatar.indexOf("/uploads/");
            if (idx >= 0) {
                result.add(avatar.substring(idx));
            }
        }
        return result;
    }

    public record Result(int scanned, int deleted, int kept, int failed, String status) {
    }
}
