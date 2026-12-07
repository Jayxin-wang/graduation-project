package com.hefengji.address;

import com.hefengji.auth.Account;
import jakarta.persistence.*;
import java.time.Instant;

/** 一条收货地址对应一位普通用户。与 users.region（个人所在地区）分开存储。 */
@Entity
@Table(name = "user_addresses", indexes = @Index(name = "idx_addresses_user", columnList = "user_id"))
public class DeliveryAddress {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    // 关联仅供服务端识别归属，不将 Account 实体或密码字段返回前端。
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false) Account user;
    @Column(nullable = false, length = 30) String recipient;
    @Column(nullable = false, length = 11) String phone;
    @Column(nullable = false, length = 40) String province;
    @Column(nullable = false, length = 40) String city;
    @Column(nullable = false, length = 40) String district;
    @Column(name = "detail_address", nullable = false, length = 160) String detailAddress;
    @Column(nullable = false, length = 10) String label = "";
    @Column(name = "is_default", nullable = false) boolean defaultAddress;
    @Column(name = "created_at", nullable = false, updatable = false) Instant createdAt;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
}
