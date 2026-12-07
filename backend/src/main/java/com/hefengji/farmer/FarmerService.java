package com.hefengji.farmer;

import com.hefengji.auth.*;
import com.hefengji.catalog.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 农户领域业务：申请、商品、订单、评论和统计均按当前账号 ID 做服务端隔离。 */
@Service
public class FarmerService {
    private final AccountRepository accounts;
    private final FarmerApplicationRepository applications;
    private final FarmerProfileRepository farmerProfiles;
    private final ProductRepository products;
    private final FarmerOrderItemRepository orderItems;
    private final ProductCommentRepository comments;
    private final ProductReviewRepository reviews;
    private final FarmerImageStorage images;
    private final AccountSecurityService security;
    private final ProductImageStorage productImages;
    private final ShopOrderService shopOrders;
    private final OrderInterventionStorage interventions;

    public FarmerService(AccountRepository accounts, FarmerApplicationRepository applications, FarmerProfileRepository farmerProfiles, ProductRepository products,
                         FarmerOrderItemRepository orderItems, ProductCommentRepository comments, FarmerImageStorage images,
                         AccountSecurityService security, ProductImageStorage productImages, ShopOrderService shopOrders, OrderInterventionStorage interventions, ProductReviewRepository reviews) {
        this.accounts = accounts; this.applications = applications; this.farmerProfiles = farmerProfiles; this.products = products; this.reviews = reviews;
        this.orderItems = orderItems; this.comments = comments; this.images = images; this.security = security; this.productImages = productImages; this.shopOrders = shopOrders; this.interventions = interventions;
    }

    @Transactional
    public FarmerDtos.ApplicationView apply(Long userId, FarmerDtos.ApplyRequest request) {
        Account account = lockAccount(userId);
        if ("APPROVED".equals(account.farmerStatus())) throw new ApiException(HttpStatus.CONFLICT, "你已经是认证农户");
        if (applications.existsByUserIdAndStatus(userId, "PENDING")) throw new ApiException(HttpStatus.CONFLICT, "已有待审核的入驻申请");
        List<String> identityImages = imageList(request.identityImages(), request.identityImage());
        List<String> baseImages = imageList(request.baseImages(), request.baseImage());
        List<String> operationImages = imageList(request.operationImages(), null);
        if (baseImages.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "请至少上传一张基地实拍图片");
        validateApplicationImages(identityImages, "身份证明图片", userId);
        validateApplicationImages(baseImages, "基地实拍图片", userId);
        validateApplicationImages(operationImages, "运营材料证明", userId);
        FarmerApplication value = new FarmerApplication();
        value.userId = userId;
        value.applicantName = request.applicantName().trim();
        value.contactPhone = request.contactPhone().trim();
        value.villageTown = request.villageTown().trim();
        value.baseName = request.baseName().trim();
        value.baseAddress = request.baseAddress().trim();
        value.productTypes = request.productTypes().trim();
        value.baseIntro = request.baseIntro().trim();
        value.identityImage = first(identityImages);
        value.baseImage = first(baseImages);
        value.identityImages = pack(identityImages);
        value.baseImages = pack(baseImages);
        value.operationImages = pack(operationImages);
        value.applicationNote = request.applicationNote().trim();
        // 同步写入旧版字段，确保历史页面和农户资料仍可正常读取。
        value.farmerName = value.baseName.length() > 80 ? value.baseName.substring(0, 80) : value.baseName;
        value.intro = value.baseIntro.length() > 300 ? value.baseIntro.substring(0, 300) : value.baseIntro;
        value.status = "PENDING"; value.reviewNote = ""; value.createdAt = Instant.now();
        account.setFarmerStatus("PENDING"); account.setFarmerProfile(value.farmerName, value.contactPhone, value.intro);
        accounts.save(account);
        return FarmerDtos.ApplicationView.of(applications.save(value));
    }

    @Transactional(readOnly = true)
    public FarmerDtos.ApplicationView myApplication(Long userId) {
        return applications.findTopByUserIdOrderByCreatedAtDesc(userId).map(FarmerDtos.ApplicationView::of).orElse(null);
    }

