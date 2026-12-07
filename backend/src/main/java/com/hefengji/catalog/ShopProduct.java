package com.hefengji.catalog;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** 商品数据库实体：后台保存后，前台只读取 published=true 的商品。 */
@Entity @Table(name = "shop_products")
public class ShopProduct {
    @Id @Column(length = 48) String id;
    @Column(nullable = false, length = 80) String name;
    @Column(nullable = false, length = 20) String category;
    @Column(nullable = false, length = 80) String origin;
    @Column(nullable = false, length = 200) String description;
    @Column(nullable = false, precision = 10, scale = 2) BigDecimal price;
    @Column(nullable = false, length = 30) String unit;
    @Column(nullable = false, length = 30) String badge;
    @Column(nullable = false, length = 1000) String image;
    @Column(nullable = false) int featured;
    @Column(nullable = false) boolean published;
    @Column(name = "created_at", nullable = false) Instant createdAt;
    @Column(name = "updated_at", nullable = false) Instant updatedAt;
    @Column(name = "owner_id") Long ownerId;
    @Column(nullable = false) int stock = 0;
    @Column(name = "approval_status", nullable = false, length = 20) String approvalStatus = "APPROVED";
    // 只保存最近一次审核意见；驳回时必填，农户修改并重新提交后清空旧意见。
    @Column(name = "review_note", nullable = false, length = 300) String reviewNote = "";
    // 多图按顺序保存；image 继续保存第一张封面，兼容商城和旧商品数据。
    @Column(name = "images", nullable = false, columnDefinition = "TEXT") String images = "";
    public java.util.List<String> images() {
        if (images == null || images.isBlank()) return image == null || image.isBlank() ? java.util.List.of() : java.util.List.of(image);
        return java.util.Arrays.stream(images.split("\\R")).filter(value -> !value.isBlank()).toList();
    }
    public void setImages(java.util.List<String> values) {
        images = String.join("\n", values);
        image = values.isEmpty() ? "" : values.get(0);
    }
    // 与本商品同事务保存、同审核状态生效；SQL NULL 表示旧商品尚未填写。
    @Convert(converter = ProductProvenanceConverter.class)
    @Column(name = "provenance", columnDefinition = "TEXT")
    ProductProvenance provenance;
    public ProductProvenance provenance() { return provenance; }
    public void setProvenance(ProductProvenance value) { provenance = value; }
    public String reviewNote() { return reviewNote; }
    public void setReviewNote(String value) { reviewNote = value; }
    public String id() { return id; }
    public Long ownerId() { return ownerId; }
    public String approvalStatus() { return approvalStatus; }
    public boolean published() { return published; }
    public String name() { return name; }
    public String category() { return category; }
    public String origin() { return origin; }
    public String description() { return description; }
    public BigDecimal price() { return price; }
    public String unit() { return unit; }
    public String badge() { return badge; }
    public String image() { return image; }
    public int stock() { return stock; }
    public Instant updatedAt() { return updatedAt; }
    /** 取消未付款订单时释放预留库存；仅农户商品实行库存预留。 */
    public void restoreStock(int quantity) { stock += quantity; }
    public void decreaseStock(int quantity) { if (stock > 0) stock -= quantity; }
    public void setOwnerId(Long value) { ownerId = value; }
    public void setApprovalStatus(String value) { approvalStatus = value; }
    public void setPublished(boolean value) { published = value; }
    public void setUpdatedAt(Instant value) { updatedAt = value; }
    public void initializeFarmer(String value, Instant now) { id = value; createdAt = now; }
    public void updateFarmer(String valueName, String valueCategory, String valueOrigin, String valueDescription,
                             BigDecimal valuePrice, String valueUnit, String valueBadge, String valueImage,
                             int valueStock, Instant now) {
        name = valueName; category = valueCategory; origin = valueOrigin; description = valueDescription; price = valuePrice;
        unit = valueUnit; badge = valueBadge; image = valueImage; stock = valueStock; updatedAt = now;
    }
    public ShopProduct() {}
}

