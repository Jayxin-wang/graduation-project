package com.hefengji.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hefengji.auth.ApiException;
import org.springframework.http.HttpStatus;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * 分类溯源的服务端白名单：与 Vue 共用 shared/product-provenance-profiles.json。
 * 使用商品的真实分类选择字段，不信任浏览器传入的 profileType。
 * 即使绕过前端，也不能保存未知字段、伪造选项、非法日期或不适用于当前子类型的内容。
 */
public final class ProductProvenanceRules {
    private ProductProvenanceRules() {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Option(String value, String label) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Field(String key, String label, String type, int max, List<Option> options, boolean required, List<String> when) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Profile(String id, List<String> categories, boolean planting, List<Field> fields, List<List<String>> dateOrder) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Contract(int version, List<Profile> profiles) {}
    private static final Contract CONTRACT = loadContract();
    private static Contract loadContract() {
        try (var input = ProductProvenanceRules.class.getResourceAsStream("/product-provenance-profiles.json")) {
            if (input == null) throw new IllegalStateException("缺少分类溯源字段契约，请从项目根目录保留 shared 文件夹重新构建");
            return new ObjectMapper().readValue(input, Contract.class);
        } catch (IOException error) { throw new IllegalStateException("分类溯源字段契约无法读取", error); }
    }
    public static int version() { return CONTRACT.version(); }
    private static Profile profile(String category) {
        return CONTRACT.profiles().stream().filter(item -> item.categories().contains(category)).findFirst()
                .orElseThrow(() -> bad("当前商品分类没有对应溯源表单"));
    }
    public static ProductProvenance normalize(String category, ProductProvenance value, List<ProductProvenance.Photo> photos) {
        Profile profile = profile(category);
        boolean legacyClient = text(value.profileType()).isEmpty();
        if (!legacyClient && !profile.id().equals(value.profileType())) throw bad("溯源类型与商品分类不一致，请重新选择商品分类");
        Map<String,String> details = normalizeDetails(profile, value.details(), legacyClient);
        if (profile.planting()) {
            if (value.sowingDate() != null && value.expectedMarketDate() != null && value.expectedMarketDate().isBefore(value.sowingDate()))
                throw bad("预计上市时间不能早于播种时间");
            if ("GREENHOUSE".equals(value.growingMethod()) && Boolean.FALSE.equals(value.greenhouse()))
                throw bad("大棚种植不能同时填写为未使用大棚");
        }
        ProductProvenance.LegacyPlanting legacy = value.legacyPlanting();
        // 旧版 JSON 没有 profileType：非种植商品的原字段迁入历史信息，而不是直接清空。
        if (legacy == null && !profile.planting() && legacyClient && hasPlantingValues(value)) {
            legacy = new ProductProvenance.LegacyPlanting(text(value.growingMethod()), value.farmyardManure(), value.greenhouse(),
                    text(value.fertilizerNotes()), value.sowingDate(), text(value.harvestCycle()), value.expectedMarketDate());
        }
        return new ProductProvenance(text(value.villageTown()), text(value.baseName()),
                profile.planting() ? text(value.growingMethod()) : "", profile.planting() ? value.farmyardManure() : null,
                profile.planting() ? value.greenhouse() : null, profile.planting() ? text(value.fertilizerNotes()) : "",
                profile.planting() ? value.sowingDate() : null, profile.planting() ? text(value.harvestCycle()) : "",
                profile.planting() ? value.expectedMarketDate() : null, text(value.productionDescription()),
                List.copyOf(photos), profile.id(), details, legacy);
    }
    private static Map<String,String> normalizeDetails(Profile profile, Map<String,String> source, boolean legacyClient) {
        Map<String,String> input = source == null ? Map.of() : source;
        Map<String,Field> fields = new LinkedHashMap<>();
        for (Field field : profile.fields()) fields.put(field.key(), field);
        for (String key : input.keySet()) if (!fields.containsKey(key)) throw bad("当前分类不支持溯源字段：" + key);
        Map<String,String> result = new LinkedHashMap<>();
        String subtype = text(input.get("subtype"));
        for (Field field : profile.fields()) {
            String value = text(input.get(field.key()));
            boolean active = field.when() == null || field.when().contains(subtype);
            if (!active) {
                if (!value.isEmpty()) throw bad("当前产品类型不适用：" + field.label());
                continue;
            }
            // 无 profileType 的旧请求仍可只提交共同资料；新表单必须明确选出需要的子类型。
            if (field.required() && value.isEmpty() && (!legacyClient || !input.isEmpty())) throw bad("请选择" + field.label());
            if (value.isEmpty()) continue;
            if (field.max() > 0 && value.length() > field.max()) throw bad(field.label() + "超出长度限制");
            if ("select".equals(field.type()) && field.options().stream().noneMatch(option -> option.value().equals(value)))
                throw bad("请选择有效的" + field.label());
            if ("date".equals(field.type())) {
                try { LocalDate.parse(value); }
                catch (DateTimeParseException error) { throw bad(field.label() + "格式无效，请使用 yyyy-MM-dd"); }
                if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw bad(field.label() + "格式无效，请使用 yyyy-MM-dd");
            }
            result.put(field.key(), value);
        }
        for (List<String> pair : profile.dateOrder() == null ? List.<List<String>>of() : profile.dateOrder()) {
            String start = result.get(pair.get(0)), end = result.get(pair.get(1));
            if (start != null && end != null && LocalDate.parse(end).isBefore(LocalDate.parse(start)))
                throw bad(fields.get(pair.get(1)).label() + "不能早于" + fields.get(pair.get(0)).label());
        }
        return Collections.unmodifiableMap(result);
    }
    private static boolean hasPlantingValues(ProductProvenance p) {
        return !text(p.growingMethod()).isEmpty() || p.farmyardManure() != null || p.greenhouse() != null
                || !text(p.fertilizerNotes()).isEmpty() || p.sowingDate() != null || !text(p.harvestCycle()).isEmpty() || p.expectedMarketDate() != null;
    }
    private static String text(String value) { return value == null ? "" : value.trim(); }
    private static ApiException bad(String message) { return new ApiException(HttpStatus.BAD_REQUEST, message); }
}
