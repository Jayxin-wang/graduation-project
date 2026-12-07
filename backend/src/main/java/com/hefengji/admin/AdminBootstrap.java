package com.hefengji.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** 首次创建本机管理员：用户名和 BCrypt 摘要来自私有配置；后续启动不覆盖已有账号密码。 */
@Component
public class AdminBootstrap implements ApplicationRunner {
    private final AdminAccountRepository accounts;
    private final String username, passwordHash;
    public AdminBootstrap(AdminAccountRepository accounts,
                          @Value("${app.admin.initial-username:}") String username,
                          @Value("${app.admin.initial-password-hash:}") String passwordHash) {
        this.accounts = accounts; this.username = username; this.passwordHash = passwordHash;
    }
    @Override @Transactional
    public void run(ApplicationArguments args) {
        if (username.isBlank() || passwordHash.isBlank() || accounts.findByUsername(username).isPresent()) return;
        if (!username.matches("[A-Za-z][A-Za-z0-9_]{3,31}") || !passwordHash.matches("\\$2[aby]\\$[0-9]{2}\\$.{53}")) {
            throw new IllegalStateException("本地管理员初始化配置格式不正确");
        }
        AdminAccount account = new AdminAccount();
        account.username = username; account.passwordHash = passwordHash;
        account.displayName = "禾风集管理员"; account.createdAt = Instant.now();
        accounts.save(account);
    }
}

