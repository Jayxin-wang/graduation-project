package com.hefengji.farmer;

import com.hefengji.auth.*;
import com.hefengji.admin.AdminDtos;
import com.hefengji.catalog.*;
import com.hefengji.shopping.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 模拟交易服务：购物袋 → 待付款 → 模拟付款 → 发货 → 收货。
 * 不调用支付机构、不产生真实扣款；订单、明细、库存和状态均持久化。
 */
@Service
public class ShopOrderService {
    private static final Set<String> FILTERS = Set.of("ALL", "UNPAID", "PAID", "SHIPPED", "COMPLETED", "CANCELLED", "REFUNDED", "AFTER_SALE", "UNREVIEWED");
    private final AccountRepository accounts;
    private final CartItemRepository cart;
    private final ProductRepository products;
    private final ShopOrderRepository orders;
    private final FarmerOrderItemRepository items;
    private final OrderInterventionStorage interventions;
    private final ProductReviewRepository reviews;
    public ShopOrderService(AccountRepository accounts, CartItemRepository cart, ProductRepository products,
                            ShopOrderRepository orders, FarmerOrderItemRepository items, OrderInterventionStorage interventions, ProductReviewRepository reviews) {
        this.accounts = accounts; this.cart = cart; this.products = products; this.orders = orders; this.items = items; this.interventions = interventions; this.reviews = reviews;
    }

    @Transactional
    public OrderDtos.OrderView create(AuthDtos.UserView user, OrderDtos.CreateRequest request) {
        // 和购物袋写入共用用户行锁，确保读取、生成订单与移除已选项是一个原子过程。
        Account buyer = lockBuyer(user, request.expectedUserId());
        List<CartItem> selected = cart.findByUser_IdOrderByUpdatedAtDesc(user.id()).stream().filter(CartItem::selected)
                .sorted(Comparator.comparing(CartItem::productId)).toList();
        if (selected.isEmpty()) throw bad("请先勾选要结算的商品");
        Map<String, Integer> requested = new HashMap<>();
        for (OrderDtos.Selection value : request.items()) {
            if (requested.put(value.productId(), value.quantity()) != null) throw bad("结算商品不能重复");
        }
        Map<String, Integer> actual = selected.stream().collect(Collectors.toMap(CartItem::productId, CartItem::quantity));
        if (!requested.equals(actual)) throw conflict("购物袋已发生变化，请重新打开结算页面");
        OrderDtos.OrderView result = persistOrder(buyer, request);
        cart.deleteAll(selected);
        return result;
    }

    /** 详情页立即购买不读写购物袋，即使其中有同一商品也保留原数量、勾选状态。 */
    @Transactional
    public OrderDtos.OrderView buyNow(AuthDtos.UserView user, OrderDtos.CreateRequest request) {
        Account buyer = lockBuyer(user, request.expectedUserId());
        if (request.items().size() != 1) throw bad("立即购买只支持一种商品");
        return persistOrder(buyer, request);
    }

    private OrderDtos.OrderView persistOrder(Account buyer, OrderDtos.CreateRequest request) {
        // 两种结算入口共用商品锁、服务端定价、订单快照与预留库存。
        List<OrderDtos.Selection> selected = request.items().stream()
                .sorted(Comparator.comparing(OrderDtos.Selection::productId)).toList();
        Map<String, ShopProduct> locked = new LinkedHashMap<>();
        for (OrderDtos.Selection value : selected) {
            ShopProduct product = products.lockById(value.productId()).filter(p -> p.published() && "APPROVED".equals(p.approvalStatus()))
                    .orElseThrow(() -> bad("购物袋中存在已下架或待审核商品"));
            if (buyer.id().equals(product.ownerId())) throw conflict("农户不能购买自己的商品");
            if (value.expectedPrice() != null && product.price().compareTo(value.expectedPrice()) != 0)
                throw conflict("商品价格已变化，请返回重新确认：" + product.name());
            if (product.ownerId() != null && product.stock() < value.quantity()) throw conflict("商品库存不足：" + product.name());
            locked.put(product.id(), product);
        }
        ShopOrder order = new ShopOrder();
        order.buyerId = buyer.id(); order.status = "UNPAID"; order.recipient = request.recipient().trim();
        order.phone = request.phone(); order.address = request.address().trim();
        order.createdAt = Instant.now(); order.updatedAt = order.createdAt; order.totalAmount = BigDecimal.ZERO;
        orders.saveAndFlush(order);
        for (OrderDtos.Selection value : selected) {
            ShopProduct product = locked.get(value.productId());
            FarmerOrderItem item = new FarmerOrderItem();
            item.orderId = order.id; item.productId = product.id(); item.farmerId = product.ownerId();
            item.productName = product.name(); item.price = product.price(); item.quantity = value.quantity(); item.status = "UNPAID";
            item.buyerId = buyer.id(); item.buyerNickname = buyer.nickname();
            // 发货联系的是收货电话，不是买家的账号手机号。
            item.buyerPhone = order.phone; item.recipient = order.recipient; item.address = order.address; item.createdAt = order.createdAt;
            items.save(item);
            order.totalAmount = order.totalAmount.add(product.price().multiply(BigDecimal.valueOf(value.quantity())));
            if (order.totalAmount.compareTo(new BigDecimal("9999999999.99")) > 0) throw bad("订单金额超出单笔演示上限，请减少商品数量");
            // 现有平台商品 stock=0 沿用演示供应；农户商品预留真实库存，取消时释放。
            if (product.ownerId() != null) product.decreaseStock(value.quantity());
        }
        orders.save(order); items.flush();
        return view(order);
    }