    @Transactional(readOnly = true)
    public FarmerDtos.ImageUploadResponse uploadApplicationImage(Long userId, MultipartFile file) {
        account(userId);
        return new FarmerDtos.ImageUploadResponse(images.store(userId, file));
    }

    @Transactional(readOnly = true)
    public FarmerDtos.PageView<FarmerDtos.ApplicationView> applications(String status, String keyword, int page, int size) {
        CatalogService.validatePage(page, size);
        if (status.length() > 20 || keyword.length() > 80) throw new ApiException(HttpStatus.BAD_REQUEST, "筛选条件不正确");
        var result = applications.search(status.trim(), keyword.trim(), PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new FarmerDtos.PageView<>(result.stream().map(FarmerDtos.ApplicationView::of).toList(), result.getTotalElements(), page, size);
    }

    @Transactional
    public FarmerDtos.ApplicationView review(Long applicationId, Long adminId, FarmerDtos.ReviewRequest request) {
        Long userId = applications.findApplicantId(applicationId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "申请记录不存在"));
        Account account = lockAccount(userId);
        FarmerApplication value = applications.findById(applicationId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "申请记录不存在"));
        // 审核只处理当前待审核申请。旧的通过/撤销记录不能被重复审核来恢复农户权限。
        var latest = applications.findTopByUserIdOrderByCreatedAtDesc(userId).orElseThrow();
        if (!"PENDING".equals(value.status) || !latest.id.equals(value.id) || !"PENDING".equals(account.farmerStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "该申请状态已变化，请刷新列表后操作");
        }
        value.status = request.approved() ? "APPROVED" : "REJECTED";
        value.reviewNote = request.note() == null ? "" : request.note().trim(); value.reviewedAt = Instant.now(); value.reviewedBy = adminId;
        account.setFarmerStatus(value.status);
        if (request.approved()) account.setRole("FARMER");
        else if (!"APPROVED".equals(account.farmerStatus())) account.setRole("USER");
        accounts.save(account); applications.save(value);
        return FarmerDtos.ApplicationView.of(value);
    }

    /** 撤销和主动放弃共用一笔事务：身份、申请结果、商品下架要么一起成功，要么一起回滚。 */
    @Transactional
    public FarmerDtos.IdentityChangeResponse revokeIdentity(Long userId, Long adminId, String note) {
        if (note == null || note.isBlank() || note.length() > 300) throw new ApiException(HttpStatus.BAD_REQUEST, "请填写 1 至 300 字的驳回原因");
        return endIdentity(userId, "REVOKED", note.trim(), adminId);
    }

    @Transactional
    public FarmerDtos.IdentityChangeResponse withdrawIdentity(AuthDtos.UserView user, FarmerDtos.WithdrawIdentityRequest input) {
        // 同一笔事务先锁定并复核账号、密码、专用验证码，再修改身份；不能绕过页面直接调用接口。
        security.verifyFarmerWithdrawal(user, input.expectedUserId(), input.currentPassword(), input.code());
        return endIdentity(user.id(), "WITHDRAWN", "用户主动放弃农户身份。", null);
    }

    private FarmerDtos.IdentityChangeResponse endIdentity(Long userId, String status, String note, Long adminId) {
        Account account = activeFarmer(userId);
        var application = applications.findTopByUserIdOrderByCreatedAtDesc(userId).orElse(null);
        if (application != null) {
            application.status = status;
            application.reviewNote = note;
            application.reviewedAt = Instant.now();
            application.reviewedBy = adminId;
            applications.save(application);
        }
        account.setRole("USER");
        account.setFarmerStatus(status);
        accounts.save(account);
        // 保留商品、订单和个人资料，仅停止销售。再次入驻后，旧商品也必须重新审核。
        Instant now = Instant.now();
        for (ShopProduct product : products.findByOwnerId(userId)) {
            product.setPublished(false);
            product.setApprovalStatus("PENDING");
            // 身份变更后旧商品进入重新审核，清空上一轮商品意见；身份原因仍保存在申请记录中。
            product.setReviewNote("");
            product.setUpdatedAt(now);
        }
        return new FarmerDtos.IdentityChangeResponse(AuthDtos.UserView.of(account),
                application == null ? null : FarmerDtos.ApplicationView.of(application));
    }

    @Transactional(readOnly = true)
    public FarmerDtos.ProductPageView myProducts(Long ownerId, int page, int size) {
        CatalogService.validatePage(page, size);
        var result = products.findByOwnerId(ownerId, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt")));
        return new FarmerDtos.ProductPageView(result.stream().map(this::productView).toList(), result.getTotalElements(), page, size, 8, true, ProductProvenanceRules.version());
    }

    @Transactional
    public FarmerDtos.ProductView createProduct(Long ownerId, FarmerDtos.ProductRequest request) { return saveProduct(ownerId, null, request); }
    @Transactional
    public FarmerDtos.ProductView updateProduct(Long ownerId, String id, FarmerDtos.ProductRequest request) { return saveProduct(ownerId, id, request); }
    private FarmerDtos.ProductView saveProduct(Long ownerId, String id, FarmerDtos.ProductRequest request) {
        activeFarmer(ownerId);
        if (!CatalogService.CATEGORIES.contains(request.category())) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择已有商品分类");
        ShopProduct product = id == null ? new ShopProduct() : products.findByIdAndOwnerId(id, ownerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在或不属于当前农户"));
        List<String> pictures = productImageList(ownerId, product, request);
        ProductProvenance provenance = validateProvenance(ownerId, request.category(), request.provenance());
        if (id == null) { product = new ShopProduct(); product.initializeFarmer("farmer-" + java.util.UUID.randomUUID(), Instant.now()); product.setOwnerId(ownerId); product.setApprovalStatus("PENDING"); product.setPublished(false); }
        else { product.setApprovalStatus("PENDING"); product.setPublished(false); }
        // 修改并重新提交后进入新一轮审核；不把上轮驳回意见误当作本轮审核结果。
        product.setReviewNote("");
        product.updateFarmer(request.name().trim(), request.category(), request.origin().trim(), request.description().trim(),
                request.price(), request.unit().trim(), request.badge() == null ? "" : request.badge().trim(), pictures.get(0), request.stock(), Instant.now());
        product.setImages(pictures);
        product.setProvenance(provenance);
        if (!"APPROVED".equals(product.approvalStatus())) product.setPublished(false);
        return productView(products.save(product));
    }

    @Transactional
    public FarmerDtos.ProductView publish(Long ownerId, String id, boolean published) {
        activeFarmer(ownerId);
        ShopProduct product = products.findByIdAndOwnerId(id, ownerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在或不属于当前农户"));
        if (published && !"APPROVED".equals(product.approvalStatus())) throw new ApiException(HttpStatus.CONFLICT, "商品需要管理员审核通过后才能上架");
        product.setPublished(published); product.updateFarmer(product.name(), product.category(), product.origin(), product.description(), product.price(), product.unit(), product.badge(), product.image(), product.stock(), Instant.now()); return productView(product);
    }

    @Transactional(readOnly = true)
    public FarmerDtos.Statistics statistics(Long ownerId) {
        // 未付款和取消的订单不计入销量或销售额。
        var items = orderItems.findByFarmerId(ownerId).stream().filter(item -> java.util.Set.of("PAID", "SHIPPED", "COMPLETED").contains(item.status)).toList();
        long quantity = items.stream().mapToLong(item -> item.quantity).sum();
        BigDecimal amount = items.stream().map(item -> item.price.multiply(BigDecimal.valueOf(item.quantity))).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new FarmerDtos.Statistics(products.countByOwnerId(ownerId), items.stream().map(item -> item.orderId).distinct().count(), quantity, amount);
    }

    @Transactional(readOnly = true)
    public FarmerDtos.PageView<FarmerDtos.OrderView> orders(Long ownerId, int page, int size) {
        CatalogService.validatePage(page, size);
        var result = orderItems.findByFarmerId(ownerId, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new FarmerDtos.PageView<>(result.stream().map(this::orderView).toList(), result.getTotalElements(), page, size);
    }

    @Transactional(readOnly = true)
    public FarmerDtos.ShipmentGroupPageView shipmentGroups(Long ownerId, int page, int size) {
        CatalogService.validatePage(page, size);
        List<FarmerOrderItem> all = orderItems.findByFarmerIdOrderByCreatedAtDescIdDesc(ownerId);
        Map<Long, List<FarmerOrderItem>> grouped = new LinkedHashMap<>();
        all.forEach(item -> grouped.computeIfAbsent(item.orderId, ignored -> new ArrayList<>()).add(item));
        List<FarmerDtos.ShipmentGroupView> groups = grouped.values().stream().map(group -> shipmentGroupView(ownerId, group)).toList();
        int from = Math.min(page * size, groups.size());
        int to = Math.min(from + size, groups.size());
        return new FarmerDtos.ShipmentGroupPageView(groups.subList(from, to), groups.size(), page, size);
    }

    @Transactional
    public FarmerDtos.OrderView ship(Long ownerId, Long itemId, FarmerDtos.ShipmentRequest request) {
        activeFarmer(ownerId);
        return orderView(shopOrders.shipFarmerItem(ownerId, itemId, request.trackingNumber()));
    }

    @Transactional
    public FarmerDtos.ShipmentGroupView shipGroup(Long ownerId, Long orderId, FarmerDtos.ShipmentRequest request) {
        activeFarmer(ownerId);
        shopOrders.shipFarmerGroup(ownerId, orderId, request.trackingNumber());
        List<FarmerOrderItem> group = orderItems.findByFarmerIdAndOrderIdIn(ownerId, List.of(orderId));
        if (group.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "订单不存在或不属于当前农户");
        return shipmentGroupView(ownerId, group);
    }

    @Transactional(readOnly = true)
    public FarmerDtos.PageView<FarmerDtos.CommentView> comments(Long ownerId, int page, int size) {
        CatalogService.validatePage(page, size);
        var result = comments.findByFarmerId(ownerId, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new FarmerDtos.PageView<>(commentViews(ownerId, result.getContent()), result.getTotalElements(), page, size);
    }

    /** 管理员评论页跨全部商家查询；调用入口受管理员角色权限保护。 */
    @Transactional(readOnly = true)
    public FarmerDtos.PageView<FarmerDtos.CommentView> adminComments(int page, int size) {
        CatalogService.validatePage(page, size);
        var result = comments.findAll(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        return new FarmerDtos.PageView<>(adminCommentViews(result.getContent()), result.getTotalElements(), page, size);
    }

    @Transactional
    public FarmerDtos.CommentView reply(Long ownerId, Long commentId, FarmerDtos.ReplyRequest request) {
        activeFarmer(ownerId);
        ProductComment comment = comments.findByIdAndFarmerId(commentId, ownerId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "评论不存在或不属于当前农户"));
        comment.reply = request.reply().trim(); comment.repliedAt = Instant.now(); return commentViews(ownerId, List.of(comments.saveAndFlush(comment))).get(0);
    }

    /** 管理员可代商家回复任意商品评价，买家公开页仍显示同一条商家回复。 */
    @Transactional
    public FarmerDtos.CommentView adminReply(Long commentId, FarmerDtos.ReplyRequest request) {
        ProductComment comment = comments.findById(commentId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "评论不存在"));
        comment.reply = request.reply().trim();
        comment.repliedAt = Instant.now();
        return adminCommentViews(List.of(comments.saveAndFlush(comment))).get(0);
    }

    @Transactional
    public FarmerDtos.FarmerProfileView farmerProfile(Long userId) {
        Account account = activeFarmer(userId);
        return farmerProfiles.findById(userId).map(FarmerDtos.FarmerProfileView::of)
                .orElseGet(() -> applications.findTopByUserIdAndStatusOrderByCreatedAtDesc(userId, "APPROVED")
                        .map(FarmerDtos.FarmerProfileView::fromApplication)
                        .orElseGet(() -> FarmerDtos.FarmerProfileView.fromAccount(account)));
    }

    @Transactional
    public FarmerDtos.FarmerProfileUpdateResponse updateProfile(Long userId, FarmerDtos.FarmerProfileRequest request) {
        Account account = activeFarmer(userId);
        List<String> baseImages = imageList(request.baseImages(), null);
        if (baseImages.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "请至少保留一张基地实拍图片");
        validateApplicationImages(baseImages, "基地实拍图片", userId);

        FarmerProfile profile = farmerProfiles.findById(userId).orElseGet(() -> profileFromApprovedApplication(userId, account));
        profile.userId = userId;
        profile.applicantName = request.applicantName().trim();
        profile.contactPhone = request.contactPhone().trim();
        profile.villageTown = request.villageTown().trim();
        profile.baseName = request.baseName().trim();
        profile.baseAddress = request.baseAddress().trim();
        profile.productTypes = request.productTypes().trim();
        profile.baseIntro = request.baseIntro().trim();
        profile.applicationNote = request.applicationNote() == null ? "" : request.applicationNote().trim();
        profile.baseImages = pack(baseImages);
        profile.updatedAt = Instant.now();

        String accountName = profile.baseName.length() > 80 ? profile.baseName.substring(0, 80) : profile.baseName;
        String accountIntro = profile.baseIntro.length() > 300 ? profile.baseIntro.substring(0, 300) : profile.baseIntro;
        account.setFarmerProfile(accountName, profile.contactPhone, accountIntro);
        FarmerProfile saved = farmerProfiles.save(profile);
        Account savedAccount = accounts.save(account);
        return new FarmerDtos.FarmerProfileUpdateResponse(FarmerDtos.FarmerProfileView.of(saved), AuthDtos.UserView.of(savedAccount));
    }

    private FarmerProfile profileFromApprovedApplication(Long userId, Account account) {
        FarmerDtos.FarmerProfileView initial = applications.findTopByUserIdAndStatusOrderByCreatedAtDesc(userId, "APPROVED")
                .map(FarmerDtos.FarmerProfileView::fromApplication)
                .orElseGet(() -> FarmerDtos.FarmerProfileView.fromAccount(account));
        FarmerProfile profile = new FarmerProfile();
        profile.userId = userId;
        profile.applicantName = initial.applicantName();
        profile.contactPhone = initial.contactPhone();
        profile.villageTown = initial.villageTown();
        profile.baseName = initial.baseName();
        profile.baseAddress = initial.baseAddress();
        profile.productTypes = initial.productTypes();
        profile.baseIntro = initial.baseIntro();
        profile.applicationNote = initial.applicationNote();
        profile.baseImages = pack(initial.baseImages());
        profile.updatedAt = initial.updatedAt() == null ? Instant.now() : initial.updatedAt();
        return profile;
    }

    // 身份变更与农户写操作锁同一条用户记录，使已在途的旧请求也不能重新上架商品。
    private Account lockAccount(Long id) {
        return accounts.lockProfileById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "账号不存在"));
    }
    private Account activeFarmer(Long id) {
        Account account = lockAccount(id);
        if (!"FARMER".equals(account.role()) || !"APPROVED".equals(account.farmerStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "该账号当前不是认证农户，请刷新页面");
        }
        return account;
    }
    private Account account(Long id) { return accounts.findById(id).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录")); }
    /** 上传只面向当前有效农户，账号与文件归属由后端登录态决定。 */
    @Transactional
    public FarmerDtos.ImageUploadResponse uploadProductImage(Long userId, MultipartFile file) {
        activeFarmer(userId);
        return new FarmerDtos.ImageUploadResponse(productImages.store(userId, file));
    }

    /** Bean Validation 限制长度；这里校验跨字段日期、图片真实归属，并统一清理首尾空格。 */
    private ProductProvenance validateProvenance(Long ownerId, String category, ProductProvenance value) {
        if (value == null) return null;
        List<ProductProvenance.Photo> photos = value.photos() == null ? List.of() : value.photos();
        var urls = new java.util.HashSet<String>();
        var normalized = new ArrayList<ProductProvenance.Photo>();
        for (var photo : photos) {
            String url = photo.url().trim();
            if (!urls.add(url)) throw new ApiException(HttpStatus.BAD_REQUEST, "溯源图片不能重复");
            if (!productImages.ownedImageExists(url, ownerId))
                throw new ApiException(HttpStatus.BAD_REQUEST, "溯源图片不存在或不属于当前账号，请选择本地实拍图上传");
            normalized.add(new ProductProvenance.Photo(url, traceText(photo.caption())));
        }
        return ProductProvenanceRules.normalize(category, value, normalized);
    }
    private static String traceText(String value) { return value == null ? "" : value.trim(); }

    private List<String> productImageList(Long ownerId, ShopProduct product, FarmerDtos.ProductRequest request) {
        List<String> pictures = imageList(request.images(), request.image());
        if (pictures.isEmpty() || pictures.size() > 8) throw new ApiException(HttpStatus.BAD_REQUEST, "请上传 1 至 8 张商品图片");
        if (request.images() != null && pictures.size() != request.images().size()) throw new ApiException(HttpStatus.BAD_REQUEST, "商品图片不能重复");
        for (String url : pictures) {
            if (ProductImageStorage.isStoredUrl(url)) {
                if (!productImages.ownedImageExists(url, ownerId)) throw new ApiException(HttpStatus.BAD_REQUEST, "商品图片不存在或不属于当前账号，请重新上传");
            } else {
                // 兼容原有商品的外链封面以及旧单图客户端；新版多图不能加入新的外链或私有证明材料。
                boolean legacy = request.images() == null || product != null && product.images().contains(url);
                if (!legacy) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择本地文件上传商品图片");
                validateImage(url, "商品图片");
            }
        }
        return pictures;
    }
    private void validateImage(String value) { validateImage(value, "商品图片"); }
    private void validateImage(String value, String customLabel) {
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, customLabel + "请输入完整的 http 或 https 地址");
        }
    }
    private void validateApplicationImage(String value, String label, Long userId) {
        String url = value == null ? "" : value.trim();
        if (url.startsWith(FarmerImageStorage.URL_PREFIX)) {
            if (!images.ownedImageExists(url, userId)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, label + "不存在或不属于当前账号，请重新选择图片");
            }
        } else {
            validateImage(url, label);
        }
    }
    private void validateApplicationImages(List<String> values, String label, Long userId) {
        for (String value : values) validateApplicationImage(value, label, userId);
    }
    private static List<String> imageList(List<String> values, String legacy) {
        var result = new LinkedHashSet<String>();
        if (values != null) for (String value : values) if (value != null && !value.isBlank()) result.add(value.trim());
        // 只在旧客户端未传数组时读取单图字段；显式空数组代表用户已移除全部图片。
        if (values == null && legacy != null && !legacy.isBlank()) result.add(legacy.trim());
        return new ArrayList<>(result);
    }
    private static String pack(List<String> values) { return String.join("\n", values); }
    private static String first(List<String> values) { return values.isEmpty() ? "" : values.get(0); }
    private FarmerDtos.ProductView productView(ShopProduct p) { return new FarmerDtos.ProductView(p.id(), p.name(), p.category(), p.origin(), p.description(), p.price(), p.unit(), p.badge(), p.image(), p.stock(), p.published(), p.approvalStatus(), p.updatedAt(), p.reviewNote(), p.images(), p.provenance()); }
    private FarmerDtos.OrderView orderView(FarmerOrderItem item) { return new FarmerDtos.OrderView(item.orderId, item.id, item.productId, item.productName, item.quantity, item.price, item.price.multiply(BigDecimal.valueOf(item.quantity)), item.status, item.trackingNumber, item.buyerNickname, item.buyerPhone, item.recipient, item.address, item.createdAt, item.shippedAt, interventions.find(item.orderId)); }
    private FarmerDtos.ShipmentGroupView shipmentGroupView(Long ownerId, List<FarmerOrderItem> group) {
        FarmerOrderItem first = group.get(0);
        BigDecimal amount = group.stream().map(item -> item.price.multiply(BigDecimal.valueOf(item.quantity))).reduce(BigDecimal.ZERO, BigDecimal::add);
        int quantity = group.stream().mapToInt(item -> item.quantity).sum();
        Map<String, ShopProduct> catalog = products.findAllById(group.stream().map(item -> item.productId).distinct().toList())
                .stream().collect(java.util.stream.Collectors.toMap(ShopProduct::id, java.util.function.Function.identity()));
        List<FarmerDtos.ShipmentItemView> itemViews = group.stream().map(item -> new FarmerDtos.ShipmentItemView(item.id, item.productId, item.productName,
                catalog.get(item.productId) == null ? "" : catalog.get(item.productId).image(), item.quantity, item.price,
                item.price.multiply(BigDecimal.valueOf(item.quantity)), item.status, item.trackingNumber, item.shippedAt)).toList();
        Map<String, List<FarmerOrderItem>> shipmentLines = new LinkedHashMap<>();
        group.stream().filter(item -> Set.of("SHIPPED", "COMPLETED").contains(item.status) && item.trackingNumber != null && !item.trackingNumber.isBlank())
                .forEach(item -> shipmentLines.computeIfAbsent(item.trackingNumber, ignored -> new ArrayList<>()).add(item));
        List<FarmerDtos.ShipmentView> shipments = shipmentLines.entrySet().stream().map(entry -> new FarmerDtos.ShipmentView(entry.getKey(),
                entry.getValue().stream().map(item -> item.shippedAt).filter(java.util.Objects::nonNull).findFirst().orElse(null),
                entry.getValue().stream().map(item -> new FarmerDtos.ShipmentItemView(item.id, item.productId, item.productName,
                        catalog.get(item.productId) == null ? "" : catalog.get(item.productId).image(), item.quantity, item.price,
                        item.price.multiply(BigDecimal.valueOf(item.quantity)), item.status, item.trackingNumber, item.shippedAt)).toList())).toList();
        boolean canShip = group.stream().anyMatch(item -> "PAID".equals(item.status));
        String status = canShip ? (group.stream().anyMatch(item -> Set.of("SHIPPED", "COMPLETED").contains(item.status)) ? "PARTIAL_SHIPPED" : "PAID")
                : group.stream().anyMatch(item -> "SHIPPED".equals(item.status)) ? "SHIPPED"
                : group.stream().allMatch(item -> "CANCELLED".equals(item.status)) ? "CANCELLED" : "COMPLETED";
        return new FarmerDtos.ShipmentGroupView(first.orderId, ownerId, first.buyerNickname, first.buyerPhone, first.recipient, first.address,
                first.createdAt, status, amount, quantity, canShip, itemViews, shipments, interventions.find(first.orderId));
    }
    /** 农户仍在 SQL 中校验归属；管理员查询全部商家，随后共用同一套展示字段组装。 */
    private List<FarmerDtos.CommentView> commentViews(Long ownerId, List<ProductComment> values) {
        return commentViews(values, reviews.farmerReviews(ownerId, values.stream().map(c -> c.id).toList()));
    }

    /** 封面与评分分别批量查询，避免每一条评论都单独访问数据库。 */
    private List<FarmerDtos.CommentView> commentViews(List<ProductComment> values, Map<Long, ProductReviewRepository.Row> details) {
        if (values.isEmpty()) return List.of();
        Map<String, ShopProduct> catalog = new LinkedHashMap<>();
        products.findAllById(values.stream().map(c -> c.productId).distinct().toList())
                .forEach(product -> catalog.put(product.id(), product));
        return values.stream().map(c -> {
            var product = catalog.get(c.productId);
            var review = details.get(c.id);
            return new FarmerDtos.CommentView(c.id, c.productId, c.productName, c.buyerNickname,
                    c.content, c.reply, c.createdAt, c.repliedAt, product == null ? "" : product.image(),
                    review == null ? null : review.productRating(), review == null ? null : review.logisticsRating(),
                    review == null ? null : review.serviceRating(), review == null ? null : review.overallRating(),
                    review == null ? List.of() : review.images());
        }).toList();
    }

    /** 管理员可查看自营和农户商品，因此评分查询不套用单一 farmer_id。 */
    private List<FarmerDtos.CommentView> adminCommentViews(List<ProductComment> values) {
        return commentViews(values, reviews.adminReviews(values.stream().map(c -> c.id).toList()));
    }
}
