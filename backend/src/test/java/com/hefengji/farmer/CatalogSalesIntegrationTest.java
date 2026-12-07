package com.hefengji.farmer;

import com.hefengji.catalog.CatalogDtos;
import com.hefengji.catalog.CatalogService;
import com.hefengji.catalog.ProductRepository;
import com.hefengji.catalog.ShopProduct;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 销量统计使用 H2 内存数据库；每个测试结束后回滚，不写入本机 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogSalesIntegrationTest {
    @Autowired CatalogService catalog;
    @Autowired ProductRepository products;
    @Autowired FarmerOrderItemRepository items;
    @Autowired MockMvc mvc;

    @Test
    void sumsPaidShippedAndCompletedQuantitiesForEachProduct() {
        ShopProduct farmer = product(10001L, true);
        ShopProduct platform = product(null, true);
        item(farmer, "PAID", 2);
        item(farmer, "SHIPPED", 3);
        item(farmer, "COMPLETED", 4);
        item(farmer, "UNPAID", 50);
        item(farmer, "CANCELLED", 60);
        item(farmer, "REFUNDED", 70);
        item(platform, "PAID", 7);
        assertThat(view(farmer).salesQuantity()).isEqualTo(9L);
        assertThat(view(platform).salesQuantity()).isEqualTo(7L);
    }

    @Test
    void followsPaymentAndRefundChangesWithoutAnExtraCounter() {
        ShopProduct product = product(null, true);
        assertThat(view(product).salesQuantity()).isZero();
        FarmerOrderItem line = item(product, "UNPAID", 5);
        assertThat(view(product).salesQuantity()).isZero();
        line.status = "PAID";
        items.saveAndFlush(line);
        assertThat(view(product).salesQuantity()).isEqualTo(5L);
        line.status = "REFUNDED";
        items.saveAndFlush(line);
        assertThat(view(product).salesQuantity()).isZero();
    }

    @Test
    void publicEndpointIncludesSalesWithoutExposingPrivateOrderInformation() throws Exception {
        ShopProduct visible = product(null, true);
        ShopProduct hidden = product(null, false);
        item(visible, "PAID", 8);
        item(hidden, "PAID", 90);
        assertThat(catalog.catalog().products()).noneMatch(value -> value.id().equals(hidden.id()));
        String body = mvc.perform(get("/api/catalog"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products[?(@.id == '" + visible.id() + "')].salesQuantity").value(8))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("buyerPhone", "buyerNickname", "trackingNumber");
    }

    private CatalogDtos.ProductView view(ShopProduct product) {
        return catalog.catalog().products().stream().filter(value -> value.id().equals(product.id())).findFirst().orElseThrow();
    }

    private ShopProduct product(Long ownerId, boolean published) {
        ShopProduct product = new ShopProduct();
        product.initializeFarmer("sales-" + UUID.randomUUID(), Instant.now());
        product.updateFarmer("销量测试商品", "蔬菜", "测试产地", "销量统计测试", new BigDecimal("12.50"),
                "/ 500g", "测试角标", "https://example.com/product.jpg", 20, Instant.now());
        product.setOwnerId(ownerId);
        product.setPublished(published);
        return products.saveAndFlush(product);
    }

    private FarmerOrderItem item(ShopProduct product, String status, int quantity) {
        FarmerOrderItem line = new FarmerOrderItem();
        line.orderId = 99001L;
        line.productId = product.id();
        line.farmerId = product.ownerId();
        line.productName = product.name();
        line.price = product.price();
        line.quantity = quantity;
        line.status = status;
        line.buyerId = 99002L;
        line.buyerNickname = "测试买家";
        line.buyerPhone = "13900000000";
        line.recipient = "测试收货人";
        line.address = "测试地址";
        line.createdAt = Instant.now();
        return items.saveAndFlush(line);
    }
}