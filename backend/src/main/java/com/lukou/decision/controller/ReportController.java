package com.lukou.decision.controller;

import com.lukou.decision.common.PageResult;
import com.lukou.decision.common.R;
import com.lukou.decision.dto.ReportReq;
import com.lukou.decision.dto.ReportVO;
import com.lukou.decision.service.ReportService;
import com.lukou.decision.util.UserContext;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @PostMapping
    public R<Void> create(@RequestBody @Valid ReportReq req) {
        reportService.create(req, UserContext.require());
        return R.ok();
    }

    @GetMapping("/mine")
    public R<PageResult<ReportVO>> mine(@RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        return R.ok(reportService.mine(UserContext.require(), page, size));
    }
}
