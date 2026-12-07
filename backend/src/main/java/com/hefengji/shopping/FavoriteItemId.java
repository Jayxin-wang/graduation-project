package com.hefengji.shopping;
import java.io.Serializable;
import java.util.Objects;
/** 收藏联合主键。 */
public class FavoriteItemId implements Serializable {
    Long user; String productId;
    public FavoriteItemId() {}
    public FavoriteItemId(Long user, String productId) { this.user = user; this.productId = productId; }
    @Override public boolean equals(Object value) { if (this == value) return true; if (!(value instanceof FavoriteItemId other)) return false; return Objects.equals(user, other.user) && Objects.equals(productId, other.productId); }
    @Override public int hashCode() { return Objects.hash(user, productId); }
}
