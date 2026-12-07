package com.hefengji.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hefengji.auth.ApiException;
import com.hefengji.auth.AuthDtos;
import com.hefengji.catalog.*;
import com.hefengji.farmer.ProductReviewRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * 小禾苗的只读商品检索层。所有 SQL 结构由程序白名单构造，用户输入只作为绑定参数。
 * 当前商品与推荐商品都必须已审核、已上架；只把公开商品事实交给云端模型。
 */
@Service
public class AiCatalogService {
    private final JdbcTemplate jdbc;
    private final ProductRepository products;
    private final ProductReviewRepository reviews;
    private final ObjectMapper json;
    private final JsonNode profiles;

    public AiCatalogService(JdbcTemplate jdbc, ProductRepository products, ProductReviewRepository reviews, ObjectMapper json) {
        this.jdbc = jdbc; this.products = products; this.reviews = reviews; this.json = json;
        try (var input = getClass().getResourceAsStream("/product-provenance-profiles.json")) {
            this.profiles = json.readTree(input).path("profiles");
        } catch (Exception error) { throw new IllegalStateException("无法读取分类溯源字段契约",error); }
    }

    public record Context(List<AiDtos.Recommendation> cards, List<String> filters,
                          long count, boolean requested, String publicFacts) {}
    private record Match(String id, BigDecimal rating, long count) {}

