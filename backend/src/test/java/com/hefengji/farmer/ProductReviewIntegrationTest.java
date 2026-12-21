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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import java.net.HttpCookie;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 独立内存库验证收货评价，不读写开发 MySQL 和真实用户订单。 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:hefengji_reviews;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
    "app.review.image-directory=./target/test-review-images"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductReviewIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13680000000L);
    static final String PASSWORD = "Review-test-2026";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProductReviewRepository reviews;
    @Autowired PasswordEncoder passwords;
    @BeforeEach void upgradeTestSchemaOnly() {
        for (String ddl : List.of("order_item_id BIGINT", "product_rating DECIMAL(2,1)", "logistics_rating DECIMAL(2,1)",
                "service_rating DECIMAL(2,1)", "overall_rating DECIMAL(3,2)", "images TEXT"))
            jdbc.execute("ALTER TABLE product_comments ADD COLUMN IF NOT EXISTS " + ddl);
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_review_order_item ON product_comments(order_item_id)");
        assertThat(reviews.ready()).isTrue();
    }
    private String miniLogin(Client client) throws Exception {
        var credentials = Map.of("phone", client.phone, "password", PASSWORD, "agreed", true);
        return "Bearer " + body(mvc.perform(post("/api/auth/mini-password").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(credentials))).andExpect(status().isOk())).path("token").asText();
    }
    private ResultActions miniPost(String session, String path, Object data) throws Exception {
        return mvc.perform(post("/api" + path).header(HttpHeaders.AUTHORIZATION, session)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data)));
    }

    @Test void miniFarmerCanPublishAndShipSingleAndRemainingItemsForWebBuyer() throws Exception {
        Client seller = farmer(), buyer = register();
        String session = miniLogin(seller), first = product(seller.id, 5), second = product(seller.id, 4);
        for (boolean published : List.of(false, true)) {
            mvc.perform(put("/api/farmer/products/" + first + "/publication").header(HttpHeaders.AUTHORIZATION, session)
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("published", published))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(published));
        }
        buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", List.of(
                selection(first, 1, true), selection(second, 1, true)))).andExpect(status().isOk());
        long order = body(buyer.post("/orders", input(buyer, List.of(Map.of("productId", first, "quantity", 1),
                Map.of("productId", second, "quantity", 1)))).andExpect(status().isOk())).path("id").asLong();
        buyer.post("/orders/" + order + "/pay", action(buyer)).andExpect(status().isOk());
        long line = jdbc.queryForObject("SELECT id FROM shop_order_items WHERE order_id=? AND product_id=?", Long.class, order, first);
        miniPost(session, "/farmer/orders/" + line + "/shipment", Map.of("trackingNumber", "SF100001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SHIPPED"));
        buyer.get("/orders/" + order).andExpect(jsonPath("$.status").value("PARTIAL_SHIPPED"));
        miniPost(session, "/farmer/orders/" + order + "/shipment-group", Map.of("trackingNumber", "SF100002"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shipments.length()").value(2));
        buyer.get("/orders/" + order).andExpect(jsonPath("$.status").value("SHIPPED"));
    }

    @Test void miniBuyerAndWebShareMixedCheckoutSplitShipmentsReceiptsAndReviews() throws Exception {
        Client buyer = register(), farmer = farmer();
        String farm = product(farmer.id, 5), platform = product(null, 0), saved = product(null, 0);
        String session = miniLogin(buyer);
        var lines = List.of(selection(farm, 2, true), selection(platform, 1, true), selection(saved, 1, false));
        var snapshot = body(buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", lines,
                "expectedCart", Map.of())).andExpect(status().isOk())).path("items");
        var input = input(buyer, List.of(Map.of("productId", farm, "quantity", 2, "expectedPrice", "12.50"),
                Map.of("productId", platform, "quantity", 1, "expectedPrice", "12.50")));
        var created = body(miniPost(session, "/orders", input).andExpect(status().isOk())
                .andExpect(jsonPath("$.shipmentGroups.length()").value(2)).andExpect(jsonPath("$.totalAmount").value(37.5)));
        long id = created.path("id").asLong();
        String url = "/orders/" + id;
        assertThat(stock(farm)).isEqualTo(3);
        var stale = Map.of("expectedUserId", buyer.id, "items", lines, "expectedCart", snapshot);
        buyer.put("/shopping/cart", stale).andExpect(status().isConflict());
        mvc.perform(put("/api/auth/mini-cart").header(HttpHeaders.AUTHORIZATION, session)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(stale))).andExpect(status().isConflict());
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['"+saved+"'].selected").value(false))
                .andExpect(jsonPath("$.items['"+farm+"']").doesNotExist()).andExpect(jsonPath("$.items['"+platform+"']").doesNotExist());
        buyer.get(url).andExpect(jsonPath("$.status").value("UNPAID"));
        miniPost(session, url + "/pay", action(buyer)).andExpect(jsonPath("$.status").value("PAID"));
        farmer.get("/farmer/orders/groups").andExpect(jsonPath("$.items[0].orderId").value(id))
                .andExpect(jsonPath("$.items[0].items.length()").value(1));
        farmer.patch("/farmer/orders/"+id+"/shipment-group", Map.of("trackingNumber", "SF12345678")).andExpect(status().isOk());
        mvc.perform(get("/api"+url).header(HttpHeaders.AUTHORIZATION, session)).andExpect(jsonPath("$.status").value("PARTIAL_SHIPPED"));
        long farmItem = jdbc.queryForObject("SELECT id FROM shop_order_items WHERE order_id=? AND farmer_id=?", Long.class, id, farmer.id);
        miniPost(session, url + "/receipt", Map.of("expectedUserId", buyer.id, "itemIds", List.of(farmItem))).andExpect(status().isOk());
        miniPost(session, path(id, farmItem), review(buyer, 5, 4, 5, "新鲜好吃", List.of())).andExpect(status().isCreated());
        buyer.get(url+"/reviews").andExpect(jsonPath("$.items[0].review.content").value("新鲜好吃"));
        administrator().post("/admin/orders/"+id+"/shipment", Map.of("trackingNumber", "YT12345678")).andExpect(status().isOk());
        buyer.post(url+"/receipt", receipt(buyer,id)).andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(get("/api/orders/counts").header(HttpHeaders.AUTHORIZATION, session)).andExpect(jsonPath("$.unreviewed").value(1));
        mvc.perform(get("/api/orders?status=UNREVIEWED").header(HttpHeaders.AUTHORIZATION, session)).andExpect(jsonPath("$.items[0].id").value(id));
    }

    @Test void farmerCanBuyDirectlyWithoutRewritingCartAndWebOrdersUseTheSameBuyer() throws Exception {
        Client buyer = farmer(), seller = farmer();
        String session = miniLogin(buyer), other = miniLogin(seller);
        String farm = product(seller.id, 4), own = product(buyer.id, 3);
        bag(buyer, farm, 3);
        var direct = input(buyer, List.of(Map.of("productId", farm, "quantity", 2, "expectedPrice", "12.50")));
        miniPost(session, "/orders", direct).andExpect(status().isConflict());
        miniPost(session, "/orders/buy-now", input(buyer, List.of(Map.of("productId", own, "quantity", 1)))).andExpect(status().isConflict());
        miniPost(session, "/orders/buy-now", input(buyer, List.of(Map.of("productId", farm, "quantity", 1, "expectedPrice", "1.00")))).andExpect(status().isConflict());
        miniPost(session, "/orders/buy-now", input(buyer, List.of(Map.of("productId", farm, "quantity", 5)))).andExpect(status().isConflict());
        assertThat(stock(farm)).isEqualTo(4);
        long id = body(miniPost(session, "/orders/buy-now", direct).andExpect(status().isOk())).path("id").asLong();
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['"+farm+"'].quantity").value(3)).andExpect(jsonPath("$.items['"+farm+"'].selected").value(true));
        assertThat(stock(farm)).isEqualTo(2);
        buyer.post("/orders/"+id+"/pay", action(buyer)).andExpect(status().isOk());
        miniPost(session, "/orders/"+id+"/cancel", action(buyer)).andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(stock(farm)).isEqualTo(4);
        long webId = create(buyer, farm, 1);
        mvc.perform(get("/api/orders/"+webId).header(HttpHeaders.AUTHORIZATION, session)).andExpect(jsonPath("$.buyerId").value(buyer.id));
        mvc.perform(get("/api/orders/"+webId).header(HttpHeaders.AUTHORIZATION, other)).andExpect(status().isNotFound());
        mvc.perform(buyer.withCookies(get("/api/orders/"+webId)).header(HttpHeaders.AUTHORIZATION, "Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(buyer.withCookies(post("/api/orders/"+webId+"/pay")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(action(buyer)))).andExpect(status().isForbidden());
        miniPost(session, "/orders/"+webId+"/cancel", action(buyer)).andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test void receivedPurchasePublishesHalfStarsAndMasksPrivateData() throws Exception {
        Client buyer = register(), farmer = farmer(); String p = product(farmer.id, 9); long order = received(buyer, farmer, p); long item = item(order);
        buyer.get("/orders/"+order).andExpect(jsonPath("$.items[0].canReview").value(true));
        JsonNode published = body(buyer.post(path(order,item), review(buyer,4.5,4.0,5.0,"番茄很新鲜，包装也很用心",List.of()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.review.overallRating").value(4.5)));
        assertThat(published.path("orderItemId").asLong()).isEqualTo(item);
        JsonNode page = body(new Client().get("/products/"+p+"/reviews").andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.count").value(1)).andExpect(jsonPath("$.summary.overallRating").value(4.5)));
        assertThat(page.path("items").get(0).has("buyerId")).isFalse();
        assertThat(page.toString()).doesNotContain(buyer.phone,"13900001111","四川省成都市");
        assertThat(page.path("items").get(0).path("author").asText()).endsWith("***");
        buyer.get("/orders/"+order).andExpect(jsonPath("$.items[0].reviewed").value(true)).andExpect(jsonPath("$.items[0].canReview").value(false));
        buyer.get("/orders/"+order+"/reviews").andExpect(jsonPath("$.items[0].orderItemId").value(item));
        buyer.get("/orders/counts").andExpect(jsonPath("$.unreviewed").value(0));
        buyer.get("/orders?status=UNREVIEWED").andExpect(jsonPath("$.total").value(0));
        buyer.post(path(order,item),review(buyer,5,5,5,"重复提交",List.of())).andExpect(status().isConflict());
    }
    @Test void threeDimensionsHaveEqualWeightAndServerComputesOverall() throws Exception {
        Client buyer = register(); String p = product(null,0); long order = completedFixture(buyer,p);
        var payload=review(buyer,0.5,4.0,5.0,"如实记录体验",List.of()); payload.put("overallRating",5.0);
        buyer.post(path(order,item(order)),payload).andExpect(status().isCreated()).andExpect(jsonPath("$.review.overallRating").value(3.17));
        new Client().get("/products/"+p+"/reviews").andExpect(jsonPath("$.summary.overallRating").value(3.17));
    }
    @Test void rejectsInvalidScoresBlankTextAndTooManyImages() throws Exception {
        Client buyer=register(); long order=completedFixture(buyer,product(null,0)); long item=item(order);
        for(double score : new double[]{0, -0.5, 5.5, 3.3, 4.25}) buyer.post(path(order,item),review(buyer,score,4,4,"测试",List.of())).andExpect(status().isBadRequest());
        buyer.post(path(order,item),review(buyer,4,4,4,"   ",List.of())).andExpect(status().isBadRequest());
        buyer.post(path(order,item),review(buyer,4,4,4,"a".repeat(501),List.of())).andExpect(status().isBadRequest());
        buyer.post(path(order,item),review(buyer,4,4,4,"图片太多",Collections.nCopies(7,"/test.jpg"))).andExpect(status().isBadRequest());
        assertThat(reviews.existsForItem(item)).isFalse();
    }
    @Test void requiresOwnershipCurrentIdentityReceiptAndLogin() throws Exception {
        Client buyer=register(),other=register(); long order=create(buyer,product(null,0),1),item=item(order);
        buyer.post(path(order,item),review(buyer,4,4,4,"未收货不能评价",List.of())).andExpect(status().isConflict());
        other.post(path(order,item),review(other,4,4,4,"别人的订单",List.of())).andExpect(status().isNotFound());
        other.get("/orders/"+order+"/reviews").andExpect(status().isNotFound());
        var wrong=review(buyer,4,4,4,"身份过期",List.of()); wrong.put("expectedUserId",other.id);
        buyer.post(path(order,item),wrong).andExpect(status().isConflict());
        new Client().post(path(order,item),review(buyer,4,4,4,"访客不能评价",List.of())).andExpect(status().isUnauthorized());
        buyer.post("/orders/"+order+"/pay",action(buyer)).andExpect(status().isOk());
        buyer.post(path(order,item),review(buyer,4,4,4,"待发货不能评价",List.of())).andExpect(status().isConflict());
    }
    @Test void partialReceiptAndMultipleItemsStayPendingUntilAllEligibleItemsReviewed() throws Exception {
        Client buyer=register();String first=product(null,0),second=product(null,0),third=product(null,0);
        List<Map<String,Object>> selections=List.of(selection(first,1,true),selection(second,1,true),selection(third,1,true));
        buyer.put("/shopping/cart",Map.of("expectedUserId",buyer.id,"items",selections)).andExpect(status().isOk());
        long order=body(buyer.post("/orders",input(buyer,List.of(Map.of("productId",first,"quantity",1),Map.of("productId",second,"quantity",1),Map.of("productId",third,"quantity",1))))).path("id").asLong();
        jdbc.update("UPDATE shop_order_items SET item_status=CASE WHEN product_id=? THEN 'PAID' ELSE 'COMPLETED' END WHERE order_id=?",third,order);
        jdbc.update("UPDATE shop_orders SET status='PARTIAL_SHIPPED' WHERE id=?",order);
        var ids=jdbc.queryForList("SELECT id FROM shop_order_items WHERE order_id=? AND item_status='COMPLETED' ORDER BY id",Long.class,order);
        buyer.get("/orders?status=UNREVIEWED").andExpect(jsonPath("$.total").value(1));
        buyer.get("/orders/counts").andExpect(jsonPath("$.unreviewed").value(1));
        buyer.post(path(order,ids.get(0)),review(buyer,4,4,4,"第一件",List.of())).andExpect(status().isCreated());
        buyer.get("/orders?status=UNREVIEWED").andExpect(jsonPath("$.total").value(1));
        buyer.post(path(order,ids.get(1)),review(buyer,4,4,4,"第二件",List.of())).andExpect(status().isCreated());
        buyer.get("/orders/counts").andExpect(jsonPath("$.unreviewed").value(0)).andExpect(jsonPath("$.unshipped").value(1));
    }
    @Test void photosArePrivateUntilPublishedAndPublishedPhotosCannotBeDeletedAsDrafts() throws Exception {
        Client buyer=register(),other=register();String p=product(null,0);long order=completedFixture(buyer,p),item=item(order);
        String url=body(upload(buyer,order,item,png())).path("url").asText();
        mvc.perform(get(url)).andExpect(status().isNotFound());
        long otherOrder=completedFixture(other,product(null,0));
        other.post(path(otherOrder,item(otherOrder)),review(other,5,5,5,"盗用图片",List.of(url))).andExpect(status().isBadRequest());
        buyer.post(path(order,item),review(buyer,4.5,4,5,"晒图评价",List.of(url))).andExpect(status().isCreated());
        mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG));
        new Client().get("/products/"+p+"/reviews?withImages=true").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items[0].images[0]").value(url));
        buyer.delete("/orders/"+order+"/items/"+item+"/review-images?expectedUserId="+buyer.id+"&url="+url).andExpect(status().isConflict());
    }
    @Test void validatesRealImagesAndCanRemoveUnpublishedDraft() throws Exception {
        Client buyer=register();long order=completedFixture(buyer,product(null,0)),item=item(order);
        upload(buyer,order,item,new MockMultipartFile("file","fake.png","image/png","not an image".getBytes())).andExpect(status().isBadRequest());
        upload(buyer,order,item,new MockMultipartFile("file","large.png","image/png",new byte[5*1024*1024+1])).andExpect(status().isBadRequest());
        String url=body(upload(buyer,order,item,png()).andExpect(status().isOk())).path("url").asText();
        buyer.post(path(order,item),review(buyer,4,4,4,"重复图片",List.of(url,url))).andExpect(status().isBadRequest());
        buyer.delete("/orders/"+order+"/items/"+item+"/review-images?expectedUserId="+buyer.id+"&url="+url).andExpect(status().isNoContent());
        buyer.post(path(order,item),review(buyer,4,4,4,"已删除图片",List.of(url))).andExpect(status().isBadRequest());
        assertThat(ReviewImageStorage.validUrl("/api/review-images/../config/application-local.properties")).isFalse();
    }
    @Test void existingFarmerReplyAppearsOnPublicProductReview() throws Exception {
        Client buyer=register(),farmer=farmer(),otherFarmer=farmer();
        String p=product(farmer.id,8);long order=received(buyer,farmer,p),item=item(order);
        String image=body(upload(buyer,order,item,png()).andExpect(status().isOk())).path("url").asText();
        long id=body(buyer.post(path(order,item),review(buyer,5,4.5,5,"满意",List.of(image))).andExpect(status().isCreated())).path("review").path("id").asLong();
        farmer.get("/farmer/comments").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].image").value("https://example.com/order.jpg"))
                .andExpect(jsonPath("$.items[0].productRating").value(5))
                .andExpect(jsonPath("$.items[0].logisticsRating").value(4.5))
                .andExpect(jsonPath("$.items[0].serviceRating").value(5))
                .andExpect(jsonPath("$.items[0].overallRating").value(4.83))
                .andExpect(jsonPath("$.items[0].images[0]").value(image));
        otherFarmer.get("/farmer/comments").andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        otherFarmer.put("/farmer/comments/"+id+"/reply",Map.of("reply","不能回复他人商品")).andExpect(status().isNotFound());
        buyer.get("/farmer/comments").andExpect(status().isForbidden());
        farmer.put("/farmer/comments/"+id+"/reply",Map.of("reply","感谢支持，期待下次相遇")).andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("感谢支持，期待下次相遇"))
                .andExpect(jsonPath("$.overallRating").value(4.83)).andExpect(jsonPath("$.images[0]").value(image));
        new Client().get("/products/"+p+"/reviews").andExpect(jsonPath("$.items[0].reply").value("感谢支持，期待下次相遇"));
    }
    @Test void adminCommentsIncludeAllStoresAndReplySynchronizesToPublicPage() throws Exception {
        Client buyer = register(), seller = farmer(), admin = administrator();
        String farmerProduct = product(seller.id, 8);
        long order = received(buyer, seller, farmerProduct), line = item(order);
        String photo = body(upload(buyer, order, line, png()).andExpect(status().isOk())).path("url").asText();
        long farmerReview = body(buyer.post(path(order, line), review(buyer, 5, 4.5, 5, "包装用心，商品新鲜", List.of(photo)))
                .andExpect(status().isCreated())).path("review").path("id").asLong();
        String platformProduct = product(null, 0);
        long platformOrder = completedFixture(buyer, platformProduct);
        long platformReview = body(buyer.post(path(platformOrder, item(platformOrder)), review(buyer, 4, 4, 4.5, "平台选品也不错", List.of()))
                .andExpect(status().isCreated())).path("review").path("id").asLong();

        admin.get("/admin/comments?size=1&page=0").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(platformReview))
                .andExpect(jsonPath("$.items[0].overallRating").value(4.17));
        admin.get("/admin/comments?size=1&page=1").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(farmerReview))
                .andExpect(jsonPath("$.items[0].productRating").value(5))
                .andExpect(jsonPath("$.items[0].logisticsRating").value(4.5))
                .andExpect(jsonPath("$.items[0].serviceRating").value(5))
                .andExpect(jsonPath("$.items[0].overallRating").value(4.83))
                .andExpect(jsonPath("$.items[0].images[0]").value(photo));
        seller.get("/admin/comments").andExpect(status().isForbidden());
        seller.put("/admin/comments/" + farmerReview + "/reply", Map.of("reply", "不可借用管理员接口"))
                .andExpect(status().isForbidden());
        admin.put("/admin/comments/" + farmerReview + "/reply", Map.of("reply", "  感谢支持，我们会继续用心做好每份新鲜。  "))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reply").value("感谢支持，我们会继续用心做好每份新鲜。"))
                .andExpect(jsonPath("$.content").value("包装用心，商品新鲜"))
                .andExpect(jsonPath("$.overallRating").value(4.83)).andExpect(jsonPath("$.images[0]").value(photo));
        seller.get("/farmer/comments").andExpect(jsonPath("$.items[0].reply").value("感谢支持，我们会继续用心做好每份新鲜。"));
        new Client().get("/products/" + farmerProduct + "/reviews")
                .andExpect(jsonPath("$.items[0].reply").value("感谢支持，我们会继续用心做好每份新鲜。"));
        admin.put("/admin/comments/" + platformReview + "/reply", Map.of("reply", "感谢您选择平台好物。"))
                .andExpect(status().isOk());
        admin.put("/admin/comments/" + platformReview + "/reply", Map.of("reply", "感谢反馈，欢迎再次光临。"))
                .andExpect(status().isOk());
        new Client().get("/products/" + platformProduct + "/reviews")
                .andExpect(jsonPath("$.items[0].reply").value("感谢反馈，欢迎再次光临。"));
    }

    @Test void adminCommentValidationAndLegacySchemaRemainSupported() throws Exception {
        Client buyer = register(), seller = farmer(), admin = administrator();
        String p = product(seller.id, 1);
        jdbc.update("INSERT INTO product_comments(product_id,farmer_id,buyer_id,product_name,buyer_nickname,content,reply,created_at) VALUES (?,?,?,?,?,?,?,?)",
                p, seller.id, buyer.id, "历史商品", "历史买家", "原有文字评论", "", java.sql.Timestamp.from(Instant.now()));
        long id = jdbc.queryForObject("SELECT id FROM product_comments WHERE product_id=?", Long.class, p);
        admin.get("/admin/comments?page=-1").andExpect(status().isBadRequest());
        admin.get("/admin/comments?size=0").andExpect(status().isBadRequest());
        admin.get("/admin/comments?size=101").andExpect(status().isBadRequest());
        admin.put("/admin/comments/" + id + "/reply", Map.of("reply", "   ")).andExpect(status().isBadRequest());
        admin.put("/admin/comments/" + id + "/reply", Map.of("reply", "字".repeat(501))).andExpect(status().isBadRequest());
        admin.put("/admin/comments/" + Long.MAX_VALUE + "/reply", Map.of("reply", "不存在的评价")).andExpect(status().isNotFound());
        mvc.perform(admin.withCookies(put("/api/admin/comments/" + id + "/reply"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reply\":\"缺少CSRF\"}"))
                .andExpect(status().isForbidden());
        jdbc.execute("ALTER TABLE product_comments RENAME COLUMN images TO review_images_not_ready");
        try {
            admin.get("/admin/comments?size=1").andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].id").value(id)).andExpect(jsonPath("$.items[0].overallRating").doesNotExist())
                    .andExpect(jsonPath("$.items[0].images").isEmpty());
            admin.put("/admin/comments/" + id + "/reply", Map.of("reply", "历史评论仍可回复"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.reply").value("历史评论仍可回复"));
        } finally { jdbc.execute("ALTER TABLE product_comments RENAME COLUMN review_images_not_ready TO images"); }
    }

    @Test void historicalCommentsKeepNoRatingAndWorkWithoutReviewUpgrade() throws Exception {
        Client buyer=register(),farmer=farmer();String p=product(farmer.id,1);
        jdbc.update("INSERT INTO product_comments(product_id,farmer_id,buyer_id,product_name,buyer_nickname,content,reply,created_at) VALUES (?,?,?,?,?,?,?,?)",
                p,farmer.id,buyer.id,"历史商品","历史买家","原有文字评论","",java.sql.Timestamp.from(Instant.now()));
        long id=jdbc.queryForObject("SELECT id FROM product_comments WHERE product_id=?",Long.class,p);
        farmer.get("/farmer/comments").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].overallRating").doesNotExist()).andExpect(jsonPath("$.items[0].images").isEmpty());
        jdbc.execute("ALTER TABLE product_comments RENAME COLUMN images TO review_images_not_ready");
        try {
            farmer.get("/farmer/comments").andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].image").value("https://example.com/order.jpg"))
                    .andExpect(jsonPath("$.items[0].overallRating").doesNotExist()).andExpect(jsonPath("$.items[0].images").isEmpty());
            farmer.put("/farmer/comments/"+id+"/reply",Map.of("reply","历史评论仍然可以回复")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.reply").value("历史评论仍然可以回复"));
        } finally { jdbc.execute("ALTER TABLE product_comments RENAME COLUMN review_images_not_ready TO images"); }
    }
    @Test void publicFiltersAndPaginationOnlyCountVerifiedReviews() throws Exception {
        Client buyer=register();String p=product(null,0);
        for(int index=0;index<2;index++){long order=completedFixture(buyer,p);buyer.post(path(order,item(order)),review(buyer,4+index,4,4,"评价"+index,List.of())).andExpect(status().isCreated());}
        new Client().get("/products/"+p+"/reviews?size=1&page=1").andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.items.length()").value(1));
        new Client().get("/products/"+p+"/reviews?withImages=true").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.summary.count").value(2));
        new Client().get("/products/"+p+"/reviews?size=0").andExpect(status().isBadRequest());
    }
    @Test void missingUpgradePreservesCatalogAndOrdersAndReturnsUnavailable() throws Exception {
        Client buyer=register();String p=product(null,0);long order=completedFixture(buyer,p);
        jdbc.execute("ALTER TABLE product_comments RENAME COLUMN images TO review_images_not_ready");
        try {
            assertThat(reviews.ready()).isFalse();
            new Client().get("/products/"+p+"/reviews").andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false));
            buyer.get("/orders/"+order).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].canReview").value(false));
            buyer.get("/orders?status=UNREVIEWED").andExpect(status().isOk());
            buyer.post(path(order,item(order)),review(buyer,4,4,4,"尚未升级",List.of())).andExpect(status().isServiceUnavailable());
        } finally { jdbc.execute("ALTER TABLE product_comments RENAME COLUMN review_images_not_ready TO images"); }
    }
    @Test void concurrentSubmissionsOnlyCreateOneReview() throws Exception {
        Client buyer=register(); long order=completedFixture(buyer,product(null,0)),item=item(order);
        Client first=new Client(),second=new Client();first.id=buyer.id;second.id=buyer.id;
        first.cookies.putAll(buyer.cookies);second.cookies.putAll(buyer.cookies);
        var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try {
            var one=pool.submit(() -> {gate.await();return first.post(path(order,item),review(first,4.5,4,5,"并发请求一",List.of())).andReturn().getResponse().getStatus();});
            var two=pool.submit(() -> {gate.await();return second.post(path(order,item),review(second,5,4,4,"并发请求二",List.of())).andReturn().getResponse().getStatus();});
            gate.countDown();assertThat(List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_comments WHERE order_item_id=?",Integer.class,item)).isEqualTo(1);
        } finally {pool.shutdownNow();}
    }
    @Test void onlySelectedReceiptItemsBecomeEligibleForReview() throws Exception {
        Client buyer=register();String first=product(null,0),second=product(null,0);
        buyer.put("/shopping/cart",Map.of("expectedUserId",buyer.id,"items",List.of(selection(first,1,true),selection(second,1,true)))).andExpect(status().isOk());
        long order=body(buyer.post("/orders",input(buyer,List.of(Map.of("productId",first,"quantity",1),Map.of("productId",second,"quantity",1)))).andExpect(status().isOk())).path("id").asLong();
        jdbc.update("UPDATE shop_order_items SET item_status='SHIPPED',tracking_number='SF202611071111' WHERE order_id=?",order);
        jdbc.update("UPDATE shop_orders SET status='SHIPPED' WHERE id=?",order);
        var ids=jdbc.queryForList("SELECT id FROM shop_order_items WHERE order_id=? ORDER BY id",Long.class,order);
        buyer.post("/orders/"+order+"/receipt",Map.of("expectedUserId",buyer.id,"itemIds",List.of(ids.get(0)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED")).andExpect(jsonPath("$.items[0].canReview").value(true)).andExpect(jsonPath("$.items[1].canReview").value(false));
        buyer.post(path(order,ids.get(1)),review(buyer,5,5,5,"未收货不能评价",List.of())).andExpect(status().isConflict());
        buyer.post(path(order,ids.get(0)),review(buyer,4.5,4,5,"勾选收货后可以评价",List.of())).andExpect(status().isCreated());
        buyer.get("/orders/counts").andExpect(jsonPath("$.unreviewed").value(0)).andExpect(jsonPath("$.unreceived").value(1));
        buyer.post("/orders/"+order+"/receipt",Map.of("expectedUserId",buyer.id,"itemIds",List.of(ids.get(1)))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }
    /** 测试账号仅存在于 H2，覆盖真实管理员 Cookie 和 CSRF 校验。 */
    Client administrator() throws Exception {
        String username = "reviewadmin" + NEXT.getAndIncrement();
        jdbc.update("INSERT INTO admin_accounts(username,password_hash,display_name,enabled,created_at) VALUES (?,?,?,?,?)",
                username, passwords.encode(PASSWORD), "评价测试管理员", true, java.sql.Timestamp.from(Instant.now()));
        Client admin = new Client();
        admin.post("/admin/login", Map.of("username", username, "password", PASSWORD, "agreed", true))
                .andExpect(status().isOk());
        return admin;
    }
    String path(long order,long item){return "/orders/"+order+"/items/"+item+"/review";}
    Map<String,Object> review(Client buyer,double a,double b,double c,String content,List<String> images){return new LinkedHashMap<>(Map.of("expectedUserId",buyer.id,"productRating",a,"logisticsRating",b,"serviceRating",c,"content",content,"images",images));}
    long received(Client buyer,Client farmer,String p)throws Exception{long id=create(buyer,p,1);buyer.post("/orders/"+id+"/pay",action(buyer)).andExpect(status().isOk());farmer.patch("/farmer/orders/"+item(id)+"/shipment",Map.of("trackingNumber","SF202611070001")).andExpect(status().isOk());buyer.post("/orders/"+id+"/receipt", receipt(buyer,id)).andExpect(status().isOk());return id;}
    long completedFixture(Client buyer,String p)throws Exception{long id=create(buyer,p,1);jdbc.update("UPDATE shop_order_items SET item_status='COMPLETED' WHERE order_id=?",id);jdbc.update("UPDATE shop_orders SET status='COMPLETED' WHERE id=?",id);return id;}
    MockMultipartFile png()throws Exception{var output=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(12,12,BufferedImage.TYPE_INT_RGB),"png",output);return new MockMultipartFile("file","晒单.png","image/png",output.toByteArray());}
    ResultActions upload(Client buyer,long order,long item,MockMultipartFile file)throws Exception{var csrf=buyer.get("/auth/csrf").andReturn();buyer.capture(csrf);return mvc.perform(buyer.withCookies(multipart("/api/orders/"+order+"/items/"+item+"/review-images").file(file).param("expectedUserId",buyer.id.toString()).header("X-XSRF-TOKEN",json.readTree(csrf.getResponse().getContentAsString()).path("token").asText())));}    Client farmer() throws Exception {Client value=register();jdbc.update("UPDATE users SET role='FARMER',farmer_status='APPROVED' WHERE id=?",value.id);return value;}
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
        final Map<String, String> cookies = new LinkedHashMap<>();
        Long id; String phone;
        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) {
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
