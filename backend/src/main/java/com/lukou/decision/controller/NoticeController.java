package com.lukou.decision.controller;

import com.lukou.decision.common.PageResult;
import com.lukou.decision.common.R;
import com.lukou.decision.dto.NoticeVO;
import com.lukou.decision.service.NoticeService;
import com.lukou.decision.util.UserContext;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notices")
@RequiredArgsConstructor
public class NoticeController {

    private final NoticeService noticeService;

    @GetMapping
    public R<PageResult<NoticeVO>> list(@RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return R.ok(noticeService.page(UserContext.require(), page, size));
    }

    @GetMapping("/unread-count")
    public R<Map<String, Long>> unreadCount() {
        return R.ok(Map.of("count", noticeService.unreadCount(UserContext.require())));
    }

    @PostMapping("/read")
    public R<Map<String, Integer>> read(@RequestBody(required = false) ReadReq req) {
        List<Long> ids = req == null ? null : req.getIds();
        return R.ok(Map.of("updated", noticeService.markRead(UserContext.require(), ids)));
    }

    public static class ReadReq {
        private List<Long> ids;

        public List<Long> getIds() {
            return ids;
        }

        public void setIds(List<Long> ids) {
            this.ids = ids;
        }
    }
}
