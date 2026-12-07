package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import com.hefengji.catalog.ProductRepository;
import com.hefengji.catalog.ShopProduct;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 全部使用 H2 内存库并事务回滚，不向本机 MySQL 写测试订单。 */
@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class OverviewAnalyticsIntegrationTest {
    static final long A = 88001L, B = 88002L;
    static final Instant NOW = Instant.parse("2026-11-08T03:00:00Z");
    @Autowired OverviewAnalyticsService service;
    @Autowired FarmerOrderItemRepository items;
    @Autowired ProductRepository products;
    @Autowired MockMvc mvc;

    @Test void emptyFarmerHasRealZerosAndCompleteDateWindows() {
        var seven = service.dashboardAt(A, 7, NOW);
        assertThat(seven.totals().orderCount()).isZero();
        assertThat(seven.totals().salesAmount()).isEqualByComparingTo("0");
        assertThat(seven.topProducts()).isEmpty();
        assertThat(seven.categories()).hasSize(9).allMatch(row -> row.count() == 0);
        assertThat(seven.orderStatuses()).hasSize(8).allMatch(row -> row.count() == 0);
        assertThat(seven.trend()).hasSize(7).allMatch(row -> row.amount().signum() == 0);
        assertThat(seven.trend().get(0).date()).isEqualTo(LocalDate.of(2026, 11, 2));
        assertThat(service.dashboardAt(A, 30, NOW).trend()).hasSize(30);
    }

    @Test void salesExcludeUnpaidCancelledAndRefundedWithoutCountingOtherFarmers() {
        ShopProduct own = product(A, "蔬菜"), other = product(B, "水果"), platform = product(null, "粮油");
        line(own, 101, "PAID", 2, NOW); line(own, 102, "SHIPPED", 3, NOW); line(own, 103, "COMPLETED", 4, NOW);
        line(own, 104, "UNPAID", 50, NOW); line(own, 105, "CANCELLED", 60, NOW); line(own, 106, "REFUNDED", 70, NOW);
        line(other, 107, "PAID", 100, NOW); line(platform, 108, "PAID", 10, NOW);
        var ownView = service.dashboardAt(A, 7, NOW);
        assertThat(ownView.totals().orderCount()).isEqualTo(6);
        assertThat(ownView.totals().paidOrderCount()).isEqualTo(3);
        assertThat(ownView.totals().salesQuantity()).isEqualTo(9);
        assertThat(ownView.totals().salesAmount()).isEqualByComparingTo("90.00");
        assertThat(ownView.period().salesAmount()).isEqualByComparingTo("90.00");
        assertThat(ownView.topProducts()).hasSize(1);
        assertThat(service.dashboardAt(null, 7, NOW).totals().salesQuantity()).isEqualTo(119);
    }

    @Test void mixedMerchantOrdersAreDeduplicatedAndShipmentStatusIsScoped() {
        ShopProduct own = product(A, "蔬菜"), other = product(B, "水果");
        line(own, 201, "PAID", 2, NOW); line(own, 201, "PAID", 3, NOW); line(other, 201, "SHIPPED", 4, NOW);
        var admin = service.dashboardAt(null, 7, NOW);
        assertThat(admin.totals().orderCount()).isEqualTo(1);
        assertThat(admin.period().paidOrderCount()).isEqualTo(1);
        assertThat(admin.trend().get(6).orderCount()).isEqualTo(1);
        assertThat(state(admin, "PARTIAL_SHIPPED")).isEqualTo(1);
        assertThat(state(service.dashboardAt(A, 7, NOW), "PAID")).isEqualTo(1);
        assertThat(state(service.dashboardAt(B, 7, NOW), "SHIPPED")).isEqualTo(1);
        assertThat(service.dashboardAt(A, 7, NOW).totals().salesAmount()).isEqualByComparingTo("50.00");
    }

    @Test void dailySeriesUsesBeijingMidnightAndExclusiveEndAndFillsMissingDays() {
        ShopProduct own = product(A, "蔬菜");
        line(own, 301, "PAID", 99, Instant.parse("2026-11-01T15:59:59Z"));
        line(own, 302, "PAID", 1, Instant.parse("2026-11-01T16:00:00Z"));
        line(own, 303, "PAID", 2, Instant.parse("2026-11-07T15:59:59Z"));
        line(own, 304, "PAID", 3, Instant.parse("2026-11-07T16:00:00Z"));
        line(own, 305, "PAID", 99, Instant.parse("2026-11-08T16:00:00Z"));
        var view = service.dashboardAt(A, 7, NOW);
        assertThat(view.timezone()).isEqualTo("Asia/Shanghai");
        assertThat(view.trend().get(0).quantity()).isEqualTo(1);
        assertThat(view.trend().get(1).quantity()).isZero();
        assertThat(view.trend().get(5).quantity()).isEqualTo(2);
        assertThat(view.trend().get(6).quantity()).isEqualTo(3);
        assertThat(view.period().salesQuantity()).isEqualTo(6);
        assertThat(view.period().paidOrderCount()).isEqualTo(3);
        assertThat(service.dashboardAt(A, 30, NOW).period().salesQuantity()).isEqualTo(105);
    }

    @Test void rankingAggregatesProductIdsAcrossNameChangesAndLimitsToFive() {
        ShopProduct bestseller = null;
        for(int index = 1; index <= 7; index++) {
            ShopProduct p = product(A, "蔬菜"); line(p, 400 + index, "COMPLETED", index, NOW);
            if(index == 7) bestseller = p;
        }
        var renamed = line(bestseller, 420, "PAID", 10, NOW); renamed.productName = "商品修改后的名称快照"; items.saveAndFlush(renamed);
        var view = service.dashboardAt(A, 7, NOW);
        assertThat(view.topProducts()).hasSize(5);
        assertThat(view.topProducts().get(0).id()).isEqualTo(bestseller.id());
        assertThat(view.topProducts().get(0).quantity()).isEqualTo(17);
        assertThat(view.topProducts().stream().map(OverviewAnalyticsDtos.RankedProduct::id).distinct()).hasSize(5);
    }

    @Test void categoryCountsIncludePendingAndOfflineAndRemainOwnerSpecific() {
        ShopProduct a = product(A, "禽蛋鲜肉"), b = product(A, "清野芳集");
        a.setApprovalStatus("PENDING"); a.setPublished(false); b.setPublished(false); products.saveAndFlush(a); products.saveAndFlush(b);
        product(B, "禽蛋鲜肉");
        var categories = service.dashboardAt(A, 7, NOW).categories();
        assertThat(categories.stream().mapToLong(OverviewAnalyticsDtos.Slice::count).sum()).isEqualTo(2);
        assertThat(categories.stream().filter(row -> row.code().equals("禽蛋鲜肉")).findFirst().orElseThrow().count()).isEqualTo(1);
        assertThat(categories.stream().filter(row -> row.code().equals("清野芳集")).findFirst().orElseThrow().count()).isEqualTo(1);
    }

    @Test void everyOrderHasExactlyOneStateIncludingPartialAndClosedAfterSale() {
        ShopProduct p = product(A, "蔬菜");
        long id = 501;
        for(String state : List.of("UNPAID", "PAID", "SHIPPED", "COMPLETED", "CANCELLED", "REFUNDED")) line(p, id++, state, 1, NOW);
        line(p, 510, "PAID", 1, NOW); line(p, 510, "COMPLETED", 1, NOW);
        line(p, 511, "CANCELLED", 1, NOW); line(p, 511, "REFUNDED", 1, NOW);
        var view = service.dashboardAt(A, 7, NOW);
        assertThat(view.totals().orderCount()).isEqualTo(8);
        assertThat(view.orderStatuses()).allMatch(row -> row.count() == 1);
    }

    @Test void refundsImmediatelyDisappearFromSalesButRemainInOrderHistory() {
        ShopProduct p = product(A, "蔬菜"); FarmerOrderItem i = line(p, 601, "PAID", 2, NOW);
        assertThat(service.dashboardAt(A, 7, NOW).totals().salesAmount()).isEqualByComparingTo("20.00");
        i.status = "REFUNDED"; items.saveAndFlush(i);
        var view = service.dashboardAt(A, 7, NOW);
        assertThat(view.totals().salesAmount()).isEqualByComparingTo("0");
        assertThat(view.topProducts()).isEmpty(); assertThat(state(view, "REFUNDED")).isEqualTo(1);
    }

    @Test void endpointsEnforceRolesAndIgnoreClientSuppliedOwnerIdWithoutLeakingPii() throws Exception {
        line(product(A, "蔬菜"), 701, "PAID", 2, Instant.now());
        line(product(B, "水果"), 702, "PAID", 99, Instant.now());
        mvc.perform(get("/api/admin/analytics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/farmer/analytics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/analytics").with(user("member").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/farmer/analytics").with(user("member").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/analytics").with(farmer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/farmer/analytics").with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/analytics").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        String json = mvc.perform(get("/api/farmer/analytics").param("ownerId", Long.toString(B)).with(farmer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totals.salesQuantity").value(2))
                .andExpect(jsonPath("$.trend.length()").value(7)).andReturn().getResponse().getContentAsString();
        assertThat(json).doesNotContain("buyerNickname", "buyerPhone", "address", "trackingNumber", "测试隐私买家");
    }

    @Test void endpointRejectsUnsupportedRanges() throws Exception {
        for(String days : List.of("0", "-1", "31", "999", "abc")) mvc.perform(get("/api/admin/analytics").param("days", days).with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/analytics").param("days", "30").with(user("admin").roles("ADMIN"))).andExpect(status().isOk()).andExpect(jsonPath("$.trend.length()").value(30));
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor farmer() {
        var principal = new AuthDtos.UserView(A, "13900000000", "统计测试农户", "", "", null, "", "", "", null, "FARMER", "APPROVED", "统计农场", "13900000000", "");
        return authentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_FARMER"))));
    }
    private long state(OverviewAnalyticsDtos.Dashboard view, String code) { return view.orderStatuses().stream().filter(row -> row.code().equals(code)).findFirst().orElseThrow().count(); }
    private ShopProduct product(Long owner, String category) {
        ShopProduct p = new ShopProduct(); p.initializeFarmer("charts-" + UUID.randomUUID(), NOW);
        p.updateFarmer("统计测试商品", category, "测试产地", "统计测试简介", new BigDecimal("10.00"), "/ 份", "", "/api/product-images/test.jpg", 100, NOW);
        p.setOwnerId(owner); p.setPublished(true); p.setApprovalStatus("APPROVED"); return products.saveAndFlush(p);
    }
    private FarmerOrderItem line(ShopProduct product, long orderId, String status, int quantity, Instant when) {
        FarmerOrderItem item = new FarmerOrderItem(); item.orderId = orderId; item.productId = product.id(); item.farmerId = product.ownerId();
        item.productName = product.name(); item.price = product.price(); item.quantity = quantity; item.status = status;
        item.buyerId = 88999L; item.buyerNickname = "测试隐私买家"; item.buyerPhone = "13900000000"; item.recipient = "测试收货人"; item.address = "测试地址"; item.createdAt = when;
        return items.saveAndFlush(item);
    }
}
