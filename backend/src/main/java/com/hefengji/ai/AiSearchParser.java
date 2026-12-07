package com.hefengji.ai;

import com.hefengji.auth.ApiException;
import com.hefengji.catalog.CatalogService;
import org.springframework.http.HttpStatus;
import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 把常见中文选购表达转换为有限条件，复杂或不明确的需求由回答提示用户补充。
 * 可视化筛选优先；不让模型生成 SQL，也不会把不匹配的条件悄悄取消。
 */
final class AiSearchParser {
    private AiSearchParser() {}
    record Criteria(boolean requested, String category, String origin, BigDecimal min, BigDecimal max,
                    Boolean provenance, boolean favorites, BigDecimal rating, String sort,
                    List<String> keywords, List<String> labels) {}
    private static final Map<String,String> ALIASES = new LinkedHashMap<>();
    static {
        ALIASES.put("新鲜蔬菜", "蔬菜"); ALIASES.put("时令水果", "水果");
        ALIASES.put("粮油杂粮", "粮油"); ALIASES.put("山野菌菇", "菌菇");
        ALIASES.put("乳制品", "乳制鲜品"); ALIASES.put("乳制鲜品", "乳制鲜品");
        ALIASES.put("海鲜", "川海生鲜"); ALIASES.put("生鲜", "川海生鲜");
        ALIASES.put("鲜肉", "禽蛋鲜肉"); ALIASES.put("茶叶", "清野芳集");
        ALIASES.put("花茶", "清野芳集"); ALIASES.put("蜂蜜", "清野芳集");
        ALIASES.put("礼盒", "礼盒");
        CatalogService.CATEGORIES.stream().sorted().forEach(value -> ALIASES.put(value,value));
    }
    private static final List<String> REGIONS = List.of("北京","天津","河北","山西","内蒙古","辽宁","吉林","黑龙江",
            "上海","江苏","浙江","安徽","福建","江西","山东","河南","湖北","湖南","广东","广西","海南",
            "重庆","四川","贵州","云南","西藏","陕西","甘肃","青海","宁夏","新疆","香港","澳门","台湾");
    private static final List<String> TERMS = List.of("苹果","香蕉","橙","橘","梨","葡萄","草莓","番茄","南瓜","玉米",
            "鸡蛋","鸡肉","猪肉","牛肉","羊肉","奶酪","牛奶","牛乳","酸奶","蜂蜜","巢蜜","绿茶","红茶","花茶",
            "香菇","羊肚菌","木耳","蘑菇","带鱼","虾","大米","新米","菜籽油");

