package com.hefengji.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

/** 小禾苗只接受问题、商品上下文、受限历史和筛选条件，身份来自服务端会话，商品事实来自数据库。 */
public final class AiDtos {
    private AiDtos() {}

    public record HistoryMessage(
            @NotBlank @Pattern(regexp = "^(user|assistant)$") String role,
            @NotBlank @Size(max = 1800) String content) {}

    /** 空值代表不限制；不接收 SQL、用户编号或客户端自称的权限。 */
    public record SearchFilters(
            @Size(max = 20) String category, @Size(max = 80) String origin,
            @DecimalMin("0") @DecimalMax("99999999.99") BigDecimal minPrice,
            @DecimalMin("0") @DecimalMax("99999999.99") BigDecimal maxPrice,
            Boolean withProvenance, boolean favoritesOnly,
            @DecimalMin("0") @DecimalMax("5") BigDecimal minRating,
            @Pattern(regexp = "^(featured|priceAsc|priceDesc|rating)?$") String sort,
            @Size(max = 80) String keyword) {}

    public record ChatRequest(
            @NotBlank @Size(max = 600) String message,
            @Size(max = 8) List<@NotNull @Valid HistoryMessage> history,
            @Size(max = 80) String productId, @Valid SearchFilters filters) {
        public ChatRequest(String message, List<HistoryMessage> history, String productId) {
            this(message, history, productId, null);
        }
    }

    /** 卡片字段均来自数据库，模型不能提供链接、价格、图片或替换商品 ID。 */
    public record Recommendation(String id, String name, String category, String origin,
                                 BigDecimal price, String unit, String image, int stock,
                                 BigDecimal rating, long reviewCount, boolean hasProvenance, String reason) {}

    public record ChatResponse(String message, boolean configured, String model,
                               List<Recommendation> recommendations, List<String> filters,
                               long matchCount, boolean recommendationRequested) {
        public ChatResponse(String message, boolean configured, String model) {
            this(message, configured, model, List.of(), List.of(), 0, false);
        }
    }
}
