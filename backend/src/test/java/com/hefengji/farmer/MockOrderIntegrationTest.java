package com.hefengji.farmer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import java.net.HttpCookie;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 独立 H2 验证模拟支付的状态机、账号隔离、库存预留 / 释放以及并发下单。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_mock_orders;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MockOrderIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13770000000L);
    // 测试中的不同客户端使用独立来源，避免整个回归套件共用 localhost 触发真实限流。
    static final AtomicLong CLIENTS = new AtomicLong();
    static final String PASSWORD = "Mock-order-2026";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;

    @Test void createWaitsForPaymentUsesServerPricesAndPreservesUnselectedCart() throws Exception {
        Client buyer = register(); String first = product(null, 0), second = product(null, 0);
        buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", List.of(selection(first, 2, true), selection(second, 3, false)))).andExpect(status().isOk());
        var request = input(buyer, List.of(Map.of("productId", first, "quantity", 2)));
        request.put("totalAmount", 0.01); request.put("status", "PAID"); request.put("buyerId", 1);
        JsonNode order = body(buyer.post("/orders", request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UNPAID"))
                .andExpect(jsonPath("$.totalAmount").value(25.0)).andExpect(jsonPath("$.items.length()").value(1)));
        assertThat(order.path("buyerId").asLong()).isEqualTo(buyer.id);
        assertThat(order.path("items").get(0).path("productName").asText()).isEqualTo("订单测试商品");
        assertThat(jdbc.queryForObject("SELECT status FROM shop_orders WHERE id=?", String.class, order.path("id").asLong())).isEqualTo("UNPAID");
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['"+first+"']").doesNotExist()).andExpect(jsonPath("$.items['"+second+"'].selected").value(false));
        buyer.get("/orders/"+order.path("id").asLong()).andExpect(jsonPath("$.items[0].price").value(12.5));
    }
    @Test void platformOrderCompletesThroughExplicitMockPaymentAndShipment() throws Exception {
        Client buyer = register(); long id = create(buyer, product(null, 0), 1);
        buyer.get("/orders/capabilities").andExpect(jsonPath("$.version").value("mock-orders-v1"));
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(status().isConflict());
        buyer.post("/orders/"+id+"/simulate-shipment", action(buyer)).andExpect(status().isNotFound());
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(jsonPath("$.status").value("PAID"));
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(jsonPath("$.status").value("PAID"));
        admin().post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "SF202611040001")).andExpect(jsonPath("$.status").value("SHIPPED"))
                .andExpect(jsonPath("$.items[0].trackingNumber").value("SF202611040001"));
        buyer.post("/orders/"+id+"/cancel", action(buyer)).andExpect(status().isConflict());
        buyer.get("/orders?status=SHIPPED").andExpect(jsonPath("$.total").value(1));
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(jsonPath("$.status").value("COMPLETED"));
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(jsonPath("$.status").value("COMPLETED"));
        buyer.get("/orders?status=COMPLETED").andExpect(jsonPath("$.total").value(1));
    }
    @Test void cancellationRestoresReservedFarmerStockExactlyOnce() throws Exception {
        Client farmer = farmer(), buyer = register(); String p = product(farmer.id, 5); long id = create(buyer, p, 2);
        assertThat(stock(p)).isEqualTo(3);
        long item = item(id);
        farmer.patch("/farmer/orders/"+item+"/shipment", Map.of("trackingNumber", "SF12345678")).andExpect(status().isConflict());
        farmer.get("/farmer/statistics").andExpect(jsonPath("$.salesQuantity").value(0));
        buyer.post("/orders/"+id+"/cancel", action(buyer)).andExpect(jsonPath("$.status").value("CANCELLED"));
        buyer.post("/orders/"+id+"/cancel", action(buyer)).andExpect(status().isOk());
        assertThat(stock(p)).isEqualTo(5);
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isConflict());
        farmer.get("/farmer/statistics").andExpect(jsonPath("$.salesAmount").value(0));
    }
    @Test void farmerShipmentIsPrivateAndUpdatesBuyerLogisticsAndStatistics() throws Exception {
        Client farmer = farmer(), otherFarmer = farmer(), buyer = register(); String p = product(farmer.id, 8); long id = create(buyer, p, 2);
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isOk());
        assertThat(stock(p)).isEqualTo(6);
        long item = item(id);
        otherFarmer.patch("/farmer/orders/"+item+"/shipment", Map.of("trackingNumber", "SF12345678")).andExpect(status().isNotFound());
        buyer.post("/orders/"+id+"/simulate-shipment", action(buyer)).andExpect(status().isNotFound());
        farmer.patch("/farmer/orders/"+item+"/shipment", Map.of("trackingNumber", "SF12345678")).andExpect(jsonPath("$.status").value("SHIPPED"))
                .andExpect(jsonPath("$.buyerPhone").value("13900001111"));
        farmer.patch("/farmer/orders/"+item+"/shipment", Map.of("trackingNumber", "SF99999999")).andExpect(status().isConflict());
        buyer.get("/orders/"+id).andExpect(jsonPath("$.status").value("SHIPPED")).andExpect(jsonPath("$.items[0].trackingNumber").value("SF12345678"));
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(jsonPath("$.status").value("COMPLETED"));
        farmer.get("/farmer/statistics").andExpect(jsonPath("$.orderCount").value(1)).andExpect(jsonPath("$.salesQuantity").value(2)).andExpect(jsonPath("$.salesAmount").value(25.0));
    }
    @Test void farmerGroupShipmentCombinesOwnItemsWithoutChangingAnotherFarmersShipment() throws Exception {
        Client farmer = farmer(), otherFarmer = farmer(), buyer = register();
        String first = product(farmer.id, 8), second = product(farmer.id, 8), other = product(otherFarmer.id, 8);
        List<Map<String, Object>> selections = List.of(selection(first, 2, true), selection(second, 3, true), selection(other, 4, true));
        buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", selections)).andExpect(status().isOk());
        long orderId = body(buyer.post("/orders", input(buyer, List.of(
                Map.of("productId", first, "quantity", 2), Map.of("productId", second, "quantity", 3), Map.of("productId", other, "quantity", 4)
        ))).andExpect(status().isOk())).path("id").asLong();
        buyer.post("/orders/"+orderId+"/pay", action(buyer)).andExpect(status().isOk());

        JsonNode farmerPage = body(farmer.get("/farmer/orders/groups"));
        JsonNode farmerOrder = findFarmerOrder(farmerPage, orderId);
        assertThat(farmerOrder).isNotNull();
        assertThat(farmerOrder.path("items").size()).isEqualTo(2);
        assertThat(farmerOrder.path("totalQuantity").asInt()).isEqualTo(5);

        farmer.patch("/farmer/orders/"+orderId+"/shipment-group", Map.of("trackingNumber", "bad!"))
                .andExpect(status().isBadRequest());
        farmer.patch("/farmer/orders/"+orderId+"/shipment-group", Map.of("trackingNumber", "SF-GROUP-12345"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shipments.length()").value(1))
                .andExpect(jsonPath("$.shipments[0].items.length()").value(2));
        assertThat(jdbc.queryForList("SELECT item_status, tracking_number FROM shop_order_items WHERE order_id=? AND farmer_id=?", orderId, farmer.id))
                .allSatisfy(line -> { assertThat(line.get("ITEM_STATUS")).isEqualTo("SHIPPED"); assertThat(line.get("TRACKING_NUMBER")).isEqualTo("SF-GROUP-12345"); });
        assertThat(jdbc.queryForMap("SELECT item_status, tracking_number FROM shop_order_items WHERE order_id=? AND farmer_id=?", orderId, otherFarmer.id))
                .containsEntry("ITEM_STATUS", "PAID").containsEntry("TRACKING_NUMBER", "");

        JsonNode buyerOrder = body(buyer.get("/orders/"+orderId));
        assertThat(buyerOrder.path("shipmentGroups").size()).isEqualTo(2);
        JsonNode buyerFarmerGroup = findShipmentGroup(buyerOrder, farmer.id);
        JsonNode buyerOtherGroup = findShipmentGroup(buyerOrder, otherFarmer.id);
        assertThat(buyerFarmerGroup.path("shipments").size()).isEqualTo(1);
        assertThat(buyerFarmerGroup.path("shipments").get(0).path("items").size()).isEqualTo(2);
        assertThat(buyerOtherGroup.path("status").asText()).isEqualTo("PAID");
        assertThat(buyerOtherGroup.path("shipments").size()).isZero();

        buyer.post("/orders/"+orderId+"/receipt", receipt(buyer,orderId)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_order_items WHERE order_id=? AND farmer_id=? AND item_status='COMPLETED'", Long.class, orderId, farmer.id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE order_id=? AND farmer_id=?", String.class, orderId, otherFarmer.id)).isEqualTo("PAID");
    }
    private JsonNode findFarmerOrder(JsonNode page, long orderId) {
        for (JsonNode value : page.path("items")) if (value.path("orderId").asLong() == orderId) return value;
        return null;
    }
    private JsonNode findShipmentGroup(JsonNode order, long farmerId) {
        for (JsonNode value : order.path("shipmentGroups")) if (value.path("farmerId").asLong(-1) == farmerId) return value;
        return null;
    }
    @Test void mixedOrdersKeepUnshippedItemsWhenReceivingOtherItems() throws Exception {
        Client farmer = farmer(), buyer = register(); String local = product(null, 0), fresh = product(farmer.id, 5);
        buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", List.of(selection(local,1,true),selection(fresh,1,true)))).andExpect(status().isOk());
        long id = body(buyer.post("/orders", input(buyer,List.of(Map.of("productId",local,"quantity",1),Map.of("productId",fresh,"quantity",1)))).andExpect(status().isOk())).path("id").asLong();
        buyer.post("/orders/"+id+"/pay", action(buyer));
        admin().post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "SF202611040002")).andExpect(jsonPath("$.status").value("SHIPPED")).andExpect(jsonPath("$.items.length()").value(1));
        buyer.get("/orders/"+id).andExpect(jsonPath("$.status").value("PARTIAL_SHIPPED"));
        buyer.get("/orders?status=PAID").andExpect(jsonPath("$.total").value(1));
        buyer.get("/orders?status=SHIPPED").andExpect(jsonPath("$.total").value(1));
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(jsonPath("$.status").value("PARTIAL_SHIPPED"));
        Long item = jdbc.queryForObject("SELECT id FROM shop_order_items WHERE order_id=? AND farmer_id=?", Long.class,id,farmer.id);
        farmer.patch("/farmer/orders/"+item+"/shipment",Map.of("trackingNumber","YT12345678")).andExpect(status().isOk());
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(jsonPath("$.status").value("COMPLETED"));
    }
    @Test void anotherBuyerCannotReadPayCancelShipOrReceiveAnOrder() throws Exception {
        Client buyer = register(), other = register(); long id = create(buyer,product(null,0),1);
        other.get("/orders/"+id).andExpect(status().isNotFound());
        other.get("/orders").andExpect(jsonPath("$.total").value(0));
        for(String operation:List.of("pay","cancel","simulate-shipment","receipt"))other.post("/orders/"+id+"/"+operation, operation.equals("receipt") ? receipt(other,id) : action(other)).andExpect(status().isNotFound());
        buyer.post("/orders/"+id+"/pay",action(other)).andExpect(status().isConflict());
        new Client().get("/orders").andExpect(status().isUnauthorized());
        mvc.perform(buyer.withCookies(post("/api/orders/"+id+"/pay")).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(action(buyer)))).andExpect(status().isForbidden());
    }
    @Test void changedCartDuplicateAndInvalidRequestsNeverCreateOrders() throws Exception {
        Client buyer = register(); String p = product(null,0); bag(buyer,p,2);
        buyer.post("/orders",input(buyer,List.of(Map.of("productId",p,"quantity",1)))).andExpect(status().isConflict());
        buyer.post("/orders",input(buyer,List.of(Map.of("productId",p,"quantity",2),Map.of("productId",p,"quantity",2)))).andExpect(status().isBadRequest());
        var wrong=input(buyer,List.of(Map.of("productId",p,"quantity",2)));wrong.put("expectedUserId",buyer.id+1);buyer.post("/orders",wrong).andExpect(status().isConflict());
        var blank=input(buyer,List.of(Map.of("productId",p,"quantity",2)));blank.put("recipient"," ");buyer.post("/orders",blank).andExpect(status().isBadRequest());
        var nullItem=input(buyer,List.of(Map.of("productId",p,"quantity",2)));nullItem.put("items",Collections.singletonList(null));buyer.post("/orders",nullItem).andExpect(status().isBadRequest());
        jdbc.update("UPDATE shop_products SET price=99999999.99 WHERE id=?",p);bag(buyer,p,999);
        buyer.post("/orders",input(buyer,List.of(Map.of("productId",p,"quantity",999)))).andExpect(status().isBadRequest());
        buyer.get("/orders?status=BAD").andExpect(status().isBadRequest());
        buyer.get("/orders?page=-1").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_orders WHERE buyer_id=?",Long.class,buyer.id)).isZero();
    }
    @Test void farmerCannotAddOrOrderOwnProduct() throws Exception {
        Client farmer = farmer();
        String ownProduct = product(farmer.id, 3);
        Map<String, Object> selection = selection(ownProduct, 1, true);

        farmer.put("/shopping/cart", Map.of("expectedUserId", farmer.id, "items", List.of(selection)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("农户不能购买自己的商品"));
        farmer.get("/shopping/cart").andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());

        // 模拟限制上线前遗留的购物袋记录，订单创建仍必须在服务端再次拦截。
        jdbc.update("INSERT INTO user_cart_items(user_id,product_id,quantity,selected,updated_at) VALUES (?,?,?,?,?)",
                farmer.id, ownProduct, 1, true, java.sql.Timestamp.from(Instant.now()));
        farmer.post("/orders", input(farmer, List.of(Map.of("productId", ownProduct, "quantity", 1))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("农户不能购买自己的商品"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_orders WHERE buyer_id=?", Long.class, farmer.id)).isZero();
        farmer.get("/shopping/cart").andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }
    @Test void farmerCannotPayAnExistingOrderForTheirOwnProduct() throws Exception {
        Client buyer = register();
        String product = product(null, 0);
        long orderId = create(buyer, product, 1);
        // 商品下单后账号获批成为农户，历史待付款订单也不能继续购买自家商品。
        jdbc.update("UPDATE shop_products SET owner_id=? WHERE id=?", buyer.id, product);
        jdbc.update("UPDATE users SET role='FARMER',farmer_status='APPROVED' WHERE id=?", buyer.id);

        buyer.post("/orders/" + orderId + "/pay", action(buyer))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("农户不能购买自己的商品"));
        assertThat(jdbc.queryForObject("SELECT status FROM shop_orders WHERE id=?", String.class, orderId)).isEqualTo("UNPAID");
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE order_id=?", String.class, orderId)).isEqualTo("UNPAID");
    }
    @Test void insufficientOrUnpublishedStockRollsBackWholeOrderAndCart() throws Exception {
        Client farmer=farmer(),buyer=register();String p=product(farmer.id,1);bag(buyer,p,2);
        buyer.post("/orders",input(buyer,List.of(Map.of("productId",p,"quantity",2)))).andExpect(status().isConflict());
        assertThat(stock(p)).isEqualTo(1);
        jdbc.update("UPDATE shop_products SET published=false WHERE id=?",p);
        buyer.post("/orders",input(buyer,List.of(Map.of("productId",p,"quantity",2)))).andExpect(status().isBadRequest());
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['"+p+"'].quantity").value(2));
        buyer.get("/orders").andExpect(jsonPath("$.total").value(0));
    }
    @Test void simultaneousBuyersCannotOversellLastFarmerProduct() throws Exception {
        Client farmer=farmer(),a=register(),b=register();String p=product(farmer.id,1);bag(a,p,1);bag(b,p,1);
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start=new CountDownLatch(1);
            var first=executor.submit(()->{start.await();return a.post("/orders",input(a,List.of(Map.of("productId",p,"quantity",1)))).andReturn().getResponse().getStatus();});
            var second=executor.submit(()->{start.await();return b.post("/orders",input(b,List.of(Map.of("productId",p,"quantity",1)))).andReturn().getResponse().getStatus();});
            start.countDown();assertThat(List.of(first.get(20,TimeUnit.SECONDS),second.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
            assertThat(stock(p)).isZero();
        }finally{executor.shutdownNow();}
    }
    @Test void concurrentRepeatCheckoutCreatesOnlyOneOrder() throws Exception {
        Client buyer=register();String p=product(null,0);bag(buyer,p,1);
        // 两个请求使用同一份已获得的 CSRF/Cookie，避免测试客户端在并行任务中改写 Map。
        var csrf=buyer.get("/auth/csrf").andReturn();buyer.capture(csrf);String token=json.readTree(csrf.getResponse().getContentAsString()).path("token").asText();
        byte[] payload=json.writeValueAsBytes(input(buyer,List.of(Map.of("productId",p,"quantity",1))));
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try{
            CountDownLatch start=new CountDownLatch(1);Callable<Integer> submit=()->{start.await();return mvc.perform(buyer.withCookies(post("/api/orders")).header("X-XSRF-TOKEN",token).contentType(MediaType.APPLICATION_JSON).content(payload)).andReturn().getResponse().getStatus();};
            var a=executor.submit(submit);var b=executor.submit(submit);start.countDown();assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,400);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_orders WHERE buyer_id=?",Long.class,buyer.id)).isEqualTo(1);
        }finally{executor.shutdownNow();}
    }
    @Test void deletingBuyerReleasesUnpaidStockAndRemovesPrivateOrderData() throws Exception {
        Client farmer=farmer(),buyer=register();String p=product(farmer.id,5);long id=create(buyer,p,2);
        String code=body(buyer.post("/account/security/codes",Map.of("expectedUserId",buyer.id,"currentPassword",PASSWORD,"action","DELETE_ACCOUNT"))
                .andExpect(status().isOk())).path("developmentCode").asText();
        buyer.deleteWithBody("/account/security",Map.of("expectedUserId",buyer.id,"currentPassword",PASSWORD,"code",code,"confirmed",true)).andExpect(status().isOk());
        assertThat(stock(p)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_orders WHERE id=?",Long.class,id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_order_items WHERE order_id=?",Long.class,id)).isZero();
    }
    @Test void paidCancellationRefundsRestoresStockOnceAndHasPrivateAfterSaleDetails() throws Exception {
        Client farmer = farmer(), buyer = register(), stranger = register();
        String p = product(farmer.id, 7); long id = create(buyer, p, 2);
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isOk());
        farmer.get("/farmer/statistics").andExpect(jsonPath("$.salesQuantity").value(2));
        buyer.post("/orders/"+id+"/cancel", action(buyer)).andExpect(jsonPath("$.status").value("REFUNDED"));
        buyer.post("/orders/"+id+"/cancel", action(buyer)).andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(stock(p)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE order_id=?", String.class, id)).isEqualTo("REFUNDED");
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isConflict());
        farmer.patch("/farmer/orders/"+item(id)+"/shipment", Map.of("trackingNumber", "SFREFUND123")).andExpect(status().isConflict());
        farmer.get("/farmer/statistics").andExpect(jsonPath("$.salesAmount").value(0));
        buyer.get("/orders?status=AFTER_SALE").andExpect(jsonPath("$.total").value(1));
        buyer.get("/orders/"+id+"/after-sale").andExpect(jsonPath("$.refundAmount").value(25.0)).andExpect(jsonPath("$.mockRefund").value(true)).andExpect(jsonPath("$.processedAt").isNotEmpty());
        stranger.get("/orders/"+id+"/after-sale").andExpect(status().isNotFound());
    }
    @Test void addressUpdatesBothBuyerAndFarmerSnapshotsAndRejectsShipmentRace() throws Exception {
        Client farmer = farmer(), buyer = register(), other = register(); long id = create(buyer, product(farmer.id, 5), 1);
        var address = new LinkedHashMap<String,Object>(Map.of("expectedUserId", buyer.id, "recipient", "新收货人", "phone", "13812345678", "address", "四川省成都市新地址88号"));
        buyer.put("/orders/"+id+"/address", address).andExpect(jsonPath("$.recipient").value("新收货人"));
        buyer.get("/orders/"+id).andExpect(jsonPath("$.address").value("四川省成都市新地址88号"));
        farmer.get("/farmer/orders").andExpect(jsonPath("$.items[0].buyerPhone").value("13812345678")).andExpect(jsonPath("$.items[0].recipient").value("新收货人"));
        address.put("expectedUserId", other.id); other.put("/orders/"+id+"/address", address).andExpect(status().isNotFound());
        buyer.put("/orders/"+id+"/address", address).andExpect(status().isConflict());
        address.put("expectedUserId", buyer.id); address.put("phone", "123"); buyer.put("/orders/"+id+"/address", address).andExpect(status().isBadRequest());
        address.put("phone", "13812345678");
        buyer.post("/orders/"+id+"/pay", action(buyer));
        buyer.put("/orders/"+id+"/address", address).andExpect(status().isOk());
        farmer.patch("/farmer/orders/"+item(id)+"/shipment", Map.of("trackingNumber", "SFADDRESS123")).andExpect(status().isOk());
        buyer.put("/orders/"+id+"/address", address).andExpect(status().isConflict());
        buyer.post("/orders/"+id+"/cancel", action(buyer)).andExpect(status().isConflict());
    }
    @Test void deletingTerminalOrdersPersistsWithoutDeletingSellerHistory() throws Exception {
        Client farmer = farmer(), buyer = register(), other = register(); String p = product(farmer.id, 5); long id = create(buyer, p, 1);
        buyer.deleteWithBody("/orders/"+id, action(buyer)).andExpect(status().isConflict());
        other.deleteWithBody("/orders/"+id, action(other)).andExpect(status().isNotFound());
        buyer.post("/orders/"+id+"/pay", action(buyer));
        farmer.patch("/farmer/orders/"+item(id)+"/shipment", Map.of("trackingNumber", "SFDELETE123"));
        buyer.deleteWithBody("/orders/"+id, action(buyer)).andExpect(status().isConflict());
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id));
        buyer.deleteWithBody("/orders/"+id, action(buyer)).andExpect(jsonPath("$.buyerId").value(buyer.id));
        for (String status : List.of("ALL", "COMPLETED", "AFTER_SALE")) buyer.get("/orders?status="+status).andExpect(jsonPath("$.total").value(0));
        buyer.get("/orders/"+id).andExpect(status().isNotFound());
        buyer.get("/orders/"+id+"/after-sale").andExpect(status().isNotFound());
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isNotFound());
        farmer.get("/farmer/orders").andExpect(jsonPath("$.total").value(1));
        farmer.get("/farmer/statistics").andExpect(jsonPath("$.salesAmount").value(12.5));
        assertThat(jdbc.queryForObject("SELECT status FROM shop_orders WHERE id=?", String.class, id)).isEqualTo("DELETED_COMPLETED");
        assertThat(stock(p)).isEqualTo(4);
    }
    @Test void cancelledAndRefundedOrdersCanBeRemovedAndUnpaidCancellationDoesNotRefund() throws Exception {
        Client buyer = register(); long unpaid = create(buyer, product(null, 0), 1), paid = create(buyer, product(null, 0), 1);
        buyer.post("/orders/"+unpaid+"/cancel", action(buyer));
        buyer.get("/orders/"+unpaid+"/after-sale").andExpect(jsonPath("$.refundAmount").value(0));
        buyer.post("/orders/"+paid+"/pay", action(buyer)); buyer.post("/orders/"+paid+"/cancel", action(buyer));
        buyer.get("/orders?status=AFTER_SALE").andExpect(jsonPath("$.total").value(2));
        buyer.deleteWithBody("/orders/"+unpaid, action(buyer)).andExpect(status().isOk());
        buyer.deleteWithBody("/orders/"+paid, action(buyer)).andExpect(status().isOk());
        buyer.get("/orders?status=AFTER_SALE").andExpect(jsonPath("$.total").value(0));
        buyer.get("/orders").andExpect(jsonPath("$.total").value(0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_order_items WHERE order_id IN (?,?)", Long.class, unpaid, paid)).isEqualTo(2);
    }
    @Test void onlyAdministratorsCanShipPlatformItemsAndRefundedOrdersCannotShip() throws Exception {
        Client buyer = register(), farmer = farmer(), admin = admin(); long id = create(buyer, product(null, 0), 1);
        buyer.get("/admin/orders").andExpect(status().isForbidden());
        farmer.post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "SFROLE123")).andExpect(status().isForbidden());
        buyer.post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "SFROLE123")).andExpect(status().isForbidden());
        admin.post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "SFROLE123")).andExpect(status().isConflict());
        buyer.post("/orders/"+id+"/pay", action(buyer));
        admin.post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", " ")).andExpect(status().isBadRequest());
        buyer.post("/orders/"+id+"/cancel", action(buyer));
        admin.post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "SFROLE123")).andExpect(status().isConflict());
        admin.get("/admin/orders?status=REFUNDED").andExpect(status().isOk());
        long farmerOrder = create(buyer, product(farmer.id, 5), 1); buyer.post("/orders/"+farmerOrder+"/pay", action(buyer));
        admin.post("/admin/orders/"+farmerOrder+"/shipment", Map.of("trackingNumber", "SFROLE123")).andExpect(status().isConflict());
        // 管理员 Cookie 仅对 /admin 生效，不会被当成农户登录凭证。
        admin.patch("/farmer/orders/"+item(farmerOrder)+"/shipment", Map.of("trackingNumber", "SFROLE123")).andExpect(status().isUnauthorized());
    }
    @Test void administratorSourceFiltersRunBeforePaginationAndSplitMixedOrderAmounts() throws Exception {
        Client buyer = register(), farmer = farmer(), admin = admin();
        String official = product(null, 0), fresh = product(farmer.id, 6);
        buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", List.of(selection(official,1,true),selection(fresh,2,true)))).andExpect(status().isOk());
        long id = body(buyer.post("/orders", input(buyer, List.of(Map.of("productId",official,"quantity",1),Map.of("productId",fresh,"quantity",2)))).andExpect(status().isOk())).path("id").asLong();
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isOk());
        admin.get("/admin/orders?source=OFFICIAL&status=PAID&size=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id)).andExpect(jsonPath("$.items[0].items.length()").value(1))
                .andExpect(jsonPath("$.items[0].totalAmount").value(12.5)).andExpect(jsonPath("$.items[0].items[0].farmerId").isEmpty())
                .andExpect(jsonPath("$.items[0].items[0].image").value("https://example.com/order.jpg"));
        admin.get("/admin/orders?source=FARMER&status=PAID&size=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id)).andExpect(jsonPath("$.items[0].items.length()").value(1))
                .andExpect(jsonPath("$.items[0].totalAmount").value(25.0)).andExpect(jsonPath("$.items[0].items[0].farmerId").value(farmer.id));
        admin.post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber","SFSPLIT123")).andExpect(status().isOk());
        admin.get("/admin/orders?source=OFFICIAL&status=SHIPPED&size=1").andExpect(jsonPath("$.items[0].id").value(id));
        admin.get("/admin/orders?source=FARMER&status=PAID&size=1").andExpect(jsonPath("$.items[0].id").value(id));
        buyer.get("/orders/"+id).andExpect(jsonPath("$.status").value("PARTIAL_SHIPPED"));
        admin.get("/admin/orders?source=INVALID").andExpect(status().isBadRequest());
        admin.get("/admin/orders?source=FARMER&page=-1").andExpect(status().isBadRequest());
        buyer.get("/admin/orders?source=FARMER").andExpect(status().isForbidden());
    }
    @Test void buyerCountBadgesUseAllOrdersRespectMixedStatusesAndDeletedOrders() throws Exception {
        Client buyer = register(), other = register(), farmer = farmer(), admin = admin();
        long id = create(buyer, product(null,0), 1);
        buyer.get("/orders/counts").andExpect(jsonPath("$.buyerId").value(buyer.id)).andExpect(jsonPath("$.all").value(1)).andExpect(jsonPath("$.unpaid").value(1));
        other.get("/orders/counts").andExpect(jsonPath("$.all").value(0));
        new Client().get("/orders/counts").andExpect(status().isUnauthorized());
        buyer.post("/orders/"+id+"/pay",action(buyer));
        buyer.get("/orders/counts").andExpect(jsonPath("$.unpaid").value(0)).andExpect(jsonPath("$.unshipped").value(1));
        admin.post("/admin/orders/"+id+"/shipment",Map.of("trackingNumber","SFCOUNTS123"));
        buyer.get("/orders/counts").andExpect(jsonPath("$.unshipped").value(0)).andExpect(jsonPath("$.unreceived").value(1));
        buyer.post("/orders/"+id+"/receipt", receipt(buyer,id));
        buyer.get("/orders/counts").andExpect(jsonPath("$.unreceived").value(0)).andExpect(jsonPath("$.unreviewed").value(1));
        buyer.deleteWithBody("/orders/"+id,action(buyer));
        buyer.get("/orders/counts").andExpect(jsonPath("$.all").value(0)).andExpect(jsonPath("$.unreviewed").value(0));
        long cancelled=create(buyer,product(null,0),1); buyer.post("/orders/"+cancelled+"/cancel",action(buyer));
        long refunded=create(buyer,product(null,0),1); buyer.post("/orders/"+refunded+"/pay",action(buyer)); buyer.post("/orders/"+refunded+"/cancel",action(buyer));
        buyer.get("/orders/counts").andExpect(jsonPath("$.afterSale").value(2)).andExpect(jsonPath("$.all").value(2));
        String platform=product(null,0),fresh=product(farmer.id,3);
        buyer.put("/shopping/cart",Map.of("expectedUserId",buyer.id,"items",List.of(selection(platform,1,true),selection(fresh,1,true))));
        long mixed=body(buyer.post("/orders",input(buyer,List.of(Map.of("productId",platform,"quantity",1),Map.of("productId",fresh,"quantity",1))))).path("id").asLong();
        buyer.post("/orders/"+mixed+"/pay",action(buyer));admin.post("/admin/orders/"+mixed+"/shipment",Map.of("trackingNumber","SFMIXCOUNT123"));
        buyer.get("/orders/counts").andExpect(jsonPath("$.unshipped").value(1)).andExpect(jsonPath("$.unreceived").value(1)).andExpect(jsonPath("$.all").value(3));
    }
    @Test void interventionRequiresReasonPersistsAuditAndIsVisibleOnlyToParticipants() throws Exception {
        Client buyer=register(),stranger=register(),farmer=farmer(),otherFarmer=farmer(),admin=admin();
        long id=create(buyer,product(farmer.id,5),1);buyer.post("/orders/"+id+"/pay",action(buyer));
        String endpoint="/admin/orders/"+id+"/intervention";
        admin.post(endpoint,Map.of("expectedAdminId",admin.id,"reason","   ")).andExpect(status().isBadRequest());
        admin.post(endpoint,Map.of("expectedAdminId",admin.id,"reason","字".repeat(501))).andExpect(status().isBadRequest());
        admin.post(endpoint,Map.of("expectedAdminId",admin.id+1,"reason","买家反馈品质问题，平台介入协调")).andExpect(status().isConflict());
        buyer.post(endpoint,Map.of("expectedAdminId",admin.id,"reason","越权请求")).andExpect(status().isForbidden());
        farmer.post(endpoint,Map.of("expectedAdminId",admin.id,"reason","越权请求")).andExpect(status().isForbidden());
        admin.post(endpoint,Map.of("expectedAdminId",admin.id,"reason","  买家反馈品质问题，平台介入协调  ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("买家反馈品质问题，平台介入协调")).andExpect(jsonPath("$.adminId").value(admin.id)).andExpect(jsonPath("$.createdAt").isNotEmpty());
        assertThat(jdbc.queryForObject("SELECT reason FROM order_interventions WHERE order_id=?",String.class,id)).isEqualTo("买家反馈品质问题，平台介入协调");
        admin.post(endpoint,Map.of("expectedAdminId",admin.id,"reason","试图覆盖原记录")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_interventions WHERE order_id=?",Long.class,id)).isEqualTo(1);
        buyer.get("/orders/"+id).andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.interventions[0].reason").value("买家反馈品质问题，平台介入协调"));
        farmer.get("/farmer/orders").andExpect(jsonPath("$.items[0].interventions[0].orderId").value(id));
        otherFarmer.get("/farmer/orders").andExpect(jsonPath("$.total").value(0));
        stranger.get("/orders/"+id).andExpect(status().isNotFound());
        admin.get("/admin/orders?source=FARMER&size=1").andExpect(jsonPath("$.items[0].interventions[0].reason").value("买家反馈品质问题，平台介入协调"));
    }
    @Test void interventionRejectsOfficialUnpaidCancelledAndRefundedOrders() throws Exception {
        Client buyer=register(),farmer=farmer(),admin=admin();
        long official=create(buyer,product(null,0),1);buyer.post("/orders/"+official+"/pay",action(buyer));
        var request=Map.of("expectedAdminId",admin.id,"reason","核实售后情况");
        admin.post("/admin/orders/"+official+"/intervention",request).andExpect(status().isConflict());
        long unpaid=create(buyer,product(farmer.id,5),1);admin.post("/admin/orders/"+unpaid+"/intervention",request).andExpect(status().isConflict());
        buyer.post("/orders/"+unpaid+"/cancel",action(buyer));admin.post("/admin/orders/"+unpaid+"/intervention",request).andExpect(status().isConflict());
        long paid=create(buyer,product(farmer.id,5),1);buyer.post("/orders/"+paid+"/pay",action(buyer));buyer.post("/orders/"+paid+"/cancel",action(buyer));
        admin.post("/admin/orders/"+paid+"/intervention",request).andExpect(status().isConflict());
    }
    @Test void missingAuditTableDoesNotBreakOrderBrowsingAndGivesExplicitUpgradeResponse() throws Exception {
        Client buyer=register(),farmer=farmer(),admin=admin();long id=create(buyer,product(farmer.id,4),1);
        buyer.post("/orders/"+id+"/pay",action(buyer));
        jdbc.execute("DROP TABLE order_interventions");
        try {
            buyer.get("/orders").andExpect(status().isOk()).andExpect(jsonPath("$.interventionAvailable").value(false));
            buyer.get("/orders/"+id).andExpect(status().isOk()).andExpect(jsonPath("$.interventions.length()").value(0));
            buyer.get("/orders/counts").andExpect(status().isOk()).andExpect(jsonPath("$.unshipped").value(1));
            admin.get("/admin/orders?source=FARMER").andExpect(status().isOk()).andExpect(jsonPath("$.interventionAvailable").value(false));
            admin.post("/admin/orders/"+id+"/intervention",Map.of("expectedAdminId",admin.id,"reason","平台介入协调"))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Enable-OrderInterventions.ps1")));
        } finally {
            jdbc.execute("CREATE TABLE order_interventions (id BIGINT AUTO_INCREMENT PRIMARY KEY,order_id BIGINT NOT NULL UNIQUE,admin_id BIGINT NOT NULL,admin_name VARCHAR(80) NOT NULL,reason VARCHAR(500) NOT NULL,status VARCHAR(20) NOT NULL,created_at TIMESTAMP(6) NOT NULL)");
        }
    }
    Client admin() throws Exception {
        String username = "orderadmin" + NEXT.incrementAndGet();
        jdbc.update("INSERT INTO admin_accounts(username,password_hash,display_name,enabled,created_at) VALUES (?,?,?,?,?)", username, passwords.encode(PASSWORD), "订单测试管理员", true, java.sql.Timestamp.from(Instant.now()));
        Client client = new Client();
        client.id = body(client.post("/admin/login", Map.of("username", username, "password", PASSWORD, "agreed", true, "remember", false)).andExpect(status().isOk())).path("admin").path("id").asLong();
        return client;
    }
    @Test void selectiveReceiptOnlyUpdatesChosenItemsAcrossMixedMerchants() throws Exception {
        Client buyer=register(),farmer=farmer();
        String apple=product(null,0),tomato=product(null,0),beef=product(farmer.id,8),cheese=product(farmer.id,8);
        long order=multiOrder(buyer,List.of(apple,tomato,beef,cheese));
        buyer.post("/orders/"+order+"/pay",action(buyer)).andExpect(status().isOk());
        var ids=jdbc.queryForList("SELECT id FROM shop_order_items WHERE order_id=? AND farmer_id=? ORDER BY id",Long.class,order,farmer.id);
        for(long id:ids)farmer.patch("/farmer/orders/"+id+"/shipment",Map.of("trackingNumber","SF202611079999")).andExpect(status().isOk());
        long chosen=jdbc.queryForObject("SELECT id FROM shop_order_items WHERE order_id=? AND product_id=?",Long.class,order,cheese);
        var request=Map.of("expectedUserId",buyer.id,"itemIds",List.of(chosen));
        buyer.post("/orders/"+order+"/receipt",request).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL_SHIPPED"));
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE order_id=? AND product_id=?",String.class,order,cheese)).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE order_id=? AND product_id=?",String.class,order,beef)).isEqualTo("SHIPPED");
        assertThat(jdbc.queryForList("SELECT item_status FROM shop_order_items WHERE order_id=? AND farmer_id IS NULL",String.class,order)).containsOnly("PAID");
        buyer.get("/orders/counts").andExpect(jsonPath("$.unshipped").value(1)).andExpect(jsonPath("$.unreceived").value(1));
        // 再次提交同一件商品，不能把未勾选的另一件已发货商品顺带收货。
        buyer.post("/orders/"+order+"/receipt",request).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE order_id=? AND product_id=?",String.class,order,beef)).isEqualTo("SHIPPED");
    }
    @Test void receiptRejectsEmptyDuplicateUnshippedForeignAndStaleSelectionsAtomically() throws Exception {
        Client buyer=register(),other=register();String first=product(null,0),second=product(null,0);long order=multiOrder(buyer,List.of(first,second));
        var ids=jdbc.queryForList("SELECT id FROM shop_order_items WHERE order_id=? ORDER BY id",Long.class,order);
        long shipped=ids.get(0),unpaid=ids.get(1);
        jdbc.update("UPDATE shop_order_items SET item_status='SHIPPED',tracking_number='SF202611071234' WHERE id=?",shipped);
        jdbc.update("UPDATE shop_orders SET status='PARTIAL_SHIPPED' WHERE id=?",order);
        String url="/orders/"+order+"/receipt";
        buyer.post(url,action(buyer)).andExpect(status().isBadRequest());
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of())).andExpect(status().isBadRequest());
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of(shipped,shipped))).andExpect(status().isBadRequest());
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of(-1L))).andExpect(status().isBadRequest());
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",Collections.nCopies(101,shipped))).andExpect(status().isBadRequest());
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of(shipped,unpaid))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT item_status FROM shop_order_items WHERE id=?",String.class,shipped)).isEqualTo("SHIPPED");
        jdbc.update("UPDATE shop_order_items SET item_status='CANCELLED' WHERE id=?",unpaid);
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of(unpaid))).andExpect(status().isConflict());
        long foreignOrder=create(other,product(null,0),1),foreignItem=item(foreignOrder);
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of(shipped,foreignItem))).andExpect(status().isBadRequest());
        other.post(url,Map.of("expectedUserId",other.id,"itemIds",List.of(shipped))).andExpect(status().isNotFound());
        buyer.post(url,Map.of("expectedUserId",other.id,"itemIds",List.of(shipped))).andExpect(status().isConflict());
        buyer.post(url,Map.of("expectedUserId",buyer.id,"itemIds",List.of(shipped))).andExpect(status().isOk());
    }
    long multiOrder(Client buyer,List<String> productIds)throws Exception{
        buyer.put("/shopping/cart",Map.of("expectedUserId",buyer.id,"items",productIds.stream().map(id -> selection(id,1,true)).toList())).andExpect(status().isOk());
        return body(buyer.post("/orders",input(buyer,productIds.stream().map(id -> Map.<String,Object>of("productId",id,"quantity",1)).toList())).andExpect(status().isOk())).path("id").asLong();
    }
    Client farmer() throws Exception {Client value=register();jdbc.update("UPDATE users SET role='FARMER',farmer_status='APPROVED' WHERE id=?",value.id);return value;}
    String product(Long owner,int stock){String id="test-"+UUID.randomUUID();var now=java.sql.Timestamp.from(Instant.now());jdbc.update("INSERT INTO shop_products(id,name,category,origin,description,price,unit,badge,image,images,featured,published,created_at,updated_at,owner_id,stock,approval_status,review_note) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",id,"订单测试商品","蔬菜","禾风镇","测试商品介绍",12.5,"/ 500g","现采","https://example.com/order.jpg","",0,true,now,now,owner,stock,"APPROVED","");return id;}
    int stock(String id){return jdbc.queryForObject("SELECT stock FROM shop_products WHERE id=?",Integer.class,id);}
    long item(long id){return jdbc.queryForObject("SELECT id FROM shop_order_items WHERE order_id=?",Long.class,id);}
    Map<String,Object> selection(String id,int quantity,boolean selected){return Map.of("productId",id,"quantity",quantity,"selected",selected);}
    void bag(Client buyer,String p,int quantity)throws Exception{buyer.put("/shopping/cart",Map.of("expectedUserId",buyer.id,"items",List.of(selection(p,quantity,true)))).andExpect(status().isOk());}
    Map<String,Object> input(Client buyer,List<Map<String,Object>> selected){return new LinkedHashMap<>(Map.of("expectedUserId",buyer.id,"recipient","订单买家","phone","13900001111","address","四川省成都市禾风镇1号","items",selected));}
    Map<String,Object> receipt(Client buyer,long orderId) {
        List<Long> selected=jdbc.queryForList("SELECT id FROM shop_order_items WHERE order_id=? AND item_status='SHIPPED' ORDER BY id",Long.class,orderId);
        if(selected.isEmpty()) selected=jdbc.queryForList("SELECT id FROM shop_order_items WHERE order_id=? ORDER BY id",Long.class,orderId);
        return Map.of("expectedUserId",buyer.id,"itemIds",selected);
    }
    Map<String,Object> action(Client buyer){return Map.of("expectedUserId",buyer.id);}
    long create(Client buyer,String p,int quantity)throws Exception{bag(buyer,p,quantity);return body(buyer.post("/orders",input(buyer,List.of(Map.of("productId",p,"quantity",quantity)))).andExpect(status().isOk())).path("id").asLong();}
    Client register() throws Exception {
        Client client = new Client(); client.phone = Long.toString(NEXT.incrementAndGet());
        String code = body(client.post("/auth/codes", Map.of("phone", client.phone, "purpose", "REGISTER"))
                .andExpect(status().isOk())).path("developmentCode").asText();
        client.id = body(client.post("/auth/register", Map.of("phone", client.phone, "password", PASSWORD, "code", code, "agreed", true))
                .andExpect(status().isOk())).path("user").path("id").asLong();
        return client;
    }
    JsonNode body(ResultActions result) throws Exception { return json.readTree(result.andReturn().getResponse().getContentAsString()); }
    class Client {
        final long clientNumber = CLIENTS.incrementAndGet();
        final String remoteAddress = "198.18." + ((clientNumber / 254) % 254) + "." + (clientNumber % 254 + 1);
        final Map<String, String> cookies = new LinkedHashMap<>();
        Long id; String phone;
        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) {
            request.with(value -> { value.setRemoteAddr(remoteAddress); return value; });
            return cookies.isEmpty() ? request : request.cookie(cookies.entrySet().stream().map(e -> new Cookie(e.getKey(), e.getValue())).toArray(Cookie[]::new));
        }
        ResultActions get(String path) throws Exception { return mvc.perform(withCookies(MockMvcRequestBuilders.get("/api" + path))); }
        ResultActions post(String path, Object body) throws Exception { return write(MockMvcRequestBuilders.post("/api" + path), body); }
        ResultActions put(String path, Object body) throws Exception { return write(MockMvcRequestBuilders.put("/api" + path), body); }
        ResultActions patch(String path, Object body) throws Exception { return write(MockMvcRequestBuilders.patch("/api" + path), body); }
        ResultActions deleteWithBody(String path, Object value) throws Exception { return write(MockMvcRequestBuilders.delete("/api" + path), value); }
        ResultActions delete(String path) throws Exception { return write(MockMvcRequestBuilders.delete("/api" + path), Map.of()); }
        ResultActions write(MockHttpServletRequestBuilder request, Object body) throws Exception {
            var csrf = get("/auth/csrf").andExpect(status().isOk()).andReturn(); capture(csrf);
            request.header("X-XSRF-TOKEN", json.readTree(csrf.getResponse().getContentAsString()).path("token").asText());
            var result = mvc.perform(withCookies(request).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
            capture(result.andReturn()); return result;
        }
        void capture(MvcResult result) {
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) for (HttpCookie cookie : HttpCookie.parse(header)) {
                if (cookie.getMaxAge() == 0) cookies.remove(cookie.getName()); else cookies.put(cookie.getName(), cookie.getValue());
            }
        }
    }
}
