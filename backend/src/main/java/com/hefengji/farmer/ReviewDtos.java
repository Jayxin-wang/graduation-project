package com.hefengji.farmer;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** 买家提交白名单与公开评价视图；公开接口不返回买家编号、手机号、地址和订单编号。 */
public final class ReviewDtos {
    private ReviewDtos() {}
    public record Input(@NotNull @Positive Long expectedUserId,
                        @NotNull @DecimalMin("0.5") @DecimalMax("5.0") @Digits(integer = 1, fraction = 1) BigDecimal productRating,
                        @NotNull @DecimalMin("0.5") @DecimalMax("5.0") @Digits(integer = 1, fraction = 1) BigDecimal logisticsRating,
                        @NotNull @DecimalMin("0.5") @DecimalMax("5.0") @Digits(integer = 1, fraction = 1) BigDecimal serviceRating,
                        @NotBlank(message = "请填写评价内容") @Size(max = 500) String content,
                        @Size(max = 6) List<@NotBlank @Size(max = 200) String> images) {}
    public record View(Long id, String author, String content, BigDecimal productRating,
                       BigDecimal logisticsRating, BigDecimal serviceRating, BigDecimal overallRating,
                       List<String> images, Instant createdAt, String reply, Instant repliedAt) {}
    public record Summary(long count, long withImagesCount, BigDecimal overallRating, BigDecimal productRating,
                          BigDecimal logisticsRating, BigDecimal serviceRating) {}
    public record Page(boolean available, List<View> items, long total, int page, int size, Summary summary) {}
    public record Owned(Long orderItemId, View review) {}
    public record OwnList(boolean available, Long buyerId, Long orderId, List<Owned> items) {}
    public record Created(Long buyerId, Long orderId, Long orderItemId, View review) {}
    public record Uploaded(Long buyerId, Long orderItemId, String url) {}
}