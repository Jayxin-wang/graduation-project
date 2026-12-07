package com.hefengji.auth;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** 单实例开发后端使用的限流器。多实例部署时应换成 Redis 等共享存储。 */
@Component
public class RequestLimiter {
    private record Window(long expiresAt, int count) {}
    private final Map<String, Window> windows = new HashMap<>();

    /** 固定时间窗口计数：清理旧窗口，再检查次数与容量；超限统一返回 HTTP 429。 */
    public synchronized void check(String key, int limit, Duration duration) {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(entry -> entry.getValue().expiresAt() <= now);
        Window window = windows.get(key);
        if (window != null && window.count() >= limit) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "操作过于频繁，请稍后再试");
        }
        if (window == null && windows.size() >= 10000) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "请求较多，请稍后再试");
        }
        windows.put(key, window == null ? new Window(now + duration.toMillis(), 1)
                : new Window(window.expiresAt(), window.count() + 1));
    }
}
