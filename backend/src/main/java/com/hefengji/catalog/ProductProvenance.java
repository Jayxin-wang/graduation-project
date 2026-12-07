package com.hefengji.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 商品级产地图文溯源：一个商品对应一份资料，不引入批次、批次库存或订单批次。
 * null 代表尚未填写；Boolean 使用包装类型，区分“未说明”和“否”，避免误导消费者。
 * 图片和商品轮播图分开保存，只允许当前农户上传的公开商品图片，不使用入驻身份证明。
 */
public record ProductProvenance(
        @NotBlank @Size(max = 80) String villageTown,
        @NotBlank @Size(max = 80) String baseName,
        @Pattern(regexp = "^(OPEN_FIELD|GREENHOUSE|UNDERSTORY|HYDROPONIC|OTHER|NOT_APPLICABLE)?$") String growingMethod,
        Boolean farmyardManure,
        Boolean greenhouse,
        @Size(max = 200) String fertilizerNotes,
        LocalDate sowingDate,
        @Size(max = 120) String harvestCycle,
        LocalDate expectedMarketDate,
        @Size(max = 2000) String productionDescription,
        @Size(max = 8) List<@NotNull @Valid Photo> photos,
        @Size(max = 30) String profileType,
        @Size(max = 16) Map<@NotBlank @Size(max = 40) String, @NotNull @Size(max = 500) String> details,
        @Valid LegacyPlanting legacyPlanting) {
    /** 旧版非种植类商品的通用字段单独保留，避免升级时丢失或误解释为养殖/加工事实。 */
    public record LegacyPlanting(
            @Pattern(regexp = "^(OPEN_FIELD|GREENHOUSE|UNDERSTORY|HYDROPONIC|OTHER|NOT_APPLICABLE)?$") String growingMethod,
            Boolean farmyardManure, Boolean greenhouse,
            @Size(max = 200) String fertilizerNotes, LocalDate sowingDate,
            @Size(max = 120) String harvestCycle, LocalDate expectedMarketDate) {}
    public record Photo(@NotBlank @Size(max = 1000) String url,
                        @Size(max = 120) String caption) {}
}
