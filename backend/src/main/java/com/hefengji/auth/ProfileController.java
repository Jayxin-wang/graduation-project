package com.hefengji.auth;

import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.Duration;

/** 资料更新与头像读取接口；更新沿用已有登录 Cookie 和 CSRF 验证。 */
@RestController
public class ProfileController {
    private final ProfileService profiles;
    private final AvatarStorage avatars;
    public ProfileController(ProfileService profiles, AvatarStorage avatars) {
        this.profiles = profiles;
        this.avatars = avatars;
    }

    /** 保存成功才返回最新 user，前端可直接同步头像菜单和个人中心。 */
    @PutMapping("/api/auth/profile")
    AuthDtos.UserResponse update(@AuthenticationPrincipal AuthDtos.UserView user,
                                @Valid @RequestBody ProfileDtos.UpdateRequest body) {
        return new AuthDtos.UserResponse(profiles.update(user, body));
    }

    /** 随机头像文件名对外可读，避免 img 标签另行配置认证请求头。 */
    @GetMapping("/api/avatars/{filename}")
    ResponseEntity<byte[]> avatar(@PathVariable String filename) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff").body(avatars.read(filename));
    }
}
