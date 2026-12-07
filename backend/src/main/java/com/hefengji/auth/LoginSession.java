package com.hefengji.auth;

import jakarta.persistence.*;
import java.time.Instant;

/** 登录凭证表：浏览器保存随机凭证，数据库只保存其 SHA-256 摘要。 */
@Entity
@Table(name = "login_sessions")
public class LoginSession {
    // SHA-256 摘要的十六进制字符串作为主键，数据库不保存浏览器持有的原始凭证。
    @Id @Column(name = "token_hash", length = 64)
    String tokenHash;
    // 多条登录记录可属于同一个账号；查询凭证时同时取得对应账号。
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    Account account;
    // 服务端绝对到期时间；即使浏览器仍保留 Cookie，过期凭证也不能认证。
    @Column(name = "expires_at", nullable = false)
    Instant expiresAt;
    protected LoginSession() {}
}
