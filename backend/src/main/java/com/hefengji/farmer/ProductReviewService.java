package com.hefengji.farmer;

import com.hefengji.auth.ApiException;
import com.hefengji.auth.AuthDtos;
import com.hefengji.catalog.CatalogService;
import com.hefengji.catalog.ProductRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** 收货评价：后端确认真实订单归属、收货状态、半星步长、图片归属及每件商品唯一评价。 */
@Service
public class ProductReviewService {
    private final ProductReviewRepository reviews;
    private final ShopOrderRepository orders;
    private final FarmerOrderItemRepository items;
    private final ProductRepository products;
    private final ReviewImageStorage images;
    public ProductReviewService(ProductReviewRepository reviews, ShopOrderRepository orders, FarmerOrderItemRepository items,
                                ProductRepository products, ReviewImageStorage images) {
        this.reviews = reviews; this.orders = orders; this.items = items; this.products = products; this.images = images;
    }
    @Transactional(readOnly = true)
    public ReviewDtos.Page publicPage(String productId, boolean withImages, int page, int size) {
        CatalogService.validatePage(page, size);
        products.findById(productId).filter(value -> value.published() && "APPROVED".equals(value.approvalStatus()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在或已下架"));
        if (!reviews.ready()) return new ReviewDtos.Page(false, List.of(), 0, page, size, new ReviewDtos.Summary(0, 0, null, null, null, null));
        var summary = reviews.summary(productId);
        return new ReviewDtos.Page(true, reviews.publicPage(productId, withImages, page, size).stream().map(this::view).toList(),
                withImages ? summary.withImagesCount() : summary.count(), page, size, summary);
    }
    @Transactional(readOnly = true)
    public ReviewDtos.OwnList own(AuthDtos.UserView user, Long orderId) {
        ownOrder(user, orderId);
        boolean available = reviews.ready();
        return new ReviewDtos.OwnList(available, user.id(), orderId, available ? reviews.ownReviews(orderId, user.id()).stream()
                .map(row -> new ReviewDtos.Owned(row.orderItemId(), view(row))).toList() : List.of());
    }
    @Transactional
    public ReviewDtos.Created submit(AuthDtos.UserView user, Long orderId, Long itemId, ReviewDtos.Input input) {
        requireReady(); requireIdentity(user, input.expectedUserId());
        // 订单支付、发货、收货与评价共用主订单锁；锁后重读明细，不能通过并发请求重复评价。
        ShopOrder order = orders.lockById(orderId).filter(value -> value.buyerId.equals(user.id()) && !value.status.startsWith("DELETED_"))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "订单不存在或不属于当前账号"));
        FarmerOrderItem item = items.lockByOrderId(order.id).stream().filter(value -> value.id.equals(itemId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "订单商品不存在"));
        validateItem(user, item);
        validateScore(input.productRating()); validateScore(input.logisticsRating()); validateScore(input.serviceRating());
        String content = input.content() == null ? "" : input.content().strip();
        if (content.isBlank() || content.length() > 500) throw bad("请填写 1 至 500 字的评价");
        List<String> pictures = input.images() == null ? List.of() : List.copyOf(input.images());
        if (pictures.size() > 6 || new HashSet<>(pictures).size() != pictures.size()) throw bad("每条评价最多 6 张不重复图片");
        for (String image : pictures) if (!images.ownedImageExists(image, user.id())) throw bad("评价图片无效、已丢失或不属于当前账号，请重新上传");
        BigDecimal overall = input.productRating().add(input.logisticsRating()).add(input.serviceRating()).divide(BigDecimal.valueOf(3), 2, RoundingMode.HALF_UP);
        var saved = reviews.insert(item, user.nickname() == null ? "禾风集用户" : user.nickname(), input, overall, pictures);
        return new ReviewDtos.Created(user.id(), orderId, itemId, view(saved));
    }
    @Transactional(readOnly = true)
    public ReviewDtos.Uploaded upload(AuthDtos.UserView user, Long orderId, Long itemId, Long expectedUserId, MultipartFile file) {
        eligible(user, orderId, itemId, expectedUserId);
        return new ReviewDtos.Uploaded(user.id(), itemId, images.store(user.id(), file));
    }
    @Transactional(readOnly = true)
    public void removePendingImage(AuthDtos.UserView user, Long orderId, Long itemId, Long expectedUserId, String url) {
        requireReady(); requireIdentity(user, expectedUserId); ownOrder(user, orderId);
        if (!items.findByOrderIdOrderByIdAsc(orderId).stream().anyMatch(value -> value.id.equals(itemId))) throw bad("订单商品不存在");
        if (!images.ownedImageExists(url, user.id())) throw new ApiException(HttpStatus.NOT_FOUND, "图片不存在");
        if (reviews.imagePublished(url)) throw new ApiException(HttpStatus.CONFLICT, "已发布的评价图片不能从上传草稿中删除");
        images.remove(url);
    }
    public byte[] publicImage(String filename) {
        String url = ReviewImageStorage.PREFIX + filename;
        // 上传草稿不能公开读取；只有成功发布到评价中的照片可供访客浏览。
        if (!reviews.ready() || !ReviewImageStorage.validUrl(url) || !reviews.imagePublished(url)) throw new ApiException(HttpStatus.NOT_FOUND, "没有找到该评价图片");
        return images.read(filename);
    }
    private void eligible(AuthDtos.UserView user, Long orderId, Long itemId, Long expected) {
        requireReady(); requireIdentity(user, expected); ownOrder(user, orderId);
        var item = items.findByOrderIdOrderByIdAsc(orderId).stream().filter(value -> value.id.equals(itemId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "订单商品不存在"));
        validateItem(user, item);
    }
    private void validateItem(AuthDtos.UserView user, FarmerOrderItem item) {
        if (!item.buyerId.equals(user.id())) throw new ApiException(HttpStatus.FORBIDDEN, "只能评价自己购买的商品");
        if (!"COMPLETED".equals(item.status)) throw new ApiException(HttpStatus.CONFLICT, "请先确认收货后再评价");
        if (Objects.equals(item.farmerId, user.id())) throw new ApiException(HttpStatus.FORBIDDEN, "不能评价自家商品");
        if (reviews.existsForItem(item.id)) throw new ApiException(HttpStatus.CONFLICT, "这件订单商品已经评价，请勿重复提交");
    }
    private ShopOrder ownOrder(AuthDtos.UserView user, Long id) {
        requireIdentity(user, user == null ? null : user.id());
        return orders.findByIdAndBuyerId(id, user.id()).filter(value -> !value.status.startsWith("DELETED_"))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "订单不存在或不属于当前账号"));
    }
    private void requireReady() { if (!reviews.ready()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "评价数据表尚未升级，请先运行 scripts/Enable-Reviews.ps1"); }
    private void requireIdentity(AuthDtos.UserView user, Long expected) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录");
        if (!user.id().equals(expected)) throw new ApiException(HttpStatus.CONFLICT, "账号已切换，请重新打开评价窗口");
    }
    private void validateScore(BigDecimal value) {
        if (value == null || value.compareTo(new BigDecimal("0.5")) < 0 || value.compareTo(new BigDecimal("5")) > 0
                || value.multiply(BigDecimal.valueOf(2)).stripTrailingZeros().scale() > 0) throw bad("三项评分须为 0.5 至 5 分，支持每次半星");
    }
    private ReviewDtos.View view(ProductReviewRepository.Row row) {
        String name = row.nickname() == null || row.nickname().isBlank() ? "禾风集用户" : row.nickname().strip();
        String masked = new String(Character.toChars(name.codePointAt(0))) + "***";
        return new ReviewDtos.View(row.id(), masked, row.content(), row.productRating(), row.logisticsRating(), row.serviceRating(),
                row.overallRating(), row.images(), row.createdAt(), row.reply(), row.repliedAt());
    }
    private static ApiException bad(String message) { return new ApiException(HttpStatus.BAD_REQUEST, message); }
}