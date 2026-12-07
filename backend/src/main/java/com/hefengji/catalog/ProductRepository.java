package com.hefengji.catalog;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
public interface ProductRepository extends JpaRepository<ShopProduct, String> {
    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ShopProduct p where p.id = :id")
    java.util.Optional<ShopProduct> lockById(@Param("id") String id);
    boolean existsByIdAndPublishedTrueAndApprovalStatus(String id, String approvalStatus);
    List<ShopProduct> findByPublishedTrueAndApprovalStatusOrderByFeaturedAscCreatedAtDesc(String approvalStatus);
    Page<ShopProduct> findByOwnerId(Long ownerId, Pageable pageable);
    List<ShopProduct> findByOwnerId(Long ownerId);
    java.util.Optional<ShopProduct> findByIdAndOwnerId(String id, Long ownerId);
    long countByOwnerId(Long ownerId);
    long countByPublishedTrueAndApprovalStatus(String approvalStatus);
    @Query("select p from ShopProduct p where (:keyword = '' or lower(p.name) like lower(concat('%', :keyword, '%')) or lower(p.origin) like lower(concat('%', :keyword, '%'))) and (:category = '' or p.category = :category) and (:published is null or p.published = :published) and (:source = '' or (:source = 'ADMIN' and p.ownerId is null) or (:source = 'FARMER' and p.ownerId is not null))")
    Page<ShopProduct> search(@Param("keyword") String keyword, @Param("category") String category, @Param("published") Boolean published, @Param("source") String source, Pageable pageable);

    /** 保留旧方法签名，避免其他业务代码或测试调用时必须同步修改。 */
    default Page<ShopProduct> search(String keyword, String category, Boolean published, Pageable pageable) {
        return search(keyword, category, published, "", pageable);
    }
}

