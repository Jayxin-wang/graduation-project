package com.hefengji.shopping;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 收藏和购物袋接口的请求/返回白名单；商品价格始终以后端商品表为准。 */
public final class ShoppingDtos {
    private ShoppingDtos() {}
    public record ItemRequest(@NotNull @Size(max = 48) String productId,
                              @Min(1) @Max(999) Integer quantity,
                              Boolean selected) {}
    public record UpdateRequest(@NotNull @Positive Long expectedUserId,
                                @NotNull @Size(max = 200) List<@Valid ItemRequest> items,
                                @Size(max = 200) Map<String, CartItem> expectedCart,
                                @Size(max = 200) List<@NotNull @Size(max = 48) String> expectedFavorites) {}
    public record Snapshot(Long ownerId, List<String> favoriteIds,
                           Map<String, CartItem> cart, Instant updatedAt) {}
    public record CartItem(int quantity, boolean selected) {}
    public record FavoriteResponse(Long ownerId, List<String> favoriteIds, Instant updatedAt) {}
    public record CartResponse(Long ownerId, Map<String, CartItem> items, Instant updatedAt) {}
    public record ProductCheck(String id, BigDecimal price) {}
}
