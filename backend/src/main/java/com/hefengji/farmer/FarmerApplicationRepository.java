package com.hefengji.farmer;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface FarmerApplicationRepository extends JpaRepository<FarmerApplication, Long> {
    Optional<FarmerApplication> findTopByUserIdOrderByCreatedAtDesc(Long userId);
    Optional<FarmerApplication> findTopByUserIdAndStatusOrderByCreatedAtDesc(Long userId, String status);
    // 先读申请所属用户编号，再锁住用户行，避免审核与放弃身份/重新申请互相覆盖。
    @Query("select a.userId from FarmerApplication a where a.id = :id")
    Optional<Long> findApplicantId(@Param("id") Long id);
    boolean existsByUserIdAndStatus(Long userId, String status);
    @Query("select a from FarmerApplication a where (:status = '' or a.status = :status) and (:keyword = '' or a.farmerName like concat('%', :keyword, '%') or a.applicantName like concat('%', :keyword, '%') or a.baseName like concat('%', :keyword, '%') or a.villageTown like concat('%', :keyword, '%') or a.contactPhone like concat('%', :keyword, '%'))")
    Page<FarmerApplication> search(@Param("status") String status, @Param("keyword") String keyword, Pageable pageable);
}
