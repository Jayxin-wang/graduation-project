package com.hefengji.farmer;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;

public interface FarmerOrderItemRepository extends JpaRepository<FarmerOrderItem, Long> {
    /** 公开商品销量投影：只返回商品编号和数量，不暴露订单或买家资料。 */
    interface ProductSalesQuantity {
        String getProductId();
        long getSalesQuantity();
    }

    // 一次汇总本次公开商品的销量，避免每个商品各查一次；统计口径与农户面板一致。
    // 已退款、已取消和未付款明细不在这三个状态中，因此不会被计入。
    @org.springframework.data.jpa.repository.Query("""
            select i.productId as productId, sum(i.quantity) as salesQuantity
            from FarmerOrderItem i
            where i.productId in :productIds and i.status in ('PAID', 'SHIPPED', 'COMPLETED')
            group by i.productId
            """)
    List<ProductSalesQuantity> sumSalesByProductIds(
            @org.springframework.data.repository.query.Param("productIds") Collection<String> productIds);

    List<FarmerOrderItem> findByOrderIdOrderByIdAsc(Long orderId);
    /** 写事务使用锁定读取，确保 MySQL 可重复读隔离级别下也能读取等待主订单锁后的最新状态。 */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select i from FarmerOrderItem i where i.orderId = :orderId order by i.id asc")
    List<FarmerOrderItem> lockByOrderId(@org.springframework.data.repository.query.Param("orderId") Long orderId);
    // 只先读订单编号，不提前加载明细实体，等待主订单锁后再读取最新明细。
    @org.springframework.data.jpa.repository.Query("select i.orderId from FarmerOrderItem i where i.id = :id and i.farmerId = :farmerId")
    Optional<Long> orderIdForFarmer(@org.springframework.data.repository.query.Param("id") Long id,
                                   @org.springframework.data.repository.query.Param("farmerId") Long farmerId);
    List<FarmerOrderItem> findByFarmerId(Long farmerId);
    List<FarmerOrderItem> findByFarmerIdAndOrderIdIn(Long farmerId, List<Long> orderIds);
    /** 农户订单页按主订单聚合前的稳定排序；服务层随后按 orderId 合并成子订单。 */
    List<FarmerOrderItem> findByFarmerIdOrderByCreatedAtDescIdDesc(Long farmerId);
    Page<FarmerOrderItem> findByFarmerId(Long farmerId, Pageable pageable);
    Optional<FarmerOrderItem> findByIdAndFarmerId(Long id, Long farmerId);
}
