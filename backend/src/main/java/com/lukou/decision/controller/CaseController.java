package com.lukou.decision.controller;

import com.lukou.decision.common.PageResult;
import com.lukou.decision.common.R;
import com.lukou.decision.dto.CaseStatsVO;
import com.lukou.decision.dto.CaseVO;
import com.lukou.decision.service.CaseService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/cases")
@RequiredArgsConstructor
public class CaseController {

    private final CaseService caseService;

    @GetMapping
    public R<PageResult<CaseVO>> list(@RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "10") int size,
                                      @RequestParam(required = false) String scene,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(required = false) String outcome) {
        return R.ok(caseService.list(Math.max(page, 1), Math.min(size, 50), scene, keyword,
                normalizeOutcome(outcome)));
    }

    /** 只放行四类结局，其余当「不限」处理，避免脏参数静默返回空列表。 */
    private String normalizeOutcome(String outcome) {
        if (outcome == null || outcome.isBlank()) {
            return null;
        }
        String v = outcome.trim();
        return switch (v) {
            case "worth", "regret", "watching", "unknown" -> v;
            default -> null;
        };
    }

    @GetMapping("/similar")
    public R<List<CaseVO>> similar(@RequestParam(required = false) String scene,
                                   @RequestParam(required = false) String keyword,
                                   @RequestParam(defaultValue = "5") int limit) {
        return R.ok(caseService.similar(scene, keyword, Math.min(limit, 20)));
    }

    @GetMapping("/stats")
    public R<CaseStatsVO> stats(@RequestParam(required = false) String scene) {
        return R.ok(caseService.stats(scene));
    }
}