    static Criteria parse(AiDtos.ChatRequest request) {
        String text = request.message().trim();
        // “只要20元以内的”等追问沿用上一条用户需求，新的同类条件覆盖旧条件。
        if (request.history() != null && text.matches("^(那|这些|再|只要|换成|有没有|还有|[0-9]).*")) {
            String previous = request.history().stream().filter(item -> "user".equals(item.role()))
                    .reduce((a,b) -> b).map(AiDtos.HistoryMessage::content).orElse("");
            text = previous + "；" + text;
        }
        AiDtos.SearchFilters f = request.filters();
        String category = lastAlias(text);
        final String searchText = text;
        String origin = REGIONS.stream().filter(searchText::contains).max(Comparator.comparingInt(searchText::lastIndexOf)).orElse("");
        BigDecimal min = lastNumber(text,"(\\d+(?:\\.\\d+)?)\\s*(?:元|块)\\s*(?:以上|起)");
        BigDecimal max = lastNumber(text,"(?:不超过|不高于|最多|预算|低于|小于)\\s*[¥￥]?\\s*(\\d+(?:\\.\\d+)?)");
        BigDecimal suffixMax = lastNumber(text,"(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?\\s*(?:以内|以下|封顶)");
        if (suffixMax != null) max = suffixMax;
        var range = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:元)?\\s*[-~～到至]\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)").matcher(text);
        while (range.find()) { min = new BigDecimal(range.group(1)); max = new BigDecimal(range.group(2)); }
        BigDecimal rating = lastNumber(text,"(\\d(?:\\.\\d)?)\\s*(?:星|分)\\s*(?:及以上|以上|起)");
        Boolean provenance = text.contains("溯源") || text.contains("产地资料") ? true : null;
        boolean favorites = text.contains("收藏");
        String sort = text.contains("从低到高") || text.contains("便宜") ? "priceAsc"
                : text.contains("从高到低") ? "priceDesc" : text.contains("评分最高") ? "rating" : "featured";
        List<String> keywords = new ArrayList<>();
        for (String term : TERMS) if (text.contains(term)) keywords.add(term);
        if (keywords.remove("猪肉")) keywords.add("猪");
        if (keywords.remove("牛奶")) keywords.addAll(List.of("牛乳","牛奶"));
        if (text.contains("煲汤") || text.contains("炖汤")) keywords.addAll(List.of("菇","菌","南瓜","鸡","肉","玉米"));
        if (text.contains("清甜") || text.contains("多汁")) keywords.addAll(List.of("清甜","多汁","脆甜"));
        if (f != null) {
            if (!blank(f.category())) category = f.category().trim();
            if (!blank(f.origin())) origin = f.origin().trim();
            if (f.minPrice() != null) min = f.minPrice();
            if (f.maxPrice() != null) max = f.maxPrice();
            if (f.withProvenance() != null) provenance = f.withProvenance();
            favorites |= f.favoritesOnly();
            if (f.minRating() != null) rating = f.minRating();
            if (!blank(f.sort())) sort = f.sort();
            if (!blank(f.keyword())) keywords = new ArrayList<>(List.of(f.keyword().trim()));
        }
        if (!category.isEmpty() && !CatalogService.CATEGORIES.contains(category)) throw bad("请选择有效的商品分类");
        if (min != null && max != null && min.compareTo(max) > 0) throw bad("最低价格不能高于最高价格");
        if (rating != null && rating.compareTo(new BigDecimal("5")) > 0) throw bad("商品评分最高为5星");
        List<String> labels = new ArrayList<>();
        if (!category.isEmpty()) labels.add("分类：" + category);
        if (!origin.isEmpty()) labels.add("产地：" + origin);
        if (min != null) labels.add("最低 ¥" + min.toPlainString());
        if (max != null) labels.add("最高 ¥" + max.toPlainString());
        if (provenance != null) labels.add(provenance ? "已填写溯源" : "未填写溯源");
        if (favorites) labels.add("仅我的收藏");
        if (rating != null) labels.add(rating.toPlainString() + "星及以上");
        if (!keywords.isEmpty()) labels.add("关键词：" + String.join(" / ",new LinkedHashSet<>(keywords)));
        if (sort.equals("priceAsc")) labels.add("价格从低到高");
        if (sort.equals("priceDesc")) labels.add("价格从高到低");
        if (sort.equals("rating")) labels.add("评分优先");
        boolean requested = !labels.isEmpty() || text.matches(".*(推荐|想买|选购|筛选|买点|类似|区别|对比|比较|有哪些|哪款|有什么好物).*" );
        // 详情页普通咨询只读取当前商品；提到“产地溯源”或“适合”不会自动推荐其它商品。
        if (request.productId() != null && !request.productId().isBlank() && f == null
                && !text.matches(".*(推荐|类似|区别|对比|比较|想买|筛选|有哪些).*")) requested = false;
        return new Criteria(requested, category, origin, min, max, provenance, favorites, rating, sort,
                List.copyOf(new LinkedHashSet<>(keywords)), List.copyOf(labels));
    }

    private static String lastAlias(String text) {
        String found = ""; int position = -1;
        for (var entry : ALIASES.entrySet()) {
            int index = text.lastIndexOf(entry.getKey());
            if (index > position) { position = index; found = entry.getValue(); }
        }
        return found;
    }
    private static BigDecimal lastNumber(String text, String pattern) {
        var matcher = Pattern.compile(pattern).matcher(text); BigDecimal value = null;
        while (matcher.find()) value = new BigDecimal(matcher.group(1));
        return value;
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private static ApiException bad(String message) { return new ApiException(HttpStatus.BAD_REQUEST,message); }
}
