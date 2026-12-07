package com.hefengji.catalog;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.List;

/** 首次启用目录时导入原有 16 件商品；使用页面配置记录作为标记，重启不会还原后台修改或删除。 */
@Component
public class CatalogBootstrap implements ApplicationRunner {
    private final ProductRepository products;
    private final SiteContentRepository content;
    private final ObjectMapper json;
    public CatalogBootstrap(ProductRepository products, SiteContentRepository content, ObjectMapper json) { this.products = products; this.content = content; this.json = json; }
    private record Seed(String id, String name, String category, String origin, String description,
                        java.math.BigDecimal price, String unit, String badge, String image, int featured) {}
    @Override @Transactional
    public void run(ApplicationArguments args) throws Exception {
        if (content.existsById(1)) return;
        try (var stream = new ClassPathResource("catalog-seed.json").getInputStream()) {
            List<Seed> seeds = json.readValue(stream, new TypeReference<List<Seed>>() {});
            for (Seed seed : seeds) {
                if (products.existsById(seed.id())) continue;
                ShopProduct p = new ShopProduct();
                p.id = seed.id(); p.name = seed.name(); p.category = seed.category(); p.origin = seed.origin(); p.description = seed.description();
                p.price = seed.price(); p.unit = seed.unit(); p.badge = seed.badge(); p.image = seed.image(); p.featured = seed.featured(); p.published = true;
                p.createdAt = Instant.now(); p.updatedAt = p.createdAt; products.save(p);
            }
        }
        SiteContent c = new SiteContent(); c.id = 1;
        c.announcement = "顺时而食 · 把田野的好时节带回家";
        c.heroTitle = "把田野的\n好时节，带回家。";
        c.heroSubtitle = "顺着时令去耕种，跟着节气去采摘。\n每一口新鲜，都有它自己的来处。";
        c.updatedAt = Instant.now(); content.save(c);
    }
}

