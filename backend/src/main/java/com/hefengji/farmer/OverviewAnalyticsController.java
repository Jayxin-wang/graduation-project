package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 复用安全规则：/api/admin/** 仅管理员可读，/api/farmer/** 仅认证农户可读。
 * 农户编号只从服务器登录身份读取，不接受客户端指定其他农户的编号。
 */
@RestController
public class OverviewAnalyticsController {
    private final OverviewAnalyticsService service;
    public OverviewAnalyticsController(OverviewAnalyticsService service) { this.service = service; }
    @GetMapping("/api/admin/analytics")
    public OverviewAnalyticsDtos.Dashboard admin(@RequestParam(defaultValue = "7") int days) { return service.dashboard(null, days); }
    @GetMapping("/api/farmer/analytics")
    public OverviewAnalyticsDtos.Dashboard farmer(@AuthenticationPrincipal AuthDtos.UserView user, @RequestParam(defaultValue = "7") int days) {
        return service.dashboard(user.id(), days);
    }
}
