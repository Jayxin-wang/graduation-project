package com.hefengji.shopping;

import com.hefengji.auth.Account;
import jakarta.persistence.*;
import java.time.Instant;

/** 购物袋行：数量和 selected 均按用户保存，未勾选商品仍然保留。 */
@Entity
@Table(name = "user_cart_items")
@IdClass(CartItemId.class)
public class CartItem {
    @Id @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "user_id") Account user;
    @Id @Column(name = "product_id", length = 48, nullable = false) String productId;
    @Column(nullable = false) int quantity;
    @Column(nullable = false) boolean selected = true;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
    public String productId() { return productId; }
    public int quantity() { return quantity; }
    public boolean selected() { return selected; }
    protected CartItem() {}
}
