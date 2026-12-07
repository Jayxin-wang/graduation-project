package com.hefengji.farmer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 概览专用聚合查询：数据库先汇总，不加载订单实体和买家资料。
 * ownerId 为 null 仅供管理员使用；农户端必须传入服务器认证的当前用户编号。
 * 订单归属取下单时的 farmer_id 快照，不受商品转移、改名或删除影响。
 */
public interface OverviewAnalyticsRepository extends Repository<FarmerOrderItem, Long> {
    interface SalesTotal {
        long getOrderCount(); Long getQuantity(); BigDecimal getAmount();
    }
    interface DailySale {
        Long getOrderId(); Instant getCreatedAt(); Long getQuantity(); BigDecimal getAmount();
    }
    interface CountRow {
        String getCode(); long getCount();
    }
    interface RankingRow {
        String getId(); String getName(); Long getQuantity(); BigDecimal getAmount();
    }

    // 有效销售额按明细单价乘以件数计算，不累加含其他农户商品的主订单金额。
    @Query("""
            select count(distinct i.orderId) as orderCount, sum(i.quantity) as quantity,
                   sum(i.price * i.quantity) as amount
            from FarmerOrderItem i
            where (:ownerId is null or i.farmerId = :ownerId)
              and i.status in ('PAID', 'SHIPPED', 'COMPLETED')
            """)
    SalesTotal totals(@Param("ownerId") Long ownerId);

    // 只查询最近 7/30 天，再由服务层按北京时间分组并补齐无销售的日期。
    @Query("""
            select i.orderId as orderId, i.createdAt as createdAt,
                   sum(i.quantity) as quantity, sum(i.price * i.quantity) as amount
            from FarmerOrderItem i
            where (:ownerId is null or i.farmerId = :ownerId)
              and i.status in ('PAID', 'SHIPPED', 'COMPLETED')
              and i.createdAt >= :start and i.createdAt < :end
            group by i.orderId, i.createdAt
            """)
    List<DailySale> dailySales(@Param("ownerId") Long ownerId, @Param("start") Instant start, @Param("end") Instant end);

    /**
     * 每个主订单在当前统计范围中只计一次，先推导状态再分组计数。
     * 管理员合并整个平台同一主订单的明细；农户只合并自己的明细。
     * 同时含待发货和已发货或完成明细时，归为“部分发货”。
     * 买家从个人列表删除订单，不会清除经营统计中的历史记录。
     * 使用 MySQL 与 H2 都支持的 CASE 和派生表，不依赖数据库服务器时区。
     */
    @Query(value = """
            select s.order_status as code, count(*) as count from (
                select case
                    when sum(case when i.item_status = 'REFUNDED' then 1 else 0 end) = count(*) then 'REFUNDED'
                    when sum(case when i.item_status = 'CANCELLED' then 1 else 0 end) = count(*) then 'CANCELLED'
                    when sum(case when i.item_status = 'UNPAID' then 1 else 0 end) > 0 then 'UNPAID'
                    when sum(case when i.item_status = 'PAID' then 1 else 0 end) > 0
                     and sum(case when i.item_status in ('SHIPPED', 'COMPLETED') then 1 else 0 end) > 0 then 'PARTIAL_SHIPPED'
                    when sum(case when i.item_status = 'PAID' then 1 else 0 end) > 0 then 'PAID'
                    when sum(case when i.item_status = 'SHIPPED' then 1 else 0 end) > 0 then 'SHIPPED'
                    when sum(case when i.item_status = 'COMPLETED' then 1 else 0 end) > 0 then 'COMPLETED'
                    else 'AFTER_SALE' end as order_status
                from shop_order_items i
                where (:ownerId is null or i.farmer_id = :ownerId)
                group by i.order_id
            ) s group by s.order_status
            """, nativeQuery = true)
    List<CountRow> orderStatuses(@Param("ownerId") Long ownerId);

    // 统计当前商品档案，含在售、下架、审核中商品；此处数量不是销量。
    @Query("""
            select p.category as code, count(p) as count from ShopProduct p
            where (:ownerId is null or p.ownerId = :ownerId) group by p.category
            """)
    List<CountRow> categories(@Param("ownerId") Long ownerId);

    // 按商品编号聚合避免改名产生重复排行，显示订单保存的商品名称快照。
    @Query("""
            select i.productId as id, max(i.productName) as name,
                   sum(i.quantity) as quantity, sum(i.price * i.quantity) as amount
            from FarmerOrderItem i
            where (:ownerId is null or i.farmerId = :ownerId)
              and i.status in ('PAID', 'SHIPPED', 'COMPLETED')
            group by i.productId
            order by sum(i.quantity) desc, sum(i.price * i.quantity) desc, i.productId asc
            """)
    List<RankingRow> topProducts(@Param("ownerId") Long ownerId, Pageable pageable);
}