    @Transactional(readOnly = true)
    public OrderDtos.PageView list(AuthDtos.UserView user, String status, int page, int size) {
        requireUser(user); CatalogService.validatePage(page, size);
        if (!FILTERS.contains(status)) throw bad("订单状态不正确");
        // 待评价由已收货明细与评价关联决定，不修改订单本身的履约状态。
        var result = "UNREVIEWED".equals(status) && reviews.ready()
                ? orders.buyerPendingReviewPage(user.id(), PageRequest.of(page, size))
                : orders.buyerPage(user.id(), "UNREVIEWED".equals(status) ? "COMPLETED" : status,
                    PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        return new OrderDtos.PageView(result.stream().map(this::view).toList(), result.getTotalElements(), page, size, interventions.ready());
    }
    @Transactional(readOnly = true)
    public OrderDtos.CountsView counts(AuthDtos.UserView user) {
        requireUser(user);
        return new OrderDtos.CountsView(user.id(), orders.countBuyerStatus(user.id(), "ALL"),
                orders.countBuyerStatus(user.id(), "UNPAID"), orders.countBuyerStatus(user.id(), "PAID"),
                orders.countBuyerStatus(user.id(), "SHIPPED"), reviews.ready() ? orders.countBuyerPendingReviews(user.id()) : orders.countBuyerStatus(user.id(), "COMPLETED"),
                orders.countBuyerStatus(user.id(), "AFTER_SALE"));
    }
    @Transactional(readOnly = true)
    public OrderDtos.OrderView detail(AuthDtos.UserView user, Long id) {
        requireUser(user);
        return view(visibleOrder(user, id));
    }

    @Transactional
    public OrderDtos.OrderView pay(AuthDtos.UserView user, Long id, OrderDtos.ActionRequest request) {
        ShopOrder order = ownedLocked(user, id, request.expectedUserId());
        if (Set.of("CANCELLED", "REFUNDED").contains(order.status)) throw conflict("订单已取消或退款，不能再次付款");
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        Set<String> currentOwnProductIds = products.findAllById(lines.stream().map(item -> item.productId).distinct().toList()).stream()
                .filter(product -> user.id().equals(product.ownerId()))
                .map(ShopProduct::id)
                .collect(Collectors.toSet());
        if (lines.stream().anyMatch(item -> user.id().equals(item.farmerId) || currentOwnProductIds.contains(item.productId))) {
            throw conflict("农户不能购买自己的商品");
        }
        // 重复点击或网络重试返回相同已付款订单，不重复扣库存、重复创建订单。
        if (!"UNPAID".equals(order.status)) return view(order);
        lines.forEach(item -> item.status = "PAID");
        updateStatus(order, lines);
        return view(order);
    }
    /** 未付款取消；已付款但整单未发货时，取消并完成模拟退款。 */
    @Transactional
    public OrderDtos.OrderView cancel(AuthDtos.UserView user, Long id, OrderDtos.ActionRequest request) {
        ShopOrder order = ownedLocked(user, id, request.expectedUserId());
        if (Set.of("CANCELLED", "REFUNDED").contains(order.status)) return view(order);
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        requireBeforeShipment(lines);
        boolean paid = "PAID".equals(order.status);
        if (!paid && !"UNPAID".equals(order.status)) throw conflict("当前订单不能取消");
        releaseReservedStock(lines);
        if (paid) lines.forEach(item -> item.status = "REFUNDED");
        updateStatus(order, lines);
        return view(order);
    }

    /** 同时更新订单快照及农户明细，不能只修改浏览器中的收货信息。 */
    @Transactional
    public OrderDtos.OrderView updateAddress(AuthDtos.UserView user, Long id, OrderDtos.AddressRequest request) {
        ShopOrder order = ownedLocked(user, id, request.expectedUserId());
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        requireBeforeShipment(lines);
        order.recipient = request.recipient().trim(); order.phone = request.phone(); order.address = request.address().trim();
        for (FarmerOrderItem line : lines) {
            line.recipient = order.recipient; line.buyerPhone = order.phone; line.address = order.address;
        }
        order.updatedAt = Instant.now(); items.saveAll(lines); orders.save(order);
        return view(order);
    }

    private void requireBeforeShipment(List<FarmerOrderItem> lines) {
        if (lines.isEmpty() || lines.stream().anyMatch(line -> !Set.of("UNPAID", "PAID").contains(line.status)))
            throw conflict("订单已发货、完成或关闭，不能修改地址或取消退款");
    }

    /** 买家删除已结束的订单；数据库保存隐藏标记，保留农户履约记录和统计。 */
    @Transactional
    public OrderDtos.DeleteResponse remove(AuthDtos.UserView user, Long id, OrderDtos.ActionRequest request) {
        ShopOrder order = ownedLocked(user, id, request.expectedUserId());
        if (!Set.of("COMPLETED", "CANCELLED", "REFUNDED").contains(order.status))
            throw conflict("只能删除已收货、已取消或已退款的订单");
        order.status = "DELETED_" + order.status;
        orders.save(order);
        return new OrderDtos.DeleteResponse(order.id, order.buyerId, "订单已从个人订单列表删除");
    }

    @Transactional(readOnly = true)
    public OrderDtos.AfterSaleView afterSale(AuthDtos.UserView user, Long id) {
        requireUser(user);
        ShopOrder order = visibleOrder(user, id);
        if (!Set.of("CANCELLED", "REFUNDED").contains(order.status)) throw conflict("该订单暂无已处理的售后记录");
        boolean refunded = "REFUNDED".equals(order.status);
        return new OrderDtos.AfterSaleView(order.id, order.buyerId, order.status,
                refunded ? order.totalAmount : BigDecimal.ZERO, order.updatedAt,
                refunded ? "用户取消待发货订单，模拟退款已完成，预留库存已释放。" : "订单在付款前取消，无需退款，预留库存已释放。", true);
    }

    /** 官方/农户筛选均在数据库分页前执行，金额与商品只展示所选归属。 */
    @Transactional(readOnly = true)
    public OrderDtos.PageView platformOrders(String source, String status, int page, int size) {
        CatalogService.validatePage(page, size);
        if (!Set.of("OFFICIAL", "FARMER").contains(source)) throw bad("订单来源不正确");
        if (!FILTERS.contains(status)) throw bad("订单状态不正确");
        var result = orders.adminPage(source, status, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")));
        return new OrderDtos.PageView(result.stream().map(order -> sourceView(order, source)).toList(), result.getTotalElements(), page, size, interventions.ready());
    }

    /** 介入是有原因和时间的监督记录，不冒用农户发货，也不绕过买家的退款流程。 */
    @Transactional
    public OrderDtos.InterventionView intervene(AdminDtos.AdminView admin, Long id, OrderDtos.InterventionRequest request) {
        if (admin == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录管理员账号");
        if (!admin.id().equals(request.expectedAdminId())) throw conflict("管理员账号已变化，请刷新后重试");
        ShopOrder order = orders.lockById(id).orElseThrow(() -> notFound());
        List<FarmerOrderItem> farmerLines = items.lockByOrderId(id).stream().filter(line -> line.farmerId != null).toList();
        if (farmerLines.isEmpty()) throw conflict("仅农户订单支持此售后介入入口");
        if (farmerLines.stream().noneMatch(line -> Set.of("PAID", "SHIPPED", "COMPLETED").contains(line.status)))
            throw conflict("未付款、已取消或已退款订单不能登记售后介入");
        String reason = request.reason().trim();
        if (reason.isBlank() || reason.length() > 500) throw bad("请填写1至500字的介入原因");
        return interventions.record(order.id, admin, reason);
    }

    @Transactional
    public OrderDtos.OrderView shipPlatformOrder(Long id, OrderDtos.ShipmentRequest request) {
        ShopOrder order = orders.lockById(id).orElseThrow(() -> notFound());
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        List<FarmerOrderItem> waiting = lines.stream().filter(line -> line.farmerId == null && "PAID".equals(line.status)).toList();
        if (waiting.isEmpty()) throw conflict("没有可发货的平台商品，请刷新订单状态");
        Instant now = Instant.now();
        waiting.forEach(line -> { line.status = "SHIPPED"; line.trackingNumber = request.trackingNumber().trim(); line.shippedAt = now; });
        updateStatus(order, lines);
        return sourceView(order, "OFFICIAL");
    }

    /** 管理员仅能拆分发货平台自营商品，农户商品仍由对应农户履约。 */
    @Transactional
    public OrderDtos.OrderView shipPlatformItem(Long itemId, OrderDtos.ShipmentRequest request) {
        FarmerOrderItem target = items.findById(itemId).orElseThrow(() -> notFound());
        ShopOrder order = orders.lockById(target.orderId).orElseThrow(() -> notFound());
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        FarmerOrderItem current = lines.stream().filter(line -> line.id.equals(itemId)).findFirst().orElseThrow(() -> notFound());
        if (current.farmerId != null) throw conflict("农户商品只能由对应农户发货");
        if (!"PAID".equals(current.status)) throw conflict("只有已付款、待发货的平台商品可以发货");
        current.status = "SHIPPED";
        current.trackingNumber = request.trackingNumber().trim();
        current.shippedAt = Instant.now();
        updateStatus(order, lines);
        return sourceView(order, "OFFICIAL");
    }

    /** 逐件收货：整单加锁、全部校验通过后，才更新本次勾选的明细。 */
    @Transactional
    public OrderDtos.OrderView receive(AuthDtos.UserView user, Long id, OrderDtos.ReceiptRequest request) {
        ShopOrder order = ownedLocked(user, id, request.expectedUserId());
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        List<Long> requested = request.itemIds();
        if (requested == null || requested.isEmpty() || requested.size() > 100
                || requested.stream().anyMatch(value -> value == null || value <= 0)) throw bad("请至少选择一件已发货商品");
        Set<Long> selectedIds = new HashSet<>(requested);
        if (selectedIds.size() != requested.size()) throw bad("勾选的商品不能重复");
        List<FarmerOrderItem> selected = lines.stream().filter(item -> selectedIds.contains(item.id)).toList();
        if (selected.size() != selectedIds.size()) throw bad("所选商品不属于当前订单，请刷新后重试");
        if (selected.stream().anyMatch(item -> !Set.of("SHIPPED", "COMPLETED").contains(item.status)))
            throw conflict("只能确认已发货商品，所选商品中包含未发货或已取消的商品");
        // 相同请求重试保持幂等，已收货明细不会被回退，其他商品不会被顺带确认。
        if (selected.stream().allMatch(item -> "COMPLETED".equals(item.status))) return view(order);
        selected.stream().filter(item -> "SHIPPED".equals(item.status)).forEach(item -> item.status = "COMPLETED");
        updateStatus(order, lines);
        return view(order);
    }

    /** 由农户服务完成身份验证后调用；付款前禁止发货，并同步主订单的汇总状态。 */
    @Transactional
    public FarmerOrderItem shipFarmerItem(Long farmerId, Long itemId, String tracking) {
        Long orderId = items.orderIdForFarmer(itemId, farmerId).orElseThrow(() -> notFound());
        ShopOrder order = orders.lockById(orderId).orElseThrow(() -> notFound());
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        FarmerOrderItem item = lines.stream().filter(line -> line.id.equals(itemId) && farmerId.equals(line.farmerId)).findFirst().orElseThrow(() -> notFound());
        if (!"PAID".equals(item.status)) throw conflict("只有已付款、待发货的商品可以发货");
        item.trackingNumber = tracking.trim(); item.status = "SHIPPED"; item.shippedAt = Instant.now();
        updateStatus(order, lines);
        return item;
    }
    /**
     * 将一个主订单中当前农户仍待发货的所有明细合并为一票物流。
     * 已经发出的明细不会被覆盖，因此同一农户后续仍可拆成第二个包裹继续发货。
     */
    @Transactional
    public List<FarmerOrderItem> shipFarmerGroup(Long farmerId, Long orderId, String tracking) {
        ShopOrder order = orders.lockById(orderId).orElseThrow(() -> notFound());
        List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
        List<FarmerOrderItem> waiting = lines.stream()
                .filter(line -> farmerId.equals(line.farmerId) && "PAID".equals(line.status))
                .toList();
        if (waiting.isEmpty()) throw conflict("该农户订单没有可发货的商品");
        String number = tracking.trim();
        Instant now = Instant.now();
        waiting.forEach(line -> {
            line.trackingNumber = number;
            line.status = "SHIPPED";
            line.shippedAt = now;
        });
        updateStatus(order, lines);
        return waiting;
    }
    /** 注销买家时先释放未付款订单预留库存，再清理自己的订单，避免库存永久占用。 */
    @Transactional
    public void deleteForBuyer(Long buyerId) {
        for (ShopOrder snapshot : orders.findByBuyerIdOrderByIdAsc(buyerId)) {
            ShopOrder order = orders.lockById(snapshot.id).orElseThrow(() -> notFound());
            List<FarmerOrderItem> lines = items.lockByOrderId(order.id);
            if ("UNPAID".equals(order.status)) releaseReservedStock(lines);
            items.deleteAll(lines); items.flush();
            interventions.remove(order.id);
            orders.delete(order);
        }
        orders.flush();
    }
    private void releaseReservedStock(List<FarmerOrderItem> lines) {
        // 与创建时一样按商品编号加锁，释放库存只执行一次。
        lines.stream().sorted(Comparator.comparing(item -> item.productId)).forEach(item -> {
            if (item.farmerId != null) products.lockById(item.productId).ifPresent(p -> p.restoreStock(item.quantity));
            item.status = "CANCELLED";
        });
    }
    private Account lockBuyer(AuthDtos.UserView user, Long expectedUserId) {
        requireUser(user);
        if (!user.id().equals(expectedUserId)) throw conflict("登录账号已变化，请刷新后重试");
        return accounts.lockProfileById(user.id()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
    }
    private ShopOrder ownedLocked(AuthDtos.UserView user, Long id, Long expectedUserId) {
        lockBuyer(user, expectedUserId);
        ShopOrder order = orders.lockById(id).orElseThrow(() -> notFound());
        if (!order.buyerId.equals(user.id()) || order.status.startsWith("DELETED_")) throw notFound();
        return order;
    }
    private ShopOrder visibleOrder(AuthDtos.UserView user, Long id) {
        return orders.findByIdAndBuyerId(id, user.id()).filter(order -> !order.status.startsWith("DELETED_")).orElseThrow(() -> notFound());
    }
    private void requireUser(AuthDtos.UserView user) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录");
    }
    private List<FarmerOrderItem> lines(ShopOrder order) { return items.findByOrderIdOrderByIdAsc(order.id); }
    private void updateStatus(ShopOrder order, List<FarmerOrderItem> lines) {
        order.status = statusOf(order.status, lines); order.updatedAt = Instant.now();
        items.saveAll(lines); orders.save(order);
    }
    private String statusOf(String fallback, List<FarmerOrderItem> lines) {
        if (lines.isEmpty()) return fallback;
        if (lines.stream().allMatch(i -> "REFUNDED".equals(i.status))) return "REFUNDED";
        if (lines.stream().allMatch(i -> "CANCELLED".equals(i.status))) return "CANCELLED";
        if (lines.stream().anyMatch(i -> "UNPAID".equals(i.status))) return "UNPAID";
        if (lines.stream().anyMatch(i -> "PAID".equals(i.status))) return lines.stream().anyMatch(i -> Set.of("SHIPPED", "COMPLETED").contains(i.status)) ? "PARTIAL_SHIPPED" : "PAID";
        if (lines.stream().anyMatch(i -> "SHIPPED".equals(i.status))) return "SHIPPED";
        return "COMPLETED";
    }
    private OrderDtos.OrderView view(ShopOrder order) {
        return view(order, lines(order), order.totalAmount);
    }
    private OrderDtos.OrderView sourceView(ShopOrder order, String source) {
        List<FarmerOrderItem> platform = lines(order).stream().filter(line -> "OFFICIAL".equals(source) ? line.farmerId == null : line.farmerId != null).toList();
        BigDecimal amount = platform.stream().map(line -> line.price.multiply(BigDecimal.valueOf(line.quantity))).reduce(BigDecimal.ZERO, BigDecimal::add);
        return view(order, platform, amount);
    }
    private OrderDtos.OrderView view(ShopOrder order, List<FarmerOrderItem> lines, BigDecimal amount) {
        Map<String, ShopProduct> catalog = products.findAllById(lines.stream().map(i -> i.productId).distinct().toList())
                .stream().collect(Collectors.toMap(ShopProduct::id, Function.identity()));
        boolean reviewAvailable = reviews.ready();
        Map<Long, Long> reviewIds = reviewAvailable ? reviews.reviewIds(lines.stream().map(item -> item.id).toList()) : Map.of();
        List<OrderDtos.ItemView> views = lines.stream().map(item -> {
            ShopProduct current = catalog.get(item.productId);
            return new OrderDtos.ItemView(item.id, item.productId, item.productName, current == null ? "" : current.image(),
                    current == null ? "" : current.unit(), item.price, item.quantity, item.price.multiply(BigDecimal.valueOf(item.quantity)),
                    item.farmerId, item.status, item.trackingNumber, item.shippedAt, reviewIds.get(item.id), reviewIds.containsKey(item.id),
                    reviewAvailable && "COMPLETED".equals(item.status) && !reviewIds.containsKey(item.id)
                    && !order.status.startsWith("DELETED_") && !Objects.equals(item.farmerId, order.buyerId));
        }).toList();
        Set<Long> farmerIds = views.stream().map(OrderDtos.ItemView::farmerId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Account> farmerAccounts = accounts.findAllById(farmerIds).stream().collect(Collectors.toMap(Account::id, Function.identity()));
        Map<Long, List<OrderDtos.ItemView>> merchantItems = new LinkedHashMap<>();
        for (OrderDtos.ItemView item : views) merchantItems.computeIfAbsent(item.farmerId(), ignored -> new ArrayList<>()).add(item);
        List<OrderDtos.ShipmentGroupView> shipmentGroups = merchantItems.entrySet().stream().map(entry -> {
            Long farmerId = entry.getKey();
            List<OrderDtos.ItemView> merchantLines = entry.getValue();
            BigDecimal merchantAmount = merchantLines.stream().map(item -> item.amount()).reduce(BigDecimal.ZERO, BigDecimal::add);
            boolean shipped = merchantLines.stream().anyMatch(item -> Set.of("SHIPPED", "COMPLETED").contains(item.status()));
            boolean canReceive = merchantLines.stream().anyMatch(item -> "SHIPPED".equals(item.status()));
            String merchantStatus = merchantLines.stream().anyMatch(item -> "PAID".equals(item.status()))
                    ? (shipped ? "PARTIAL_SHIPPED" : "PAID")
                    : merchantLines.stream().anyMatch(item -> "SHIPPED".equals(item.status())) ? "SHIPPED"
                    : merchantLines.stream().allMatch(item -> "CANCELLED".equals(item.status())) ? "CANCELLED"
                    : merchantLines.stream().allMatch(item -> "REFUNDED".equals(item.status())) ? "REFUNDED" : "COMPLETED";
            Map<String, List<OrderDtos.ItemView>> trackingLines = new LinkedHashMap<>();
            merchantLines.stream().filter(item -> Set.of("SHIPPED", "COMPLETED").contains(item.status()) && !item.trackingNumber().isBlank())
                    .forEach(item -> trackingLines.computeIfAbsent(item.trackingNumber(), ignored -> new ArrayList<>()).add(item));
            List<OrderDtos.ShipmentView> shipments = trackingLines.entrySet().stream().map(shipment -> new OrderDtos.ShipmentView(shipment.getKey(),
                    shipment.getValue().stream().map(OrderDtos.ItemView::shippedAt).filter(Objects::nonNull).findFirst().orElse(null), shipment.getValue())).toList();
            Account farmer = farmerId == null ? null : farmerAccounts.get(farmerId);
            String merchantName = farmerId == null ? "禾风集自营" : farmer == null || farmer.farmerName().isBlank() ? "农户店铺" : farmer.farmerName();
            return new OrderDtos.ShipmentGroupView(farmerId, merchantName, merchantStatus, merchantAmount, canReceive, merchantLines, shipments);
        }).toList();
        return new OrderDtos.OrderView(order.id, order.buyerId, amount, statusOf(order.status, lines), order.recipient,
                order.phone, order.address, order.createdAt, order.updatedAt, true, views, shipmentGroups, interventions.find(order.id));
    }
    private static ApiException bad(String message) { return new ApiException(HttpStatus.BAD_REQUEST, message); }
    private static ApiException conflict(String message) { return new ApiException(HttpStatus.CONFLICT, message); }
    private static ApiException notFound() { return new ApiException(HttpStatus.NOT_FOUND, "订单不存在或不属于当前账号"); }
}
