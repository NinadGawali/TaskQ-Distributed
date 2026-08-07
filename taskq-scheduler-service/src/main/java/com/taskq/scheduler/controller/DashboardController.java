package com.taskq.scheduler.controller;

import com.taskq.common.dto.response.DashboardResponse;
import com.taskq.scheduler.service.DashboardService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** See docs/04-api-contracts.md (Metrics / Health / Dashboard). */
@RestController
@RequestMapping("/api/v1")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/dashboard")
    public DashboardResponse dashboard() {
        return dashboardService.build();
    }

    /**
     * {@code /metrics} currently returns the same aggregate as {@code /dashboard}. Kept as a
     * distinct endpoint because the contract defines them separately and the metrics view is
     * expected to diverge (time-range filtering, per-strategy breakdown) without disturbing
     * the dashboard payload the landing page depends on.
     */
    @GetMapping("/metrics")
    public DashboardResponse metrics() {
        return dashboardService.build();
    }
}
