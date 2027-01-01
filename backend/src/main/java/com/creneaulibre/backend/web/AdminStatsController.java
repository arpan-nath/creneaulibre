package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.AdminStatsResponse;
import com.creneaulibre.backend.service.AdminStatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Only reached by the administrators: AdminAccessFilter refuses everyone else on /api/admin/**. */
@RestController
@RequestMapping("/api/admin")
public class AdminStatsController {

    private final AdminStatsService stats;

    public AdminStatsController(AdminStatsService stats) {
        this.stats = stats;
    }

    @GetMapping("/stats")
    public AdminStatsResponse stats(@RequestParam(defaultValue = "7d") String window) {
        return stats.stats(window);
    }
}
