package com.hefengji;

import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** 健康检查接口：无需登录即可确认后端 HTTP 服务能响应，不代替数据库业务检查。 */
@RestController
public class HealthController {
    // 前端或开发者访问 GET /api/health，收到 status=ok 说明应用接口正常响应。
    @GetMapping("/api/health")
    public Map<String, String> health() { return Map.of("status", "ok", "application", "he-feng-ji"); }
}
