package com.hefengji.admin;

import jakarta.validation.constraints.*;
import java.time.Instant;

/** 只返回公开的管理员资料；不接受客户端提交的 role 或权限字段。 */
public final class AdminDtos {
    private AdminDtos() {}
    public record LoginRequest(
            @NotBlank @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_]{3,31}$", message = "请输入正确的管理员账号") String username,
            @NotBlank @Size(max = 64) String password,
            @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed, boolean remember) {}
    public record AdminView(Long id, String username, String nickname, String role) {
        static AdminView of(AdminAccount account) {
            return new AdminView(account.id, account.username, account.displayName, "ADMIN");
        }
    }
    public record AdminResponse(AdminView admin) {}
    public record Overview(long productCount, long publishedCount, long memberCount, long activeSessions, Instant serverTime) {}
}

