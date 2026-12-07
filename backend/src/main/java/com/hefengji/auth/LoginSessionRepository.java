package com.hefengji.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;

/** 登录凭证仓储：查摘要、撤销某账号全部登录，以及定期删除过期记录。 */
public interface LoginSessionRepository extends JpaRepository<LoginSession, String> {
    // 找回密码后按用户编号撤销所有设备的登录。
    long countByExpiresAtAfter(Instant now);
    void deleteByAccountId(Long accountId);
    // 定时清理任务按到期时间批量删除，配合数据库到期索引。
    void deleteByExpiresAtBefore(Instant now);
}

