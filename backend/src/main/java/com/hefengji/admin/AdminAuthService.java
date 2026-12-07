package com.hefengji.admin;

import com.hefengji.auth.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** 管理员只接受账号密码登录，没有公开注册/短信找回接口。 */
@Service
public class AdminAuthService {
    private final AdminAccountRepository accounts;
    private final PasswordEncoder passwords;
    private final RequestLimiter limiter;
    private final String dummyHash;
    public AdminAuthService(AdminAccountRepository accounts, PasswordEncoder passwords, RequestLimiter limiter) {
        this.accounts = accounts; this.passwords = passwords; this.limiter = limiter;
        this.dummyHash = passwords.encode("unused-admin-timing-protection");
    }
    @Transactional(readOnly = true)
    public AdminAccount login(AdminDtos.LoginRequest request, String ip) {
        limiter.check("admin-ip:" + ip, 30, Duration.ofMinutes(10));
        limiter.check("admin-login:" + request.username(), 10, Duration.ofMinutes(10));
        AdminAccount account = accounts.findByUsername(request.username()).orElse(null);
        boolean matched = request.password().getBytes(StandardCharsets.UTF_8).length <= 72
                && passwords.matches(request.password(), account == null ? dummyHash : account.passwordHash);
        if (account == null || !account.enabled || !matched) throw new ApiException(HttpStatus.UNAUTHORIZED, "管理员账号或密码不正确");
        return account;
    }
}

