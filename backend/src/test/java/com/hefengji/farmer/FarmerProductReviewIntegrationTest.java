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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import java.net.HttpCookie;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 独立 H2 测试库验证商品所有权、审核与原因保存，不改动真实 MySQL 商品。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_product_review;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FarmerProductReviewIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13680000000L);
    static final String PASSWORD = "Product-review-2026";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    Client admin, farmer;

    @BeforeEach void prepare() throws Exception {
        String name = "reviewadmin" + NEXT.incrementAndGet();
        jdbc.update("INSERT INTO admin_accounts(username,password_hash,display_name,enabled,created_at) VALUES (?,?,?,?,?)",
                name, passwords.encode(PASSWORD), "商品审核测试管理员", true, java.sql.Timestamp.from(Instant.now()));
        admin = new Client();
        admin.post("/admin/login", Map.of("username", name, "password", PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk());
        farmer = register();
        var application = Map.ofEntries(Map.entry("applicantName", "测试农户"), Map.entry("contactPhone", farmer.phone),
                Map.entry("villageTown", "禾风镇"), Map.entry("baseName", "测试基地"), Map.entry("baseAddress", "禾风镇 1 号"),
                Map.entry("productTypes", "蔬菜"), Map.entry("baseIntro", "农户基地介绍"), Map.entry("applicationNote", "申请入驻"),
                Map.entry("baseImages", List.of("https://example.com/base.jpg")),
                Map.entry("agreed", true));
        long id = body(farmer.post("/account/farmer-application", application).andExpect(status().isOk())).path("application").path("id").asLong();
        admin.patch("/admin/farmer-applications/" + id, Map.of("approved", true, "note", "资料完整")).andExpect(status().isOk());
    }

    /** 三种审核状态下均不能利用旧后台接口越权改资料、上架、下架或删除农户商品。 */
    @Test void farmerOwnershipIsEnforcedForEveryAdminMutation() throws Exception {
        String id = createProduct();
        for (String phase : List.of("PENDING", "APPROVED", "REJECTED")) {
            if (phase.equals("APPROVED")) {
                review(id, true, "").andExpect(status().isOk());
                farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
            }
            if (phase.equals("REJECTED")) review(id, false, "图片需要补充").andExpect(status().isOk());
            Map<String, Object> before = jdbc.queryForMap("SELECT * FROM shop_products WHERE id=?", id);
            var input = productInput(); input.put("name", "管理员试图修改"); input.put("published", false);
            admin.put("/admin/products/" + id, input).andExpect(status().isForbidden());
            admin.patch("/admin/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isForbidden());
            admin.patch("/admin/products/" + id + "/publication", Map.of("published", false)).andExpect(status().isForbidden());
            admin.delete("/admin/products/" + id).andExpect(status().isForbidden());
            assertThat(jdbc.queryForMap("SELECT * FROM shop_products WHERE id=?", id)).isEqualTo(before);
            assertProductField(admin.get("/admin/products?keyword=测试农产品").andExpect(status().isOk()),
                    id, "description", "农户填写的商品介绍");
        }
    }

    @Test void rejectionRequiresNonblankReasonAndPersistsForBothSides() throws Exception {
        String id = createProduct();
        for (String note : List.of("", "   ", "\n\t", "原".repeat(301))) review(id, false, note).andExpect(status().isBadRequest());
        admin.patch("/admin/products/" + id + "/approval", Map.of("published", false)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT approval_status FROM shop_products WHERE id=?", String.class, id)).isEqualTo("PENDING");
        review(id, false, "  请补充产地和清晰实拍图  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewNote").value("请补充产地和清晰实拍图"))
                .andExpect(jsonPath("$.approvalStatus").value("REJECTED")).andExpect(jsonPath("$.published").value(false));
        assertThat(jdbc.queryForObject("SELECT review_note FROM shop_products WHERE id=?", String.class, id)).isEqualTo("请补充产地和清晰实拍图");
        assertProductField(farmer.get("/farmer/products").andExpect(status().isOk()), id, "reviewNote", "请补充产地和清晰实拍图");
        assertProductField(admin.get("/admin/products?keyword=测试农产品").andExpect(status().isOk()), id, "reviewNote", "请补充产地和清晰实拍图");
        assertThat(jdbc.queryForObject("SELECT name FROM shop_products WHERE id=?", String.class, id)).isEqualTo("测试农产品");
    }

    /** 审核通过后只有农户可以上架；销售中也能带原因驳回，之后必须由农户修改重提。 */
    @Test void approvalRejectionAndResubmissionKeepPublicationUnderFarmerControl() throws Exception {
        String id = createProduct();
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isConflict());
        review(id, true, "").andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));
        assertNotPublic(id);
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
        new Client().get("/catalog").andExpect(jsonPath("$.products[?(@.id == '" + id + "')]").isNotEmpty());
        review(id, false, "商品图片与描述不符").andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));
        assertNotPublic(id);
        review(id, true, "").andExpect(status().isConflict());
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isConflict());
        var input = productInput(); input.put("description", "农户补充后的介绍");
        farmer.put("/farmer/products/" + id, input).andExpect(status().isOk())
                .andExpect(jsonPath("$.approvalStatus").value("PENDING")).andExpect(jsonPath("$.reviewNote").value(""));
        review(id, true, "").andExpect(status().isOk()).andExpect(jsonPath("$.published").value(false));
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
    }

    @Test void reviewRequiresAdminAndCsrfAndDoesNotApplyToPlatformProducts() throws Exception {
        String id = createProduct(), endpoint = "/admin/products/" + id + "/approval";
        var input = Map.of("published", false, "note", "测试驳回");
        new Client().patch(endpoint, input).andExpect(status().isUnauthorized());
        farmer.patch(endpoint, input).andExpect(status().isForbidden());
        mvc.perform(admin.withCookies(patch("/api" + endpoint)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(input))).andExpect(status().isForbidden());
        var platform = productInput(); platform.put("published", false);
        String platformId = body(admin.post("/admin/products", platform).andExpect(status().isOk())).path("id").asText();
        review(platformId, false, "不应改变自营商品审核").andExpect(status().isConflict());
        admin.put("/admin/products/" + platformId, platform).andExpect(status().isOk());
        admin.patch("/admin/products/" + platformId + "/publication", Map.of("published", true)).andExpect(status().isOk());
        admin.delete("/admin/products/" + platformId).andExpect(status().isOk());
    }

    @Test void identityLossBlocksApprovalButStillAllowsReasonedRejection() throws Exception {
        String id = createProduct();
        review(id, false, "上一轮商品意见").andExpect(status().isOk());
        admin.patch("/admin/members/" + farmer.id + "/farmer-status", Map.of("note", "基地材料重新核验")).andExpect(status().isOk());
        // 身份变更使商品重新待审，上一轮商品原因应清空；身份原因保留在申请表中。
        assertThat(jdbc.queryForObject("SELECT review_note FROM shop_products WHERE id=?", String.class, id)).isEmpty();
        review(id, true, "").andExpect(status().isConflict());
        review(id, false, "请恢复农户身份后重新提交商品").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT review_note FROM shop_products WHERE id=?", String.class, id)).isEqualTo("请恢复农户身份后重新提交商品");
    }

    void assertProductField(ResultActions response, String id, String field, String expected) throws Exception {
        for (JsonNode item : body(response).path("items")) {
            if (id.equals(item.path("id").asText())) { assertThat(item.path(field).asText()).isEqualTo(expected); return; }
        }
        throw new AssertionError("响应中缺少商品：" + id);
    }
    ResultActions review(String id, boolean approved, String note) throws Exception {
        return admin.patch("/admin/products/" + id + "/approval", Map.of("published", approved, "note", note));
    }
    void assertNotPublic(String id) throws Exception {
        new Client().get("/catalog").andExpect(jsonPath("$.products[?(@.id == '" + id + "')]").isEmpty());
    }
    String createProduct() throws Exception {
        return body(farmer.post("/farmer/products", productInput()).andExpect(status().isOk())).path("id").asText();
    }
    Map<String, Object> productInput() {
        return new LinkedHashMap<>(Map.ofEntries(Map.entry("name", "测试农产品"), Map.entry("category", "蔬菜"),
                Map.entry("origin", "禾风镇"), Map.entry("description", "农户填写的商品介绍"), Map.entry("price", 12.5),
                Map.entry("unit", "/ 500g"), Map.entry("badge", "现采"), Map.entry("image", "https://example.com/product.jpg"),
                Map.entry("stock", 20), Map.entry("featured", 100)));
    }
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
