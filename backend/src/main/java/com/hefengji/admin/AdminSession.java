package com.hefengji.admin;
import jakarta.persistence.*;
import java.time.Instant;

/** 与用户登录分开的管理员凭证，浏览器使用独立的 HttpOnly Cookie。 */
@Entity @Table(name = "admin_sessions")
public class AdminSession {
    @Id @Column(name = "token_hash", length = 64) String tokenHash;
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "admin_id", nullable = false) AdminAccount admin;
    @Column(name = "expires_at", nullable = false) Instant expiresAt;
    protected AdminSession() {}
}

