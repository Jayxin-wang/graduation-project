package com.hefengji.admin;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/** 管理员查找只按用户名进行，前台公开注册接口不会创建此表的账号。 */
public interface AdminAccountRepository extends JpaRepository<AdminAccount, Long> {
    Optional<AdminAccount> findByUsername(String username);
}

