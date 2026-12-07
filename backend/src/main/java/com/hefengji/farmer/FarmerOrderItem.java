package com.hefengji.farmer;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** 订单明细冗余商品和买家快照，农户发货时无需依赖买家资料是否后来修改。 */
@Entity
@Table(name = "shop_order_items")
public class FarmerOrderItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(name = "order_id", nullable = false) Long orderId;
    @Column(name = "product_id", nullable = false, length = 48) String productId;
    @Column(name = "farmer_id") Long farmerId;
    @Column(name = "product_name", nullable = false, length = 80) String productName;
    @Column(nullable = false, precision = 10, scale = 2) BigDecimal price;
    @Column(nullable = false) int quantity;
    @Column(name = "item_status", nullable = false, length = 20) String status;
    @Column(name = "tracking_number", nullable = false, length = 50) String trackingNumber = "";
    @Column(name = "buyer_id", nullable = false) Long buyerId;
    @Column(name = "buyer_nickname", nullable = false, length = 40) String buyerNickname;
    @Column(name = "buyer_phone", nullable = false, length = 11) String buyerPhone;
    @Column(nullable = false, length = 30) String recipient;
    @Column(nullable = false, length = 200) String address;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "shipped_at") Instant shippedAt;
    protected FarmerOrderItem() {}
}
