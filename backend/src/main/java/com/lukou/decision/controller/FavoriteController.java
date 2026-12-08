package com.lukou.decision.controller;

import com.lukou.decision.common.PageResult;
import com.lukou.decision.common.R;
import com.lukou.decision.dto.PostCardVO;
import com.lukou.decision.service.FavoriteService;
import com.lukou.decision.util.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/favorites")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @PostMapping("/{postId}/toggle")
    public R<Map<String, Boolean>> toggle(@PathVariable Long postId) {
        boolean favorited = favoriteService.toggle(postId, UserContext.require());
        return R.ok(Map.of("favorited", favorited));
    }

    @GetMapping
    public R<PageResult<PostCardVO>> list(@RequestParam(defaultValue = "1") int page,
                                          @RequestParam(defaultValue = "10") int size) {
        return R.ok(favoriteService.page(UserContext.require(), page, size));
    }
}
