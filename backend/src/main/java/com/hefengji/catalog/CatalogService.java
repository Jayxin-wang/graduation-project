package com.hefengji.catalog;

import com.hefengji.auth.ApiException;
import jakarta.persistence.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.net.URI;

import java.time.Instant;
import java.util.*;



/** 商品与页面设置的统一业务层；后台改数据库，前台公开接口读取已上架商品。 */
@Service
public class CatalogService {
    public static final Set<String> CATEGORIES = Set.of("蔬菜", "水果", "粮油", "菌菇", "禽蛋鲜肉", "川海生鲜", "乳制鲜品", "清野芳集", "礼盒");
    public static final Set<String> PRODUCT_SOURCES = Set.of("", "ADMIN", "FARMER");
    @PersistenceContext private EntityManager entities;
    private final ProductRepository products;
    private final SiteContentRepository content;
    private final com.hefengji.auth.AccountRepository accounts;
    private final com.hefengji.farmer.FarmerOrderItemRepository orderItems;
    private final com.hefengji.farmer.ProductImageStorage productImages;


    public CatalogService(ProductRepository products, SiteContentRepository content, com.hefengji.auth.AccountRepository accounts,
                          com.hefengji.farmer.FarmerOrderItemRepository orderItems,
                          com.hefengji.farmer.ProductImageStorage productImages) {
        this.products = products; this.content = content; this.accounts = accounts; this.orderItems = orderItems; this.productImages = productImages;
    }
    private void checkFarmerOwner(ShopProduct product, boolean requireActive) {
        if (product.ownerId == null) return;
        var owner = accounts.lockProfileById(product.ownerId);
        // 农户修改也锁定同一用户行；拿到锁后重新读取商品，避免用等待前的旧资料完成审核。
        entities.refresh(product, LockModeType.PESSIMISTIC_WRITE);
        if (requireActive && owner.filter(a -> "FARMER".equals(a.role()) && "APPROVED".equals(a.farmerStatus())).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "该商品所属用户已无农户身份，不能审核通过或上架");
        }
    }
    /** 农户商品仅允许管理员审核，编辑、上下架、删除都由所属业务入口负责。 */
    private void requireAdminProduct(ShopProduct product) {
        if (product.ownerId != null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "农户商品仅允许查看和审核，请由农户本人编辑或上下架");
        }
    }
    @Transactional(readOnly = true)
    public CatalogDtos.CatalogResponse catalog() {
        var published = products.findByPublishedTrueAndApprovalStatusOrderByFeaturedAscCreatedAtDesc("APPROVED");
        Map<String, Long> sales = new HashMap<>();
        if (!published.isEmpty()) {
            orderItems.sumSalesByProductIds(published.stream().map(ShopProduct::id).toList())
                    .forEach(row -> sales.put(row.getProductId(), row.getSalesQuantity()));
        }
        // 无成交记录的商品为 0；不使用初始库存差值，也不另外维护容易失真的销量计数器。
        return new CatalogDtos.CatalogResponse(published.stream()
                .map(product -> CatalogDtos.ProductView.of(product, sales.getOrDefault(product.id(), 0L))).toList(), settings());
    }

    /** 给小禾苗准备公开资料：只读已审核上架商品，优先附带详情页当前商品。 */
    @Transactional(readOnly = true)
    public String publicAiContext(String focusProductId) {
        List<ShopProduct> published = products.findByPublishedTrueAndApprovalStatusOrderByFeaturedAscCreatedAtDesc("APPROVED");
        StringBuilder context = new StringBuilder();
        published.stream()
                .filter(product -> focusProductId != null && focusProductId.equals(product.id))
                .findFirst()
                .ifPresent(product -> appendAiProduct(context, product, true));
        published.stream()
                .filter(product -> focusProductId == null || !focusProductId.equals(product.id))
                .limit(24)
                .forEach(product -> appendAiProduct(context, product, false));
        return context.length() == 0 ? "当前没有已上架商品资料。" : context.toString();
    }



    private void appendAiProduct(StringBuilder context, ShopProduct product, boolean focus) {
        if (context.length() >= 12000) return;
        StringBuilder line = new StringBuilder(focus ? "[当前查看商品] " : "- ")
                .append("商品ID：").append(product.id).append("｜名称：").append(product.name).append("｜分类：").append(product.category)
                .append("｜产地：").append(product.origin)
                .append("｜价格：¥").append(product.price)
                .append("｜规格：").append(product.unit)
                .append("｜简介：").append(product.description);
        ProductProvenance provenance = product.provenance();
        if (provenance != null) {
            line.append("｜溯源：村镇 ").append(provenance.villageTown())
                    .append("，基地 ").append(provenance.baseName());
            String method = switch (provenance.growingMethod() == null ? "" : provenance.growingMethod()) {
                case "OPEN_FIELD" -> "露天种植";
                case "GREENHOUSE" -> "大棚种植";
                case "UNDERSTORY" -> "林下种植";
                case "HYDROPONIC" -> "水培";
                case "OTHER" -> "其他种植方式";
                case "NOT_APPLICABLE" -> "不适用";
                default -> "";
            };
            if (!method.isBlank()) line.append("，种植方式 ").append(method);
            if (provenance.farmyardManure() != null) line.append("，使用农家肥：").append(provenance.farmyardManure() ? "是" : "否");
            if (provenance.greenhouse() != null) line.append("，使用大棚：").append(provenance.greenhouse() ? "是" : "否");
            appendAiFact(line, "施肥说明", provenance.fertilizerNotes());
            appendAiFact(line, "播种时间", provenance.sowingDate() == null ? null : provenance.sowingDate().toString());
            appendAiFact(line, "采摘周期", provenance.harvestCycle());
            appendAiFact(line, "预计上市时间", provenance.expectedMarketDate() == null ? null : provenance.expectedMarketDate().toString());
            appendAiFact(line, "生产说明", provenance.productionDescription());
            if (provenance.details() != null && !provenance.details().isEmpty()) {
                line.append("，商品资料：").append(provenance.details());
            }
        }
        if (line.length() > 900) line.setLength(900);
        line.append('\n');
        int remaining = 12000 - context.length();
        context.append(line, 0, Math.min(line.length(), remaining));
    }

    private void appendAiFact(StringBuilder line, String label, String value) {
        if (value != null && !value.isBlank()) line.append('，').append(label).append(' ').append(value.trim());
    }
    @Transactional(readOnly = true)
    public CatalogDtos.PageView<CatalogDtos.ProductView> list(String keyword, String category, Boolean published, int page, int size) {
        return list(keyword, category, published, "", page, size);
    }

    @Transactional(readOnly = true)
    public CatalogDtos.PageView<CatalogDtos.ProductView> list(String keyword, String category, Boolean published, String source, int page, int size) {
        validatePage(page, size);
        String safeKeyword = keyword == null ? "" : keyword.trim();
        String safeCategory = category == null ? "" : category.trim();
        String safeSource = source == null ? "" : source.trim().toUpperCase(Locale.ROOT);
        if (safeKeyword.length() > 80 || (!safeCategory.isBlank() && !CATEGORIES.contains(safeCategory)) || !PRODUCT_SOURCES.contains(safeSource)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "筛选条件不正确");
        }
        var result = products.search(safeKeyword, safeCategory, published, safeSource, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by("id"))));
        return new CatalogDtos.PageView<>(result.stream().map(CatalogDtos.ProductView::of).toList(), result.getTotalElements(), page, size);
    }
    @Transactional
    public CatalogDtos.ProductView save(String id, CatalogDtos.ProductInput input) {
        return save(id, input, null);
    }
    @Transactional
    public CatalogDtos.ProductView save(String id, CatalogDtos.ProductInput input, Long adminId) {
        if (!CATEGORIES.contains(input.category())) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择已有商品分类");
        ShopProduct p = id == null ? new ShopProduct() : products.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在或已被移除"));
        requireAdminProduct(p);
        List<String> images = adminProductImages(p, input, adminId);
        ProductProvenance provenance = adminProvenance(p, input.provenance(), input.category(), adminId);
        if (id == null) { p.id = "product-" + UUID.randomUUID(); p.createdAt = Instant.now(); p.ownerId = null; p.stock = 9999; p.approvalStatus = "APPROVED"; }
        if (input.published() && !"APPROVED".equals(p.approvalStatus)) throw new ApiException(HttpStatus.CONFLICT, "该商品尚未通过审核");
        p.name = input.name().trim(); p.category = input.category(); p.origin = input.origin().trim();
        p.description = input.description().trim(); p.price = input.price(); p.unit = input.unit().trim(); p.badge = input.badge().trim();
        p.setImages(images); p.setProvenance(provenance);
        if (input.stock() != null) p.stock = input.stock();
        p.featured = input.featured(); p.published = input.published(); p.updatedAt = Instant.now();
        if (p.approvalStatus == null) p.approvalStatus = "APPROVED";
        return CatalogDtos.ProductView.of(products.save(p));
    }

    private List<String> adminProductImages(ShopProduct current, CatalogDtos.ProductInput input, Long adminId) {
        List<String> submitted = input.images() == null ? List.of() : input.images();
        if (submitted.isEmpty() && input.image() != null && !input.image().isBlank()) submitted = List.of(input.image().trim());
        List<String> values = submitted.stream().map(String::trim).toList();
        if (values.isEmpty() || values.size() > 8) throw new ApiException(HttpStatus.BAD_REQUEST, "请上传 1 至 8 张商品图片");
        if (new HashSet<>(values).size() != values.size()) throw new ApiException(HttpStatus.BAD_REQUEST, "商品图片不能重复");
        List<String> previous = current == null ? List.of() : current.images();
        for (String value : values) {
            if (com.hefengji.farmer.ProductImageStorage.isStoredUrl(value)) {
                boolean uploadedByAdmin = productImages.adminImageExists(value, adminId);
                boolean retainedExisting = previous.contains(value) && productImages.imageExists(value);
                if (!uploadedByAdmin && !retainedExisting) throw new ApiException(HttpStatus.BAD_REQUEST, "商品图片不存在或不是管理员上传的图片，请重新选择");
            } else {
                // 兼容旧版单图请求；新版多图表单仅可保留当前商品已有外链，不允许新建外链图片。
                boolean legacyRequest = input.images() == null;
                boolean retainedExisting = current != null && previous.contains(value);
                if (!legacyRequest && !retainedExisting) throw new ApiException(HttpStatus.BAD_REQUEST, "请选择本地文件上传商品图片");
                validateImageUrl(value);
            }
        }
        return values;
    }

    private ProductProvenance adminProvenance(ShopProduct current, ProductProvenance value, String category, Long adminId) {
        if (value == null) return null;
        List<ProductProvenance.Photo> photos = value.photos() == null ? List.of() : value.photos();
        if (photos.size() > 8) throw new ApiException(HttpStatus.BAD_REQUEST, "溯源实拍图最多 8 张");
        Set<String> previous = current == null || current.provenance() == null || current.provenance().photos() == null
                ? Set.of() : current.provenance().photos().stream().map(ProductProvenance.Photo::url).collect(java.util.stream.Collectors.toSet());
        Set<String> unique = new HashSet<>();
        List<ProductProvenance.Photo> normalized = new ArrayList<>();
        for (ProductProvenance.Photo photo : photos) {
            String url = photo.url().trim();
            if (!unique.add(url)) throw new ApiException(HttpStatus.BAD_REQUEST, "溯源图片不能重复");
            boolean uploadedByAdmin = productImages.adminImageExists(url, adminId);
            boolean retainedExisting = previous.contains(url) && (!com.hefengji.farmer.ProductImageStorage.isStoredUrl(url) || productImages.imageExists(url));
            if (!uploadedByAdmin && !retainedExisting) throw new ApiException(HttpStatus.BAD_REQUEST, "溯源图片不存在或不是管理员上传的图片，请重新选择");
            normalized.add(new ProductProvenance.Photo(url, photo.caption() == null ? "" : photo.caption().trim()));
        }
        return ProductProvenanceRules.normalize(category, value, normalized);
    }

    private static void validateImageUrl(String value) {
        try {
            URI uri = URI.create(value);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException error) { throw new ApiException(HttpStatus.BAD_REQUEST, "商品图片请输入有效的 http 或 https 地址"); }
    }
    @Transactional
    public CatalogDtos.ProductView publish(String id, boolean published) {
        ShopProduct p = products.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在"));
        requireAdminProduct(p);
        if (published && !"APPROVED".equals(p.approvalStatus)) throw new ApiException(HttpStatus.CONFLICT, "该商品尚未通过审核");
        p.published = published; p.updatedAt = Instant.now(); return CatalogDtos.ProductView.of(p);
    }
    @Transactional
    public CatalogDtos.ProductView approve(String id, boolean approved, String note) {
        ShopProduct p = products.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在"));
        if (p.ownerId == null) throw new ApiException(HttpStatus.CONFLICT, "管理员商品无需农户商品审核");
        String safeNote = note == null ? "" : note.strip();
        if ((!approved && safeNote.isBlank()) || safeNote.length() > 300) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请填写 1 至 300 字的商品驳回原因");
        }
        checkFarmerOwner(p, approved);
        if (approved && !"PENDING".equals(p.approvalStatus)) {
            throw new ApiException(HttpStatus.CONFLICT, "只有待审核的农户商品可以通过审核");
        }
        p.approvalStatus = approved ? "APPROVED" : "REJECTED";
        p.reviewNote = approved ? "" : safeNote;
        // 审核通过只授予上架资格，仍由农户决定是否上架；驳回会立即停止公开销售。
        if (!approved) p.published = false;
        p.updatedAt = Instant.now(); return CatalogDtos.ProductView.of(p);
    }
    @Transactional
    public void delete(String id) {
        ShopProduct p = products.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "商品不存在"));
        requireAdminProduct(p);
        products.delete(p);
    }
    @Transactional(readOnly = true)
    public CatalogDtos.ContentView settings() { return CatalogDtos.ContentView.of(content.findById(1).orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "页面配置尚未初始化"))); }
    @Transactional
    public CatalogDtos.ContentView saveSettings(CatalogDtos.ContentInput input) {
        SiteContent c = content.findById(1).orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "页面配置尚未初始化"));
        c.announcement = input.announcement().trim(); c.heroTitle = input.heroTitle().trim(); c.heroSubtitle = input.heroSubtitle().trim(); c.updatedAt = Instant.now();
        return CatalogDtos.ContentView.of(c);
    }
    public long productCount() { return products.count(); }
    public long publishedCount() { return products.countByPublishedTrueAndApprovalStatus("APPROVED"); }
    public static void validatePage(int page, int size) {
        if (page < 0 || page > 100000 || size < 1 || size > 100) throw new ApiException(HttpStatus.BAD_REQUEST, "分页参数不正确");
    }
}

