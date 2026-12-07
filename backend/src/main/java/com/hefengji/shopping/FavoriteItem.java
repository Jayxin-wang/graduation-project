package com.hefengji.shopping;

import com.hefengji.auth.Account;
import jakarta.persistence.*;
import java.time.Instant;

/** 一个用户对一个商品最多一条收藏记录，账号和商品联合主键防止重复。 */
@Entity
@Table(name = "user_favorites")
@IdClass(FavoriteItemId.class)
public class FavoriteItem {
    @Id @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id") Account user;
    @Id @Column(name = "product_id", length = 48, nullable = false) String productId;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    protected FavoriteItem() {}
}
