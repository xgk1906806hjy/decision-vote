package com.lukou.decision.controller;

import com.lukou.decision.common.PageResult;
import com.lukou.decision.common.R;
import com.lukou.decision.dto.CommentReq;
import com.lukou.decision.dto.CommentVO;
import com.lukou.decision.service.CommentService;
import com.lukou.decision.service.PostService;
import com.lukou.decision.util.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class CommentController {

    private final CommentService commentService;
    private final PostService postService;

    @PostMapping("/posts/{id}/comments")
    public R<CommentVO> create(@PathVariable Long id, @RequestBody @Valid CommentReq req) {
        return R.ok(commentService.create(id, req, UserContext.require()));
    }

    /** 建议分页：详情首屏只带前 20 条，翻页走这里 */
    @GetMapping("/posts/{id}/comments")
    public R<PageResult<CommentVO>> list(@PathVariable Long id,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return R.ok(postService.commentPage(id, Math.max(page, 1), Math.min(size, 50),
                UserContext.get()));
    }

    @PostMapping("/comments/{id}/like")
    public R<Map<String, Boolean>> like(@PathVariable Long id) {
        boolean liked = commentService.like(id, UserContext.require());
        return R.ok(Map.of("liked", liked));
    }

    @DeleteMapping("/comments/{id}")
    public R<Void> delete(@PathVariable Long id) {
        commentService.delete(id, UserContext.require());
        return R.ok();
    }
}
