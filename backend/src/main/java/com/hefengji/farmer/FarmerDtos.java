package com.hefengji.farmer;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import com.hefengji.catalog.ProductProvenance;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 农户端与管理员审核接口的请求、响应白名单。 */
public final class FarmerDtos {
    private FarmerDtos() {}

    /** Request and response DTOs for farmer applications, products, orders, and reviews. */
    public record ApplyRequest(
            @NotBlank @Size(max = 80) String applicantName,
            @NotBlank @Pattern(regexp = "^1[0-9]{10}$") String contactPhone,
            @NotBlank @Size(max = 120) String villageTown,
            @NotBlank @Size(max = 120) String baseName,
            @NotBlank @Size(max = 200) String baseAddress,
            @NotBlank @Size(max = 200) String productTypes,
            @NotBlank @Size(max = 500) String baseIntro,
            @Size(max = 1000) String identityImage,
            @Size(max = 1000) String baseImage,
            @NotBlank @Size(max = 500) String applicationNote,
            @Size(max = 8) List<@NotBlank @Size(max = 1000) String> identityImages,
            @Size(max = 8) List<@NotBlank @Size(max = 1000) String> baseImages,
            @Size(max = 8) List<@NotBlank @Size(max = 1000) String> operationImages,
            // primitive boolean 缺失或为 false 时校验失败，不能绕过前端勾选提交申请。
            @AssertTrue(message = "请先阅读并同意《禾风集农户入驻服务协议》") boolean agreed) {}

