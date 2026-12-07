package com.hefengji.farmer;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** 订单主表；买家提交订单后，明细表按农户拆分，便于各农户独立发货。 */
@Entity
@Table(name = "shop_orders")
public class ShopOrder {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(name = "buyer_id", nullable = false) Long buyerId;
    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2) BigDecimal totalAmount;
    @Column(nullable = false, length = 20) String status;
    @Column(nullable = false, length = 30) String recipient;
    @Column(nullable = false, length = 11) String phone;
    @Column(nullable = false, length = 200) String address;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
    protected ShopOrder() {}
}