    @Transactional(readOnly = true)
    public Context prepare(AiDtos.ChatRequest request, AuthDtos.UserView user) {
        var criteria = AiSearchParser.parse(request);
        // 收藏仅使用服务端认证得到的账号；游客不能借提示词或伪造编号访问别人的收藏。
        if (criteria.favorites() && user == null) throw new ApiException(HttpStatus.UNAUTHORIZED,"请先登录后再查询自己的收藏商品");
        ShopProduct focus = request.productId() == null || request.productId().isBlank() ? null
                : products.findById(request.productId()).filter(p -> p.published() && "APPROVED".equals(p.approvalStatus()))
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,"当前商品已下架或不存在，请刷新商品页面"));
        List<String> labels = new ArrayList<>(criteria.labels());
        String category = criteria.category();
        boolean sameCategory = focus != null && request.message().matches(".*(同类|类似|相似).*");
        if (category.isEmpty() && sameCategory) { category = focus.category(); labels.add("分类：" + category); }
        String origin = criteria.origin();
        // 省份之外，识别已上架商品产地中的市县；不存在的省份条件仍然保留，不能回退成全国。
        if (origin.isEmpty()) {
            origin = jdbc.queryForList("SELECT DISTINCT origin FROM shop_products WHERE published=true AND approval_status='APPROVED'",String.class)
                    .stream().filter(Objects::nonNull).flatMap(value -> Arrays.stream(value.split("[·•,，、\\s]+")))
                    .filter(value -> value.length()>=2 && request.message().contains(value))
                    .max(Comparator.comparingInt(String::length)).orElse("");
            if (!origin.isEmpty()) labels.add("产地：" + origin);
        }
        boolean ratingReady = reviews.ready();
        List<Match> matches = List.of(); long count = 0;
        if (criteria.requested()) {
            var args = new ArrayList<Object>();
            String from = " FROM shop_products p ";
            if (ratingReady) from += " LEFT JOIN (SELECT product_id,AVG(overall_rating) rating,COUNT(*) review_count FROM product_comments WHERE order_item_id IS NOT NULL GROUP BY product_id) r ON r.product_id=p.id ";
            StringBuilder where = new StringBuilder(" WHERE p.published=true AND p.approval_status='APPROVED'");
            if (!category.isEmpty()) condition(where,args,"p.category=?",category);
            if (!origin.isEmpty()) condition(where,args,"p.origin LIKE ? ESCAPE '!'",like(origin));
            if (sameCategory) condition(where,args,"p.id<>?",focus.id());
            if (criteria.min()!=null) condition(where,args,"p.price>=?",criteria.min());
            if (criteria.max()!=null) condition(where,args,"p.price<=?",criteria.max());
            if (criteria.provenance()!=null) where.append(criteria.provenance() ? " AND p.provenance IS NOT NULL" : " AND p.provenance IS NULL");
            if (criteria.favorites()) condition(where,args,"EXISTS (SELECT 1 FROM user_favorites f WHERE f.product_id=p.id AND f.user_id=?)",user.id());
            if (criteria.rating()!=null) {
                if (ratingReady) condition(where,args,"r.rating>=?",criteria.rating());
                else where.append(" AND 1=0"); // 没有真实评分时不能编造“高分商品”。
            }
            if (!criteria.keywords().isEmpty()) {
                List<String> terms = new ArrayList<>();
                for (String word : criteria.keywords()) {
                    terms.add("(p.name LIKE ? ESCAPE '!' OR p.description LIKE ? ESCAPE '!')");
                    args.add(like(word)); args.add(like(word));
                }
                where.append(" AND (").append(String.join(" OR ",terms)).append(")");
            }
            count = Objects.requireNonNullElse(jdbc.queryForObject("SELECT COUNT(*)"+from+where,Long.class,args.toArray()),0L);
            String ratingSelect = ratingReady ? "r.rating,COALESCE(r.review_count,0) review_count" : "NULL rating,0 review_count";
            // sort 只映射固定列，不把前端或模型传来的文字拼接进 ORDER BY。
            String order = switch (criteria.sort()) {
                case "priceAsc" -> "p.price ASC";
                case "priceDesc" -> "p.price DESC";
                case "rating" -> ratingReady ? "COALESCE(r.rating,0) DESC" : "p.featured ASC";
                default -> "p.featured ASC";
            };
            matches = jdbc.query("SELECT p.id,"+ratingSelect+from+where+" ORDER BY "+order+",p.id ASC LIMIT 4",
                    (row,i)->new Match(row.getString("id"),row.getBigDecimal("rating"),row.getLong("review_count")),args.toArray());
        }
        Map<String,ShopProduct> byId = new HashMap<>();
        products.findAllById(matches.stream().map(Match::id).toList()).forEach(p -> byId.put(p.id(),p));
        List<AiDtos.Recommendation> cards = new ArrayList<>();
        List<Map<String,Object>> facts = new ArrayList<>();
        if (focus != null) facts.add(facts(focus,true,ratingReady));
        for (Match match : matches) {
            ShopProduct p = byId.get(match.id());
            if (p == null || !p.published() || !"APPROVED".equals(p.approvalStatus())) continue;
            cards.add(new AiDtos.Recommendation(p.id(),p.name(),p.category(),p.origin(),p.price(),p.unit(),p.image(),p.stock(),
                    match.rating()==null ? null : match.rating().setScale(2,RoundingMode.HALF_UP),match.count(),p.provenance()!=null,
                    p.provenance()!=null ? "已填写产地溯源，可进入详情了解生产资料" : "来自平台当前已上架商品"));
            if (focus==null || !focus.id().equals(p.id())) facts.add(facts(p,false,false));
        }
        Map<String,Object> context = new LinkedHashMap<>();
        context.put("当前商品ID",focus==null ? "无" : focus.id());
        context.put("是否请求推荐",criteria.requested()); context.put("已应用筛选条件",labels);
        context.put("匹配商品总数",count); context.put("展示商品数",cards.size()); context.put("推荐商品卡片",cards); context.put("公开商品资料",facts);
        context.put("平台配送说明","毕业设计演示订单；没有真实支付、发货或到货时效保证。具体商品未填写的保存或配送资料必须说明未提供。");
        try { return new Context(List.copyOf(cards),criteria.requested()?List.copyOf(labels):List.of(),count,criteria.requested(),json.writeValueAsString(context)); }
        catch (Exception error) { throw new IllegalStateException("公开商品资料转换失败",error); }
    }

    private Map<String,Object> facts(ShopProduct p, boolean focus, boolean ratingReady) {
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("商品ID",p.id()); result.put("当前查看商品",focus); result.put("名称",p.name());
        result.put("分类",p.category()); result.put("产地",p.origin()); result.put("售价",p.price());
        result.put("销售规格",p.unit()); result.put("商品简介",p.description()); result.put("当前库存",p.stock());
        result.put("产地溯源",provenance(p));
        if (focus && ratingReady) {
            var summary = reviews.summary(p.id());
            result.put("公开评价统计",Map.of("评价数",summary.count(),"综合评分",summary.overallRating()==null ? "暂无评分" : summary.overallRating()));
            // 只提供公开评价文字与评分，不发送买家昵称、编号、手机号、地址或订单信息。
            result.put("最近3条公开评价",reviews.publicPage(p.id(),false,0,3).stream()
                    .map(row -> Map.of("内容",row.content(),"综合评分",row.overallRating()==null ? "未评分" : row.overallRating(),
                            "商家回复",row.reply()==null ? "" : row.reply())).toList());
        }
        return result;
    }

    private Object provenance(ShopProduct product) {
        ProductProvenance p = product.provenance();
        if (p==null) return "农户尚未填写溯源资料";
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("产地村镇",p.villageTown()); result.put("基地名称",p.baseName());
        result.put("生产过程说明",p.productionDescription());
        JsonNode profile = null;
        for (JsonNode candidate : profiles) for (JsonNode category : candidate.path("categories"))
            if (category.asText().equals(product.category())) profile=candidate;
        if (profile!=null && profile.path("planting").asBoolean()) {
            result.put("种植方式",switch (p.growingMethod()==null ? "" : p.growingMethod()) {
                case "OPEN_FIELD" -> "露天种植"; case "GREENHOUSE" -> "大棚种植";
                case "UNDERSTORY" -> "林下种植"; case "HYDROPONIC" -> "水培";
                case "OTHER" -> "其他"; default -> "未说明";
            });
            result.put("使用农家肥",p.farmyardManure()==null ? "未说明" : p.farmyardManure());
            result.put("使用大棚",p.greenhouse()==null ? "未说明" : p.greenhouse());
            result.put("施肥说明",p.fertilizerNotes()); result.put("播种时间",p.sowingDate());
            result.put("采摘周期",p.harvestCycle()); result.put("预计上市时间",p.expectedMarketDate());
        }
        if (profile!=null && p.details()!=null) {
            String subtype=p.details().getOrDefault("subtype","");
            for (JsonNode field : profile.path("fields")) {
                String value=p.details().get(field.path("key").asText());
                if (value==null || value.isBlank()) continue;
                if (field.path("when").isArray()) {
                    boolean active=false; for (JsonNode option : field.path("when")) if(option.asText().equals(subtype)) active=true;
                    if (!active) continue;
                }
                for (JsonNode option : field.path("options")) if(option.path("value").asText().equals(value)) { value=option.path("label").asText(); break; }
                result.put(field.path("label").asText(),value);
            }
        }
        result.put("基地实拍图片数量",p.photos()==null ? 0 : p.photos().size());
        result.put("图片说明",p.photos()==null ? List.of() : p.photos().stream().map(photo -> photo.caption()==null ? "" : photo.caption()).filter(value -> !value.isBlank()).toList());
        return result;
    }
    private static void condition(StringBuilder sql, List<Object> args, String clause, Object value) { sql.append(" AND ").append(clause); args.add(value); }
    private static String like(String input) { return "%"+input.replace("!","!!").replace("%","!%").replace("_","!_")+"%"; }
}
