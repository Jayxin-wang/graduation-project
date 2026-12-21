package com.hefengji.farmer;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 订单只接收收货信息和购物袋快照；价格、金额、归属与状态由服务端决定。 */
public final class OrderDtos {
    private OrderDtos() {}
    // 旧版 Web 不传 expectedPrice。它只用于拒绝过期报价，绝不参与订单计价。
    public record Selection(@NotBlank @Size(max = 48) String productId, @Min(1) @Max(999) int quantity,
                            @PositiveOrZero @Digits(integer = 8, fraction = 2) BigDecimal expectedPrice) {}
    public record CreateRequest(@NotNull @Positive Long expectedUserId,
                                @NotBlank @Size(max = 30) String recipient,
                                @NotBlank @Pattern(regexp = "^1[0-9]{10}$") String phone,
                                @NotBlank @Size(max = 200) String address,
                                @NotEmpty @Size(max = 100) List<@NotNull @Valid Selection> items) {}
    /** 只确认买家明确勾选的订单明细；不接受省略编号后默认整单收货。 */
    public record ReceiptRequest(@NotNull @Positive Long expectedUserId,
                                 @NotEmpty(message = "请至少选择一件已发货商品") @Size(max = 100)
                                 List<@NotNull @Positive Long> itemIds) {}
    public record ActionRequest(@NotNull @Positive Long expectedUserId) {}
    public record AddressRequest(@NotNull @Positive Long expectedUserId,
                                 @NotBlank @Size(max = 30) String recipient,
                                 @NotBlank @Pattern(regexp = "^1[0-9]{10}$") String phone,
                                 @NotBlank @Size(max = 200) String address) {}
    public record ShipmentRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9-]{4,50}$", message = "物流单号需为4至50位字母、数字或连字符") String trackingNumber) {}
    /** expectedAdminId 仅防止跨标签页切换身份的旧表单提交，权限以服务器Cookie为准。 */
    public record InterventionRequest(@NotNull @Positive Long expectedAdminId,
                                     @NotBlank(message = "请填写介入售后的原因") @Size(max = 500, message = "介入原因最多500字") String reason) {}
    public record InterventionView(Long orderId, Long adminId, String adminName, String reason, Instant createdAt, String status) {}
    public record CountsView(Long buyerId, long all, long unpaid, long unshipped, long unreceived, long unreviewed, long afterSale) {}
    public record DeleteResponse(Long id, Long buyerId, String message) {}
    public record AfterSaleView(Long orderId, Long buyerId, String status, BigDecimal refundAmount,
                                Instant processedAt, String reason, boolean mockRefund) {}
    public record ItemView(Long id, String productId, String productName, String image, String unit,
                           BigDecimal price, int quantity, BigDecimal amount, Long farmerId,
                           String status, String trackingNumber, Instant shippedAt, Long reviewId, boolean reviewed, boolean canReview) {}
    /** 买家视角的物流分组；同一农户的多个商品通常对应一个包裹和一个物流单号。 */
    public record ShipmentView(String trackingNumber, Instant shippedAt, List<ItemView> items) {}
    public record ShipmentGroupView(Long farmerId, String merchantName, String status,
                                    BigDecimal amount, boolean canReceive, List<ItemView> items,
                                    List<ShipmentView> shipments) {}
    public record OrderView(Long id, Long buyerId, BigDecimal totalAmount, String status, String recipient,
                            String phone, String address, Instant createdAt, Instant updatedAt,
                             boolean mockPayment, List<ItemView> items, List<ShipmentGroupView> shipmentGroups,
                             List<InterventionView> interventions) {}
    public record PageView(List<OrderView> items, long total, int page, int size, boolean interventionAvailable) {}
    public record Capabilities(boolean mockPayment, String version) {}
}
