package com.hefengji.admin;

import jakarta.persistence.*;
import java.time.Instant;

/** 独立管理员账号，用户名不复用普通用户的手机号字段；密码只保存 BCrypt 摘要。 */
@Entity
@Table(name = "admin_accounts")
public class AdminAccount {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, unique = true, length = 32) String username;
    @Column(name = "password_hash", nullable = false, length = 100) String passwordHash;
    @Column(name = "display_name", nullable = false, length = 40) String displayName;
    @Column(nullable = false) boolean enabled = true;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    protected AdminAccount() {}
}

