package com.hefengji.farmer;

import jakarta.persistence.*;
import java.time.Instant;

/** 用户评论及农户回复；农户只能更新 reply 字段。 */
@Entity
@Table(name = "product_comments")
public class ProductComment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(name = "product_id", nullable = false, length = 48) String productId;
    @Column(name = "farmer_id", nullable = true) Long farmerId;
    @Column(name = "buyer_id", nullable = false) Long buyerId;
    @Column(name = "product_name", nullable = false, length = 80) String productName;
    @Column(name = "buyer_nickname", nullable = false, length = 40) String buyerNickname;
    @Column(nullable = false, length = 500) String content;
    @Column(nullable = false, length = 500) String reply = "";
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "replied_at") Instant repliedAt;
    protected ProductComment() {}
}
