package com.lukou.decision.controller;

import com.lukou.decision.common.BusinessException;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.common.R;
import com.lukou.decision.config.AdminProperties;
import com.lukou.decision.dto.MediaReviewVO;
import com.lukou.decision.service.AvatarCleanupService;
import com.lukou.decision.service.MediaReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * 后台运维入口：待复核头像（T-20）与头像孤儿清理手动触发（T-19）。
 * 与举报后台共用 {@code X-Admin-Token} 鉴权。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminMediaController {

    private final MediaReviewService mediaReviewService;
    private final AvatarCleanupService avatarCleanupService;
    private final AdminProperties adminProperties;

    @GetMapping("/media-checks")
    public R<PageResult<MediaReviewVO>> list(
            @RequestParam(defaultValue = "review") String scope,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader(value = "X-Admin-Token", required = false) String token) {
        checkToken(token);
        return R.ok(mediaReviewService.list(scope, Math.max(1, page), Math.min(Math.max(1, size), 100)));
    }

    @PostMapping("/media-checks/{id}/resolve")
    public R<Void> resolve(
            @PathVariable Long id,
            @RequestBody Map<String, String> body,
            @RequestHeader(value = "X-Admin-Token", required = false) String token) {
        checkToken(token);
        mediaReviewService.resolve(id, body == null ? null : body.get("action"));
        return R.ok();
    }

    /** 手动跑一次头像孤儿清理，返回扫描/删除统计，便于核对与排障 */
    @PostMapping("/avatar-clean")
    public R<AvatarCleanupService.Result> cleanAvatars(
            @RequestHeader(value = "X-Admin-Token", required = false) String token) {
        checkToken(token);
        return R.ok(avatarCleanupService.clean());
    }

    private void checkToken(String token) {
        String expected = adminProperties.getToken();
        if (expected == null || expected.isBlank() || token == null
                || !MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.UTF_8),
                        token.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(401, "管理员鉴权失败");
        }
    }
}
