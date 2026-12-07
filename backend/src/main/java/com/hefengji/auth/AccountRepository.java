package com.hefengji.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/** 数据访问层：Spring Data JPA 生成实现；继承 CRUD，并按方法名生成手机号查询。 */
public interface AccountRepository extends JpaRepository<Account, Long> {
    // Optional 显式表达可能查不到账号，由业务层决定返回哪种提示。
    @org.springframework.data.jpa.repository.Query("select a from Account a where (:keyword = '' or a.phone like concat('%', :keyword, '%') or lower(a.nickname) like lower(concat('%', :keyword, '%'))) and (:type = '' or (:type = 'FARMER' and a.role = 'FARMER' and a.farmerStatus = 'APPROVED') or (:type = 'USER' and (a.role <> 'FARMER' or a.farmerStatus <> 'APPROVED')))")
    org.springframework.data.domain.Page<Account> searchMembers(@org.springframework.data.repository.query.Param("keyword") String keyword, @org.springframework.data.repository.query.Param("type") String type, org.springframework.data.domain.Pageable pageable);
    Optional<Account> findByPhone(String phone);

    // 保存资料时锁住当前用户行，使旧资料导入与手动保存按顺序执行，避免互相覆盖。
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select a from Account a where a.id = :id")
    Optional<Account> lockProfileById(@org.springframework.data.repository.query.Param("id") Long id);
    // 注册前快速查重；并发情况下仍依靠 users.phone 的唯一约束兜底。
    boolean existsByPhone(String phone);
    boolean existsByEmail(String email);
}

