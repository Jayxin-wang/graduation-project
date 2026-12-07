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
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import java.net.HttpCookie;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 使用独立 H2 库与真实 Cookie/CSRF，验证身份筛选、撤销、主动放弃和再次申请。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_farmer_identity;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FarmerIdentityIntegrationTest {
    private static final AtomicLong NEXT = new AtomicLong(13710000000L);
    private static final String PASSWORD = "Identity-test-2026";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    Client admin;

    @BeforeEach void administrator() throws Exception {
        String name = "identityadmin" + NEXT.incrementAndGet();
        jdbc.update("INSERT INTO admin_accounts(username,password_hash,display_name,enabled,created_at) VALUES (?,?,?,?,?)",
                name, passwords.encode(PASSWORD), "身份测试管理员", true, java.sql.Timestamp.from(Instant.now()));
        admin = new Client();
        admin.post("/admin/login", Map.of("username", name, "password", PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk());
    }

    @Test void approvedFarmerCanEditStoreProfileWithoutChangingApplicationHistory() throws Exception {
        Client farmer = register();
        long applicationId = certify(farmer);

        farmer.get("/farmer/profile").andExpect(status().isOk())
                .andExpect(jsonPath("$.applicantName").value("测试申请人"))
                .andExpect(jsonPath("$.villageTown").value("禾风镇"))
                .andExpect(jsonPath("$.baseName").value("禾风测试农场"))
                .andExpect(jsonPath("$.baseImages[0]").value("https://example.com/base.jpg"))
                .andExpect(jsonPath("$.identityImages").doesNotExist());

        Map<String, Object> profile = Map.ofEntries(
                Map.entry("applicantName", "张三经营者"), Map.entry("contactPhone", farmer.phone),
                Map.entry("villageTown", "新禾县丰收镇"), Map.entry("baseName", "新禾生态农场"),
                Map.entry("baseAddress", "新禾县丰收镇田园路 8 号"), Map.entry("productTypes", "蔬菜、蜂蜜"),
                Map.entry("baseIntro", "生态种养，按季采收"), Map.entry("applicationNote", "欢迎产地直采合作"),
                Map.entry("baseImages", List.of("https://example.com/new-farm.jpg")));
        farmer.put("/farmer/profile", profile).andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.baseName").value("新禾生态农场"))
                .andExpect(jsonPath("$.profile.productTypes").value("蔬菜、蜂蜜"))
                .andExpect(jsonPath("$.profile.applicationNote").value("欢迎产地直采合作"))
                .andExpect(jsonPath("$.user.farmerName").value("新禾生态农场"));

        farmer.get("/farmer/profile").andExpect(status().isOk())
                .andExpect(jsonPath("$.applicantName").value("张三经营者"))
                .andExpect(jsonPath("$.baseImages[0]").value("https://example.com/new-farm.jpg"));
        farmer.get("/account/farmer-application").andExpect(status().isOk())
                .andExpect(jsonPath("$.application.id").value(applicationId))
                .andExpect(jsonPath("$.application.baseName").value("禾风测试农场"));
    }

    @Test void identityFilterCombinesKeywordAndPaginationAndReportsSafeRoleFields() throws Exception {
        Client regular = register(), pending = register(), farmer = register();
        String prefix = "身份筛选" + NEXT.incrementAndGet();
        for (Client client : List.of(regular, pending, farmer)) {
            jdbc.update("UPDATE users SET nickname=? WHERE id=?", prefix + client.id, client.id);
        }
        apply(pending);
        certify(farmer);
        admin.get("/admin/members?keyword=" + prefix).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3));
        admin.get("/admin/members?keyword=" + prefix + "&type=USER")
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[?(@.role == 'FARMER')]").isEmpty());
        var response = admin.get("/admin/members?keyword=" + prefix + "&type=FARMER&size=1")
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].id").value(farmer.id))
                .andExpect(jsonPath("$.items[0].role").value("FARMER"))
                .andExpect(jsonPath("$.items[0].farmerStatus").value("APPROVED"))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("passwordHash", "password_hash", "tokenHash");
        admin.get("/admin/members?keyword=" + prefix + "&type=FARMER&page=1&size=1")
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items").isEmpty());
        admin.get("/admin/members?type=ADMIN").andExpect(status().isBadRequest());
        regular.get("/admin/members?type=FARMER").andExpect(status().isForbidden());
    }

    @Test void administratorRevocationSavesReasonAndUnpublishesProductsWithoutDeletingOrders() throws Exception {
        Client farmer = register();
        long oldApplication = certify(farmer);
        String product = createPublishedProduct(farmer);
        Client buyer = register();
        buyer.put("/shopping/cart", Map.of("expectedUserId", buyer.id, "items", List.of(Map.of("productId", product, "quantity", 1, "selected", true))))
                .andExpect(status().isOk());
        buyer.post("/orders", Map.of("expectedUserId", buyer.id, "recipient", "测试买家", "phone", buyer.phone, "address", "禾风镇测试地址", "items", List.of(Map.of("productId", product, "quantity", 1))))
                .andExpect(status().isOk());
        Long itemCount = jdbc.queryForObject("SELECT COUNT(*) FROM shop_order_items WHERE farmer_id=?", Long.class, farmer.id);
        String endpoint = "/admin/members/" + farmer.id + "/farmer-status";
        admin.patch(endpoint, Map.of("note", "   ")).andExpect(status().isBadRequest());
        admin.patch(endpoint, Map.of("note", "原".repeat(301))).andExpect(status().isBadRequest());
        farmer.patch(endpoint, Map.of("note", "伪造管理员请求")).andExpect(status().isForbidden());
        farmer.get("/auth/me").andExpect(jsonPath("$.user.role").value("FARMER"));
        admin.patch(endpoint, Map.of("note", "基地经营材料需要补充核验"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.user.farmerStatus").value("REVOKED"))
                .andExpect(jsonPath("$.application.reviewNote").value("基地经营材料需要补充核验"));
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id=?", String.class, farmer.id)).isEqualTo("USER");
        assertThat(jdbc.queryForObject("SELECT status FROM farmer_applications WHERE id=?", String.class, oldApplication)).isEqualTo("REVOKED");
        assertThat(jdbc.queryForObject("SELECT review_note FROM farmer_applications WHERE id=?", String.class, oldApplication)).isEqualTo("基地经营材料需要补充核验");
        assertThat(jdbc.queryForObject("SELECT published FROM shop_products WHERE id=?", Boolean.class, product)).isFalse();
        assertThat(jdbc.queryForObject("SELECT approval_status FROM shop_products WHERE id=?", String.class, product)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_order_items WHERE farmer_id=?", Long.class, farmer.id)).isEqualTo(itemCount);
        farmer.get("/account/farmer-application").andExpect(status().isOk())
                .andExpect(jsonPath("$.application.status").value("REVOKED"));
        farmer.get("/farmer/statistics").andExpect(status().isForbidden());
        farmer.get("/shopping/cart").andExpect(status().isOk());
        admin.patch(endpoint, Map.of("note", "重复点击")).andExpect(status().isConflict());
        admin.patch("/admin/products/" + product + "/approval", Map.of("published", true)).andExpect(status().isConflict());
        admin.patch("/admin/products/" + product + "/publication", Map.of("published", true)).andExpect(status().isForbidden());
        // 旧申请不能再次审批来绕过撤销；重新提交的新申请才可获得身份。
        admin.patch("/admin/farmer-applications/" + oldApplication, Map.of("approved", true, "note", "重复审核"))
                .andExpect(status().isConflict());
        long newApplication = apply(farmer);
        assertThat(newApplication).isNotEqualTo(oldApplication);
        admin.patch("/admin/farmer-applications/" + newApplication, Map.of("approved", true, "note", "补充材料完整"))
                .andExpect(status().isOk());
        farmer.get("/auth/me").andExpect(jsonPath("$.user.role").value("FARMER"));
        // 恢复身份不会偷偷恢复旧商品销售，商品仍需管理员复审。
        farmer.patch("/farmer/products/" + product + "/publication", Map.of("published", true)).andExpect(status().isConflict());
        admin.patch("/admin/products/" + product + "/approval", Map.of("published", true)).andExpect(status().isOk());
        farmer.patch("/farmer/products/" + product + "/publication", Map.of("published", true)).andExpect(status().isOk());
    }

    @Test void voluntaryWithdrawalChecksCurrentAccountAndPreservesShoppingData() throws Exception {
        Client farmer = register(), ordinary = register();
        long application = certify(farmer);
        String product = createPublishedProduct(farmer);
        String shopProduct = jdbc.queryForObject("SELECT id FROM shop_products WHERE owner_id IS NULL LIMIT 1", String.class);
        Map<String, Object> shopping = Map.of("expectedUserId", farmer.id, "items", List.of(Map.of("productId", shopProduct, "quantity", 2, "selected", false)));
        farmer.put("/shopping/cart", shopping).andExpect(status().isOk());
        farmer.put("/shopping/favorites", shopping).andExpect(status().isOk());
        String endpoint = "/account/farmer-application/withdraw";
        mvc.perform(farmer.withCookies(post("/api" + endpoint)).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("expectedUserId", farmer.id))))
                .andExpect(status().isForbidden());
        farmer.post(endpoint, Map.of("expectedUserId", farmer.id)).andExpect(status().isBadRequest());
        farmer.post(endpoint, Map.of("expectedUserId", ordinary.id, "currentPassword", PASSWORD, "code", "123456"))
                .andExpect(status().isConflict());
        ordinary.post(endpoint, withdrawal(ordinary, "123456")).andExpect(status().isConflict());
        String code = withdrawalCode(farmer);
        farmer.get("/auth/me").andExpect(jsonPath("$.user.role").value("FARMER"));
        farmer.post(endpoint, withdrawal(farmer, code))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.application.status").value("WITHDRAWN"));
        assertThat(jdbc.queryForObject("SELECT farmer_status FROM users WHERE id=?", String.class, farmer.id)).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("SELECT reviewed_by FROM farmer_applications WHERE id=?", Long.class, application)).isNull();
        assertThat(jdbc.queryForObject("SELECT published FROM shop_products WHERE id=?", Boolean.class, product)).isFalse();
        farmer.get("/shopping/cart").andExpect(status().isOk()).andExpect(jsonPath("$.items['" + shopProduct + "'].quantity").value(2))
                .andExpect(jsonPath("$.items['" + shopProduct + "'].selected").value(false));
        farmer.get("/shopping/favorites").andExpect(status().isOk()).andExpect(jsonPath("$.favoriteIds[0]").value(shopProduct));
        farmer.get("/farmer/products").andExpect(status().isForbidden());
        farmer.post(endpoint, withdrawal(farmer, code)).andExpect(status().isConflict());
        // 重新入驻后旧验证码仍不能重用，验证码已使用也不能绕过 60 秒发送冷却。
        assertThat(certify(farmer)).isNotEqualTo(application);
        farmer.post(endpoint, withdrawal(farmer, code)).andExpect(status().isBadRequest());
        farmer.post("/account/security/codes", codeRequest(farmer, "WITHDRAW_FARMER"))
                .andExpect(status().isTooManyRequests());
    }

    /** 获取和提交都必须验证密码；旧接口只传用户编号不能跳过验证。 */
    @Test void withdrawalRequiresPasswordAndCodeOnTheServer() throws Exception {
        Client farmer = register(); certify(farmer);
        String product = createPublishedProduct(farmer);
        String send = "/account/security/codes", endpoint = "/account/farmer-application/withdraw";
        new Client().post(send, codeRequest(farmer, "WITHDRAW_FARMER")).andExpect(status().isUnauthorized());
        new Client().post(endpoint, withdrawal(farmer, "123456")).andExpect(status().isUnauthorized());
        mvc.perform(farmer.withCookies(post("/api" + send)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(codeRequest(farmer, "WITHDRAW_FARMER")))).andExpect(status().isForbidden());
        var wrong = codeRequest(farmer, "WITHDRAW_FARMER"); wrong.put("currentPassword", "wrong-password");
        farmer.post(send, wrong).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("当前密码不正确"));
        String code = withdrawalCode(farmer);
        var input = withdrawal(farmer, code); input.put("currentPassword", "wrong-password");
        farmer.post(endpoint, input).andExpect(status().isBadRequest());
        input.put("currentPassword", PASSWORD); input.put("code", "abc");
        farmer.post(endpoint, input).andExpect(status().isBadRequest());
        assertActive(farmer, product);
        farmer.post(endpoint, withdrawal(farmer, code)).andExpect(status().isOk());
    }

    /** 登录、注销及另一账号的验证码都不能用来放弃当前账号的农户身份。 */
    @Test void withdrawalCodesAreIsolatedByPurposeAndAccount() throws Exception {
        Client first = register(), second = register(); certify(first); certify(second);
        String product = createPublishedProduct(first);
        String endpoint = "/account/farmer-application/withdraw";
        String login = body(first.post("/auth/codes", Map.of("phone", first.phone, "purpose", "LOGIN"))
                .andExpect(status().isOk())).path("developmentCode").asText();
        first.post(endpoint, withdrawal(first, login)).andExpect(status().isBadRequest());
        String deleteCode = body(first.post("/account/security/codes", codeRequest(first, "DELETE_ACCOUNT"))
                .andExpect(status().isOk())).path("developmentCode").asText();
        first.post(endpoint, withdrawal(first, deleteCode)).andExpect(status().isBadRequest());
        String otherCode = withdrawalCode(second);
        first.post(endpoint, withdrawal(first, otherCode)).andExpect(status().isBadRequest());
        first.post("/auth/codes", Map.of("phone", first.phone, "purpose", "WITHDRAW_FARMER"))
                .andExpect(status().isBadRequest());
        assertActive(first, product);
        // 客户端 target 即使填写他人的手机号，后端仍绑定本人的当前登录手机号。
        var request = codeRequest(first, "WITHDRAW_FARMER"); request.put("target", second.phone);
        String ownCode = body(first.post("/account/security/codes", request).andExpect(status().isOk()))
                .path("developmentCode").asText();
        first.post(endpoint, withdrawal(first, ownCode)).andExpect(status().isOk());
        second.get("/auth/me").andExpect(jsonPath("$.user.role").value("FARMER"));
    }

    @Test void fiveWrongCodesInvalidateWithdrawalCodeWithoutChangingIdentity() throws Exception {
        Client farmer = register(); certify(farmer);
        String product = createPublishedProduct(farmer);
        String code = withdrawalCode(farmer), wrong = "000000".equals(code) ? "000001" : "000000";
        for (int attempt = 0; attempt < 5; attempt++) {
            farmer.post("/account/farmer-application/withdraw", withdrawal(farmer, wrong))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("验证码不正确"));
        }
        farmer.post("/account/farmer-application/withdraw", withdrawal(farmer, code))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("验证码不存在或已过期，请重新获取"));
        assertActive(farmer, product);
    }

    /** 打开验证窗口后身份被管理员撤销，已获取的验证码也不能恢复/再次操作身份。 */
    @Test void revokedAndOrdinaryUsersCannotSendOrUseWithdrawalCodes() throws Exception {
        Client ordinary = register(), farmer = register(); certify(farmer);
        ordinary.post("/account/security/codes", codeRequest(ordinary, "WITHDRAW_FARMER")).andExpect(status().isConflict());
        String code = withdrawalCode(farmer);
        admin.patch("/admin/members/" + farmer.id + "/farmer-status", Map.of("note", "身份材料需重新核验"))
                .andExpect(status().isOk());
        farmer.post("/account/farmer-application/withdraw", withdrawal(farmer, code)).andExpect(status().isConflict());
        farmer.post("/account/security/codes", codeRequest(farmer, "WITHDRAW_FARMER")).andExpect(status().isConflict());
        farmer.get("/auth/me").andExpect(jsonPath("$.user.farmerStatus").value("REVOKED"));
        admin.post("/account/security/codes", codeRequest(farmer, "WITHDRAW_FARMER")).andExpect(status().isUnauthorized());
    }

    /** 手机号或密码发生变化后，必须按数据库里的最新信息重新验证。 */
    @Test void withdrawalUsesLatestPhoneAndPassword() throws Exception {
        Client farmer = register(); certify(farmer);
        String product = createPublishedProduct(farmer), code = withdrawalCode(farmer);
        String nextPhone = Long.toString(NEXT.incrementAndGet());
        jdbc.update("UPDATE users SET phone=? WHERE id=?", nextPhone, farmer.id);
        farmer.post("/account/farmer-application/withdraw", withdrawal(farmer, code)).andExpect(status().isBadRequest());
        farmer.phone = nextPhone;
        String freshCode = withdrawalCode(farmer);
        String nextPassword = "Changed-password-2026";
        jdbc.update("UPDATE users SET password_hash=? WHERE id=?", passwords.encode(nextPassword), farmer.id);
        farmer.post("/account/farmer-application/withdraw", withdrawal(farmer, freshCode)).andExpect(status().isBadRequest());
        assertActive(farmer, product);
        var input = withdrawal(farmer, freshCode); input.put("currentPassword", nextPassword);
        farmer.post("/account/farmer-application/withdraw", input).andExpect(status().isOk());
    }

    private Map<String, Object> withdrawal(Client client, String code) {
        return new LinkedHashMap<>(Map.of("expectedUserId", client.id, "currentPassword", PASSWORD, "code", code));
    }
    private Map<String, Object> codeRequest(Client client, String action) {
        return new LinkedHashMap<>(Map.of("expectedUserId", client.id, "currentPassword", PASSWORD, "action", action));
    }
    private String withdrawalCode(Client client) throws Exception {
        return body(client.post("/account/security/codes", codeRequest(client, "WITHDRAW_FARMER"))
                .andExpect(status().isOk())).path("developmentCode").asText();
    }
    private void assertActive(Client client, String product) throws Exception {
        client.get("/auth/me").andExpect(jsonPath("$.user.role").value("FARMER"))
                .andExpect(jsonPath("$.user.farmerStatus").value("APPROVED"));
        assertThat(jdbc.queryForObject("SELECT published FROM shop_products WHERE id=?", Boolean.class, product)).isTrue();
        client.get("/account/farmer-application").andExpect(jsonPath("$.application.status").value("APPROVED"));
    }

    private long certify(Client client) throws Exception {
        long application = apply(client);
        admin.patch("/admin/farmer-applications/" + application, Map.of("approved", true, "note", "资料完整"))
                .andExpect(status().isOk());
        return application;
    }
    private long apply(Client client) throws Exception {
        return body(client.post("/account/farmer-application", applicationRequest(client)).andExpect(status().isOk()))
                .path("application").path("id").asLong();
    }
    private Map<String, Object> applicationRequest(Client client) {
        return new LinkedHashMap<>(Map.ofEntries(Map.entry("applicantName", "测试申请人"), Map.entry("contactPhone", client.phone),
                Map.entry("villageTown", "禾风镇"), Map.entry("baseName", "禾风测试农场"), Map.entry("baseAddress", "禾风镇 1 号"),
                Map.entry("productTypes", "蔬菜"), Map.entry("baseIntro", "顺时种植"), Map.entry("applicationNote", "申请入驻"),
                Map.entry("identityImages", List.of()), Map.entry("baseImages", List.of("https://example.com/base.jpg")),
                Map.entry("agreed", true)));
    }
    private String createPublishedProduct(Client client) throws Exception {
        String product = body(client.post("/farmer/products", Map.of("name", "测试番茄", "category", "蔬菜", "origin", "禾风镇", "description", "测试商品", "price", 12.5,
                "unit", "500g", "image", "https://example.com/tomato.jpg", "stock", 10)).andExpect(status().isOk())).path("id").asText();
        admin.patch("/admin/products/" + product + "/approval", Map.of("published", true)).andExpect(status().isOk());
        client.patch("/farmer/products/" + product + "/publication", Map.of("published", true)).andExpect(status().isOk());
        return product;
    }
    private Client register() throws Exception {
        Client client = new Client(); client.phone = Long.toString(NEXT.incrementAndGet());
        String code = body(client.post("/auth/codes", Map.of("phone", client.phone, "purpose", "REGISTER")).andExpect(status().isOk())).path("developmentCode").asText();
        client.id = body(client.post("/auth/register", Map.of("phone", client.phone, "password", PASSWORD, "code", code, "agreed", true))
                .andExpect(status().isOk())).path("user").path("id").asLong();
        return client;
    }
    private JsonNode body(ResultActions result) throws Exception { return json.readTree(result.andReturn().getResponse().getContentAsString()); }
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
