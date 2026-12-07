package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 只有图片所属用户和管理员可读取；本地图片地址不会对游客公开。 */
@RestController
public class FarmerImageController {
    private final FarmerImageStorage images;

    public FarmerImageController(FarmerImageStorage images) {
        this.images = images;
    }

    @GetMapping("/api/farmer-images/{filename}")
    ResponseEntity<byte[]> image(@PathVariable String filename, Authentication authentication) {
        boolean administrator = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        Long userId = authentication.getPrincipal() instanceof AuthDtos.UserView user ? user.id() : null;
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                // 账号退出或切换后不从磁盘缓存继续展示身份证明。
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(images.read(filename, userId, administrator));
    }
}