    public record ApplicationView(Long id, Long userId, String applicantName, String contactPhone,
                                  String villageTown, String baseName, String baseAddress, String productTypes,
                                  String baseIntro, String identityImage, String baseImage, String applicationNote,
                                  List<String> identityImages, List<String> baseImages, List<String> operationImages,
                                  String status, String reviewNote, Instant createdAt, Instant reviewedAt,
                                  String farmerName, String intro) {
        static ApplicationView of(FarmerApplication value) {
            return new ApplicationView(value.id, value.userId,
                    value.applicantName == null || value.applicantName.isBlank() ? value.farmerName : value.applicantName,
                    value.contactPhone,
                    value.villageTown == null ? "" : value.villageTown,
                    value.baseName == null || value.baseName.isBlank() ? value.farmerName : value.baseName,
                    value.baseAddress == null ? "" : value.baseAddress,
                    value.productTypes == null ? "" : value.productTypes,
                    value.baseIntro == null || value.baseIntro.isBlank() ? value.intro : value.baseIntro,
                    value.identityImage == null ? "" : value.identityImage,
                    value.baseImage == null ? "" : value.baseImage,
                    value.applicationNote == null ? "" : value.applicationNote,
                    imageList(value.identityImages, value.identityImage),
                    imageList(value.baseImages, value.baseImage),
                    imageList(value.operationImages, ""),
                    value.status, value.reviewNote, value.createdAt, value.reviewedAt,
                    value.farmerName, value.intro);
        }

        private static List<String> imageList(String packed, String legacy) {
            var result = new java.util.ArrayList<String>();
            // 数据库使用换行分隔合法 URL；URL 在保存前已经校验，不能含有原始换行。
            if (packed != null && !packed.isBlank()) {
                for (String value : packed.split("\\R")) {
                    if (value != null && !value.isBlank() && !result.contains(value.trim())) result.add(value.trim());
                }
            }
            if (result.isEmpty() && legacy != null && !legacy.isBlank()) result.add(legacy.trim());
            return List.copyOf(result);
        }
    }
    /** 能力标记让新版前端识别已升级的后端，避免多图请求被旧接口按单张处理。 */
    public record ApplicationResponse(ApplicationView application, int maxImagesPerGroup) {
        public ApplicationResponse(ApplicationView application) { this(application, 8); }
    }
    /** Farmer-editable store details; identity proof and application-only notes are intentionally excluded. */
    public record FarmerProfileRequest(
            @NotBlank @Size(max = 80) String applicantName,
            @NotBlank @Pattern(regexp = "^1[0-9]{10}$") String contactPhone,
            @NotBlank @Size(max = 120) String villageTown,
            @NotBlank @Size(max = 120) String baseName,
            @NotBlank @Size(max = 200) String baseAddress,
            @NotBlank @Size(max = 200) String productTypes,
            @NotBlank @Size(max = 500) String baseIntro,
            @Size(max = 500) String applicationNote,
            @NotNull @Size(min = 1, max = 8) List<@NotBlank @Size(max = 1000) String> baseImages) {}
    public record FarmerProfileView(String applicantName, String contactPhone, String villageTown,
                                    String baseName, String baseAddress, String productTypes,
                                    String baseIntro, String applicationNote, List<String> baseImages, Instant updatedAt) {
        static FarmerProfileView of(FarmerProfile value) {
            return new FarmerProfileView(value.applicantName, value.contactPhone, value.villageTown,
                    value.baseName, value.baseAddress, value.productTypes, value.baseIntro, value.applicationNote,
                    imageList(value.baseImages, ""), value.updatedAt);
        }
        static FarmerProfileView fromApplication(FarmerApplication value) {
            return new FarmerProfileView(
                    empty(value.applicantName) ? value.farmerName : value.applicantName,
                    value.contactPhone == null ? "" : value.contactPhone,
                    value.villageTown == null ? "" : value.villageTown,
                    empty(value.baseName) ? value.farmerName : value.baseName,
                    value.baseAddress == null ? "" : value.baseAddress,
                    value.productTypes == null ? "" : value.productTypes,
                    empty(value.baseIntro) ? value.intro : value.baseIntro,
                    value.applicationNote == null ? "" : value.applicationNote,
                    imageList(value.baseImages, value.baseImage), value.reviewedAt);
        }
        static FarmerProfileView fromAccount(com.hefengji.auth.Account account) {
            return new FarmerProfileView(account.farmerName(), account.farmerContact(), "",
                    account.farmerName(), "", "", account.farmerIntro(), "", List.of(), null);
        }
        private static boolean empty(String value) { return value == null || value.isBlank(); }
        private static List<String> imageList(String packed, String legacy) {
            var result = new java.util.ArrayList<String>();
            if (packed != null && !packed.isBlank()) {
                for (String value : packed.split("\\R")) {
                    if (value != null && !value.isBlank() && !result.contains(value.trim())) result.add(value.trim());
                }
            }
            if (result.isEmpty() && legacy != null && !legacy.isBlank()) result.add(legacy.trim());
            return List.copyOf(result);
        }
    }
    public record FarmerProfileUpdateResponse(FarmerProfileView profile, com.hefengji.auth.AuthDtos.UserView user) {}
    public record ImageUploadResponse(String url) {}
    public record ReviewRequest(@NotNull Boolean approved, @Size(max = 300) String note) {}
    /** 管理员必须填写撤销原因；本人放弃的验证字段由下方独立 DTO 接收。 */
    public record RevokeIdentityRequest(@NotBlank(message = "请填写驳回原因") @Size(max = 300) String note) {}
    /** 放弃身份必须同时提供当前密码和专用六位验证码，不能只靠前端确认弹窗。 */
    public record WithdrawIdentityRequest(
            @NotNull @Positive Long expectedUserId,
            @NotBlank @Size(max = 64) String currentPassword,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入六位验证码") String code) {}
    public record IdentityChangeResponse(com.hefengji.auth.AuthDtos.UserView user, ApplicationView application) {}

    public record ProductRequest(@NotBlank @Size(max = 80) String name,
                                 @NotBlank @Size(max = 20) String category,
                                 @NotBlank @Size(max = 80) String origin,
                                 @NotBlank @Size(max = 200) String description,
                                 @NotNull @DecimalMin("0.01") @DecimalMax("99999999.99") @Digits(integer = 8, fraction = 2) BigDecimal price,
                                 @NotBlank @Size(max = 30) String unit,
                                 @Size(max = 30) String badge,
                                 @Size(max = 1000) String image,
                                 @Min(0) @Max(999999) int stock,
                                 @Size(min = 1, max = 8) List<@NotBlank @Size(max = 1000) String> images,
                                 @Valid ProductProvenance provenance) {}
    public record ProductView(String id, String name, String category, String origin, String description,
                              BigDecimal price, String unit, String badge, String image, int stock,
                              boolean published, String approvalStatus, Instant updatedAt, String reviewNote, List<String> images, ProductProvenance provenance) {}
    /** 显式声明多图和溯源能力，防止旧后端忽略新字段却让前端误判保存成功。 */
    public record ProductPageView(List<ProductView> items, long total, int page, int size, int maxProductImages, boolean supportsProvenance, int provenanceVersion) {}
    public record PublicationRequest(@NotNull Boolean published) {}

    public record Statistics(long productCount, long orderCount, long salesQuantity, BigDecimal salesAmount) {}
    public record OrderView(Long orderId, Long itemId, String productId, String productName,
                            int quantity, BigDecimal price, BigDecimal lineAmount, String status,
                            String trackingNumber, String buyerNickname, String buyerPhone,
                            String recipient, String address, Instant createdAt, Instant shippedAt, List<OrderDtos.InterventionView> interventions) {}
    public record ShipmentRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9-]{4,50}$", message = "物流单号需为4至50位字母、数字或连字符") String trackingNumber) {}
    /**
     * 农户端的发货分组：一个主订单中，同一农户的所有商品组成一个子订单。
     * 同一组可以一次填写一个物流单号，也允许只给仍待发货的明细继续发货。
     */
    public record ShipmentItemView(Long itemId, String productId, String productName, String image,
                                   int quantity, BigDecimal price, BigDecimal lineAmount,
                                   String status, String trackingNumber, Instant shippedAt) {}
    public record ShipmentView(String trackingNumber, Instant shippedAt,
                               List<ShipmentItemView> items) {}
    public record ShipmentGroupView(Long orderId, Long farmerId, String buyerNickname,
                                    String buyerPhone, String recipient, String address,
                                    Instant createdAt, String status, BigDecimal amount,
                                    int totalQuantity, boolean canShip, List<ShipmentItemView> items,
                                    List<ShipmentView> shipments,
                                    List<OrderDtos.InterventionView> interventions) {}
    public record ShipmentGroupPageView(List<ShipmentGroupView> items, long total, int page, int size) {}
    /** 两端共用的评价展示字段。农户只读自家商品，管理员读取全平台；老评论无评分时保留 null。 */
    public record CommentView(Long id, String productId, String productName, String buyerNickname,
                              String content, String reply, Instant createdAt, Instant repliedAt,
                              String image, BigDecimal productRating, BigDecimal logisticsRating,
                              BigDecimal serviceRating, BigDecimal overallRating, List<String> images) {}
    public record ReplyRequest(@NotBlank @Size(max = 500) String reply) {}
    public record PageView<T>(List<T> items, long total, int page, int size) {}
}
