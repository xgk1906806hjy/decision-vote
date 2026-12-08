package com.lukou.decision.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lukou.decision.common.BusinessException;
import com.lukou.decision.common.PageResult;
import com.lukou.decision.dto.MediaReviewVO;
import com.lukou.decision.entity.MediaCheck;
import com.lukou.decision.entity.User;
import com.lukou.decision.mapper.MediaCheckMapper;
import com.lukou.decision.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 头像人工复核（T-20）。
 *
 * <p>微信的图片异步审核会返回三种结论：pass / review / risky。risky 直接清空头像，
 * pass 直接放行，而 **review 在之前等于放行**——系统没有任何人工介入的入口，
 * 一条"疑似"就这样变成了"通过"。这里补上后台列表与放行/清空两个动作。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaReviewService {

    private static final Set<String> ACTIONS = Set.of("pass", "reject");

    private final MediaCheckMapper mediaCheckMapper;
    private final UserMapper userMapper;

    /**
     * 待复核列表。默认只看微信给 review 的；传 all 可看全部送审记录。
     */
    public PageResult<MediaReviewVO> list(String scope, int page, int size) {
        LambdaQueryWrapper<MediaCheck> qw = new LambdaQueryWrapper<MediaCheck>()
                .orderByDesc(MediaCheck::getCreatedAt);
        if (!"all".equalsIgnoreCase(scope)) {
            qw.eq(MediaCheck::getSuggest, "review");
        }
        Page<MediaCheck> p = mediaCheckMapper.selectPage(new Page<>(page, size), qw);

        List<Long> userIds = p.getRecords().stream().map(MediaCheck::getUserId)
                .filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Map<Long, String> nameMap = userIds.isEmpty() ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, User::getNickname, (a, b) -> a));

        List<MediaReviewVO> list = p.getRecords().stream().map(mc -> {
            MediaReviewVO vo = new MediaReviewVO();
            vo.setId(mc.getId());
            vo.setUserId(mc.getUserId());
            vo.setUserName(nameMap.getOrDefault(mc.getUserId(), "已注销用户"));
            vo.setMediaPath(mc.getMediaPath());
            vo.setSuggest(mc.getSuggest());
            vo.setStatus(mc.getStatus());
            vo.setCreatedAt(mc.getCreatedAt());
            return vo;
        }).collect(Collectors.toList());

        return new PageResult<>(list, p.getTotal(), page, size, (long) page * size < p.getTotal());
    }

    /**
     * 人工复核：pass = 确认放行（suggest 改写成 pass，退出待复核列表）；
     * reject = 确认违规（status=2 并清空该用户当前头像，若他还没换新图）。
     */
    public void resolve(Long id, String action) {
        if (!ACTIONS.contains(action)) {
            throw new BusinessException("复核动作只能是 pass 或 reject");
        }
        MediaCheck mc = mediaCheckMapper.selectById(id);
        if (mc == null) {
            throw new BusinessException(404, "审核记录不存在");
        }
        if ("pass".equals(action)) {
            mc.setSuggest("pass");
            mc.setStatus(1);
        } else {
            mc.setSuggest("risky");
            mc.setStatus(2);
            resetAvatarIfMatch(mc);
        }
        mediaCheckMapper.updateById(mc);
        log.info("头像人工复核 id={} action={} userId={}", id, action, mc.getUserId());
    }

    /** 只在该用户当前头像仍是这张图时清空，避免误伤后来换的新头像 */
    private void resetAvatarIfMatch(MediaCheck mc) {
        User user = userMapper.selectById(mc.getUserId());
        if (user == null || user.getAvatar() == null || user.getAvatar().isBlank()
                || !user.getAvatar().contains(mc.getMediaPath())) {
            return;
        }
        user.setAvatar("");
        userMapper.updateById(user);
    }
}
