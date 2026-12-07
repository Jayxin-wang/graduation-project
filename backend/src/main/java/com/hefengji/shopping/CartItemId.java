package com.hefengji.shopping;
import java.io.Serializable;
import java.util.Objects;
/** 购物袋联合主键。 */
public class CartItemId implements Serializable {
    Long user; String productId;
    public CartItemId() {}
    public CartItemId(Long user, String productId) { this.user = user; this.productId = productId; }
    @Override public boolean equals(Object value) { if (this == value) return true; if (!(value instanceof CartItemId other)) return false; return Objects.equals(user, other.user) && Objects.equals(productId, other.productId); }
    @Override public int hashCode() { return Objects.hash(user, productId); }
}
