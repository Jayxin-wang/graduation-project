package com.hefengji.farmer;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface ShopOrderRepository extends JpaRepository<ShopOrder, Long> {
    /** 主订单是支付、取消、发货与收货的同一把事务锁，防止并发重复扣减或错误跳转状态。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from ShopOrder o where o.id = :id")
    Optional<ShopOrder> lockById(@Param("id") Long id);
    java.util.List<ShopOrder> findByBuyerIdOrderByIdAsc(Long buyerId);
    Optional<ShopOrder> findByIdAndBuyerId(Long id, Long buyerId);
    /** 部分发货按明细筛选；买家删除的记录不再出现在任何买家分类。 */
    @Query("select o from ShopOrder o where o.buyerId = :buyerId and o.status not like 'DELETED_%' and (:status = 'ALL' or (:status = 'AFTER_SALE' and o.status in ('CANCELLED', 'REFUNDED')) or (:status not in ('PAID', 'SHIPPED', 'AFTER_SALE') and o.status = :status) or (:status in ('PAID', 'SHIPPED') and exists (select i.id from FarmerOrderItem i where i.orderId = o.id and i.status = :status)))")
    Page<ShopOrder> buyerPage(@Param("buyerId") Long buyerId, @Param("status") String status, Pageable pageable);
    /** 角标只统计当前买家的未删除订单，不加载商品及订单明细。 */
    @Query("select count(o) from ShopOrder o where o.buyerId = :buyerId and o.status not like 'DELETED_%' and (:status = 'ALL' or (:status = 'AFTER_SALE' and o.status in ('CANCELLED', 'REFUNDED')) or (:status not in ('PAID', 'SHIPPED', 'AFTER_SALE') and o.status = :status) or (:status in ('PAID', 'SHIPPED') and exists (select i.id from FarmerOrderItem i where i.orderId = o.id and i.status = :status)))")
    long countBuyerStatus(@Param("buyerId") Long buyerId, @Param("status") String status);
    /** 同一订单可有多件待评价商品；只要仍有一件未评价就保留在此分类。 */
    @Query(value = "SELECT o.* FROM shop_orders o WHERE o.buyer_id=:buyerId AND o.status NOT LIKE 'DELETED_%' AND EXISTS (SELECT 1 FROM shop_order_items i WHERE i.order_id=o.id AND i.item_status='COMPLETED' AND (i.farmer_id IS NULL OR i.farmer_id<>:buyerId) AND NOT EXISTS (SELECT 1 FROM product_comments c WHERE c.order_item_id=i.id)) ORDER BY o.created_at DESC,o.id DESC", countQuery = "SELECT COUNT(*) FROM shop_orders o WHERE o.buyer_id=:buyerId AND o.status NOT LIKE 'DELETED_%' AND EXISTS (SELECT 1 FROM shop_order_items i WHERE i.order_id=o.id AND i.item_status='COMPLETED' AND (i.farmer_id IS NULL OR i.farmer_id<>:buyerId) AND NOT EXISTS (SELECT 1 FROM product_comments c WHERE c.order_item_id=i.id))", nativeQuery = true)
    Page<ShopOrder> buyerPendingReviewPage(@Param("buyerId") Long buyerId, Pageable pageable);
    @Query(value = "SELECT COUNT(*) FROM shop_orders o WHERE o.buyer_id=:buyerId AND o.status NOT LIKE 'DELETED_%' AND EXISTS (SELECT 1 FROM shop_order_items i WHERE i.order_id=o.id AND i.item_status='COMPLETED' AND (i.farmer_id IS NULL OR i.farmer_id<>:buyerId) AND NOT EXISTS (SELECT 1 FROM product_comments c WHERE c.order_item_id=i.id))", nativeQuery = true)
    long countBuyerPendingReviews(@Param("buyerId") Long buyerId);
    /** 按订单明细归属筛选，混合订单按所选归属显示；不依赖商品当前的拥有者。 */
    @Query("select o from ShopOrder o where exists (select i.id from FarmerOrderItem i where i.orderId = o.id and ((:source = 'OFFICIAL' and i.farmerId is null) or (:source = 'FARMER' and i.farmerId is not null)) and (:status = 'ALL' or (:status = 'AFTER_SALE' and i.status in ('CANCELLED', 'REFUNDED')) or i.status = :status))")
    Page<ShopOrder> adminPage(@Param("source") String source, @Param("status") String status, Pageable pageable);
    /** 平台后台保留履约历史，且仅查询至少含一项平台自营商品的订单。 */
    @Query("select o from ShopOrder o where exists (select i.id from FarmerOrderItem i where i.orderId = o.id and i.farmerId is null and (:status = 'ALL' or i.status = :status))")
    Page<ShopOrder> platformPage(@Param("status") String status, Pageable pageable);
}
