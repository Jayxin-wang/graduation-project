package com.hefengji.catalog;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 请求白名单避免客户端覆盖商品编号与审计时间；金额用 BigDecimal 避免浮点写库误差。 */
public final class CatalogDtos {
    private CatalogDtos() {}
    public record ProductInput(
            @NotBlank @Size(max = 80) String name, @NotBlank @Size(max = 20) String category,
            @NotBlank @Size(max = 80) String origin, @NotBlank @Size(max = 200) String description,
            @NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal price,
            @NotBlank @Size(max = 30) String unit, @NotNull @Size(max = 30) String badge,
            @Size(max = 1000) String image, @Min(0) @Max(9999) int featured, boolean published,
            @Size(max = 8) List<@NotBlank @Size(max = 1000) String> images,
            @Min(0) @Max(999999) Integer stock, @Valid ProductProvenance provenance) {
        /** 兼容旧版只提交单张图片地址的调用方；新管理页面始终提交 images 数组。 */
        public ProductInput(String name, String category, String origin, String description,
                            BigDecimal price, String unit, String badge, String image,
                            int featured, boolean published) {
            this(name, category, origin, description, price, unit, badge, image, featured, published, null, 9999, null);
        }
    }
    public record ProductView(String id, String name, String category, String origin, String description,
                              BigDecimal price, String unit, String badge, String image, int featured,
                              boolean published, Instant updatedAt, Long ownerId, int stock, String approvalStatus, String reviewNote, List<String> images, Long salesQuantity, ProductProvenance provenance) {
        static ProductView of(ShopProduct p) {
            // 管理接口没有查询销量时返回 null；公开目录由下方重载填入真实汇总值。
            return of(p, null);
        }
        static ProductView of(ShopProduct p, Long salesQuantity) {
            return new ProductView(p.id, p.name, p.category, p.origin, p.description, p.price, p.unit, p.badge, p.image, p.featured, p.published, p.updatedAt, p.ownerId, p.stock, p.approvalStatus, p.reviewNote, p.images(), salesQuantity, p.provenance());
        }
    }
    /** published 沿用原审核接口字段名，仅代表“审核通过”，不会直接上架。 */
    public record ProductReviewInput(@NotNull Boolean published, @Size(max = 300) String note) {}
    public record ContentInput(@NotBlank @Size(max = 120) String announcement,
                               @NotBlank @Size(max = 80) String heroTitle,
                               @NotBlank @Size(max = 200) String heroSubtitle) {}
    public record ContentView(String announcement, String heroTitle, String heroSubtitle, Instant updatedAt) {
        static ContentView of(SiteContent c) { return new ContentView(c.announcement, c.heroTitle, c.heroSubtitle, c.updatedAt); }
    }
    public record CatalogResponse(List<ProductView> products, ContentView content) {}
    public record PageView<T>(List<T> items, long total, int page, int size) {}

}

