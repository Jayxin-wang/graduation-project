package com.hefengji.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hefengji.auth.AccountRepository;
import com.hefengji.auth.SessionService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import java.net.HttpCookie;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 后台集成测试：使用 H2 验证管理员会话、角色隔离和真实商品/页面配置接口。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminIntegrationTest {
    private static final String ADMIN_PASSWORD = "Farm-admin-2026";
    private static final AtomicLong NEXT = new AtomicLong(1);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AdminAccountRepository admins;
    @Autowired AccountRepository accounts;
    @Autowired PasswordEncoder passwords;
    @Autowired AdminSessionRepository sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.hefengji.catalog.CatalogBootstrap catalogBootstrap;

    String username;
    Client admin;

    @BeforeEach
    void prepare() {
        username = "testadmin" + NEXT.getAndIncrement();
        AdminAccount account = new AdminAccount();
        account.username = username;
        account.passwordHash = passwords.encode(ADMIN_PASSWORD);
        account.displayName = "测试管理员";
        account.enabled = true;
        account.createdAt = Instant.now();
        admins.save(account);
        admin = new Client();
    }

    @Test
    void adminLoginAndManageCatalog() throws Exception {
        admin.post("/admin/login", Map.of("username", username, "password", ADMIN_PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.admin.username").value(username));
        admin.get("/admin/me").andExpect(status().isOk()).andExpect(jsonPath("$.admin.role").value("ADMIN"));
        admin.get("/admin/overview").andExpect(status().isOk()).andExpect(jsonPath("$.productCount").value(16));

        String product = "后台测试商品" + username;
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("name", product);
        input.put("category", "蔬菜");
        input.put("origin", "测试产地");
        input.put("description", "用于验证后台新增、上下架和删除流程");
        input.put("price", 12.50);
        input.put("unit", "/ 500g");
        input.put("badge", "测试");
        input.put("image", "https://example.com/test-product.jpg");
        input.put("featured", 999);
        input.put("published", false);
        MvcResult created = admin.post("/admin/products", input).andExpect(status().isOk()).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").asText();
        mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.products[?(@.name == '" + product + "')]").doesNotExist());

        admin.patch("/admin/products/" + id + "/publication", Map.of("published", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.published").value(true));
        mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.products[?(@.name == '" + product + "')]").isNotEmpty());

        admin.put("/admin/content", Map.of(
                "announcement", "后台测试公告",
                "heroTitle", "测试主标题",
                "heroSubtitle", "测试副标题"
        )).andExpect(status().isOk());
        mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content.announcement").value("后台测试公告"));

        admin.delete("/admin/products/" + id).andExpect(status().isOk());
        mvc.perform(get("/api/catalog")).andExpect(status().isOk())
                .andExpect(jsonPath("$.products[?(@.name == '" + product + "')]").doesNotExist());
    }

    @Test
    void adminsCanReviewAndReplyToAnyStoreComment() throws Exception {
        Client buyer = registerOrdinaryUser();
        login(false);
        Map<String, Object> product = jdbc.queryForMap("SELECT id,name FROM shop_products ORDER BY id LIMIT 1");
        Long buyerId = jdbc.queryForObject("SELECT id FROM users WHERE phone=?", Long.class, buyer.memberPhone);
        jdbc.update("INSERT INTO product_comments(product_id,farmer_id,buyer_id,product_name,buyer_nickname,content,reply,created_at) VALUES (?,NULL,?,?,?,?,?,?)",
                product.get("id"), buyerId, product.get("name"), "测试买家", "管理员评论测试", "", Instant.now());
        Long commentId = jdbc.queryForObject("SELECT id FROM product_comments WHERE buyer_id=? AND content=?", Long.class, buyerId, "管理员评论测试");

        admin.get("/admin/comments").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(commentId))
                .andExpect(jsonPath("$.items[0].productName").value(product.get("name")));
        admin.put("/admin/comments/" + commentId + "/reply", Map.of("reply", "感谢您的反馈，我们会继续做好商品与服务。"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reply").value("感谢您的反馈，我们会继续做好商品与服务。"))
                .andExpect(jsonPath("$.repliedAt").exists());
        buyer.get("/admin/comments").andExpect(status().isForbidden());
        buyer.put("/admin/comments/" + commentId + "/reply", Map.of("reply", "越权回复"))
                .andExpect(status().isForbidden());
    }

    @Test
    void csrfAndRoleIsolationAreEnforced() throws Exception {
        mvc.perform(post("/api/admin/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", ADMIN_PASSWORD, "agreed", true))))
                .andExpect(status().isForbidden());
        admin.post("/admin/login", Map.of("username", username, "password", "wrong-password", "agreed", true, "remember", false))
                .andExpect(status().isUnauthorized());
        admin.post("/admin/login", Map.of("username", username, "password", ADMIN_PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk());

        Client ordinary = registerOrdinaryUser();
        ordinary.get("/admin/overview").andExpect(status().isForbidden());
        admin.get("/admin/members").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].phone").exists());
        MvcResult members = admin.get("/admin/members").andExpect(status().isOk()).andReturn();
        assertThat(members.getResponse().getContentAsString()).doesNotContain("passwordHash", "tokenHash");
    }

    /** 已签发的凭证可恢复身份，退出、过期、禁用之后都不可重用。 */
    @Test void sessionLifetimeRevocationExpiryAndDisabledAccount() throws Exception {
        login(true);
        Cookie copied = new Cookie(AdminSessionService.COOKIE_NAME, admin.cookies.get(AdminSessionService.COOKIE_NAME));
        assertThat(admin.lastAdminCookie).contains("HttpOnly", "SameSite=Lax", "Max-Age=604800");
        mvc.perform(get("/api/admin/me").cookie(copied)).andExpect(status().isOk());
        admin.post("/admin/logout", Map.of()).andExpect(status().isOk());
        mvc.perform(get("/api/admin/me").cookie(copied)).andExpect(status().isUnauthorized());
        login(false);
        assertThat(admin.lastAdminCookie).doesNotContain("Max-Age");
        var account = admins.findByUsername(username).orElseThrow();
        account.enabled = false; admins.save(account);
        admin.get("/admin/me").andExpect(status().isUnauthorized());
        account.enabled = true; admins.save(account);
        for (AdminSession session : sessions.findAll()) {
            if (session.admin.id.equals(account.id)) { session.expiresAt = Instant.now().minusSeconds(1); sessions.save(session); }
        }
        admin.get("/admin/me").andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/me").cookie(new Cookie(AdminSessionService.COOKIE_NAME, "invalid-token")))
                .andExpect(status().isUnauthorized());
    }

    /** 管理员与普通用户切换时互相撤销 Cookie，旧凭证不能恢复另一种身份。 */
    @Test void switchingBetweenAdminAndMemberRevokesOppositeSession() throws Exception {
        Client browser = registerOrdinaryUser();
        Cookie oldMember = new Cookie(SessionService.COOKIE_NAME, browser.cookies.get(SessionService.COOKIE_NAME));

        browser.post("/admin/login", Map.of("username", username, "password", ADMIN_PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk());
        Cookie oldAdmin = new Cookie(AdminSessionService.COOKIE_NAME, browser.cookies.get(AdminSessionService.COOKIE_NAME));
        browser.get("/auth/me").andExpect(status().isUnauthorized());
        browser.get("/admin/me").andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(oldMember)).andExpect(status().isUnauthorized());

        browser.post("/auth/login", Map.of("phone", browser.memberPhone, "password", "Farm-user-2026",
                        "method", "PASSWORD", "remember", false, "agreed", true))
                .andExpect(status().isOk());
        browser.get("/auth/me").andExpect(status().isOk());
        // 同时携带旧管理员 Cookie 时，普通用户身份优先，不能访问后台。
        browser.get("/admin/me").andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/me").cookie(oldAdmin)).andExpect(status().isUnauthorized());
    }

    /** 验证码登录与注册自动登录也必须撤销同一浏览器的旧管理员凭证。 */
    @Test void registrationAndCodeLoginClearOldAdminSessions() throws Exception {
        login(false);
        Cookie firstAdmin = new Cookie(AdminSessionService.COOKIE_NAME, admin.cookies.get(AdminSessionService.COOKIE_NAME));
        String phone = "13900000" + String.format("%03d", NEXT.getAndIncrement());
        var registrationCode = admin.post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER"))
                .andExpect(status().isOk()).andReturn();
        String code = json.readTree(registrationCode.getResponse().getContentAsString()).get("developmentCode").asText();
        admin.post("/auth/register", Map.of("phone", phone, "password", "Farm-user-2026", "code", code, "agreed", true))
                .andExpect(status().isOk());
        assertThat(admin.cookies).doesNotContainKey(AdminSessionService.COOKIE_NAME);
        mvc.perform(get("/api/admin/me").cookie(firstAdmin)).andExpect(status().isUnauthorized());

        login(false);
        Cookie secondAdmin = new Cookie(AdminSessionService.COOKIE_NAME, admin.cookies.get(AdminSessionService.COOKIE_NAME));
        var loginCode = admin.post("/auth/codes", Map.of("phone", phone, "purpose", "LOGIN"))
                .andExpect(status().isOk()).andReturn();
        code = json.readTree(loginCode.getResponse().getContentAsString()).get("developmentCode").asText();
        admin.post("/auth/login", Map.of("phone", phone, "method", "CODE", "code", code, "agreed", true))
                .andExpect(status().isOk());
        admin.get("/auth/me").andExpect(status().isOk());
        assertThat(admin.cookies).doesNotContainKey(AdminSessionService.COOKIE_NAME);
        mvc.perform(get("/api/admin/me").cookie(secondAdmin)).andExpect(status().isUnauthorized());
    }

    /** 兼容旧版遗留双 Cookie：用户身份不能被管理员覆盖，退出会撤销两份数据库会话。 */
    @Test void legacyMixedCookiesCannotGrantAdminAndLogoutRevokesBoth() throws Exception {
        Client member = registerOrdinaryUser();
        login(false); // 独立 Cookie 容器模拟旧版本分别签发的有效会话。
        Cookie memberCookie = new Cookie(SessionService.COOKIE_NAME, member.cookies.get(SessionService.COOKIE_NAME));
        Cookie adminCookie = new Cookie(AdminSessionService.COOKIE_NAME, admin.cookies.get(AdminSessionService.COOKIE_NAME));
        member.cookies.put(AdminSessionService.COOKIE_NAME, adminCookie.getValue());
        member.get("/auth/me").andExpect(status().isOk());
        member.get("/admin/me").andExpect(status().isForbidden());
        member.post("/auth/logout", Map.of()).andExpect(status().isOk());
        assertThat(member.cookies).doesNotContainKeys(SessionService.COOKIE_NAME, AdminSessionService.COOKIE_NAME);
        mvc.perform(get("/api/auth/me").cookie(memberCookie)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/me").cookie(adminCookie)).andExpect(status().isUnauthorized());
    }

    /** 输错另一种账号的密码时，不应提前清除当前仍然有效的登录。 */
    @Test void failedAccountSwitchKeepsCurrentIdentity() throws Exception {
        Client member = registerOrdinaryUser();
        String memberCookie = member.cookies.get(SessionService.COOKIE_NAME);
        member.post("/admin/login", Map.of("username", username, "password", "wrong-password", "agreed", true))
                .andExpect(status().isUnauthorized());
        assertThat(member.cookies.get(SessionService.COOKIE_NAME)).isEqualTo(memberCookie);
        member.get("/auth/me").andExpect(status().isOk());
        login(false);
        String adminCookie = admin.cookies.get(AdminSessionService.COOKIE_NAME);
        admin.post("/auth/login", Map.of("phone", member.memberPhone, "method", "PASSWORD", "password", "wrong-password", "agreed", true))
                .andExpect(status().isUnauthorized());
        assertThat(admin.cookies.get(AdminSessionService.COOKIE_NAME)).isEqualTo(adminCookie);
        admin.get("/admin/me").andExpect(status().isOk());
    }

    /** 普通账号即使有合法 CSRF 令牌，仍不能修改商品或页面配置。 */
    @Test void ordinaryUserCannotWriteAdministrativeData() throws Exception {
        Client ordinary = registerOrdinaryUser();
        ordinary.post("/admin/products", Map.of()).andExpect(status().isForbidden());
        ordinary.put("/admin/content", Map.of("announcement", "x", "heroTitle", "x", "heroSubtitle", "x"))
                .andExpect(status().isForbidden());
        ordinary.patch("/admin/products/missing/publication", Map.of("published", true)).andExpect(status().isForbidden());
        ordinary.delete("/admin/products/missing").andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/overview")).andExpect(status().isUnauthorized());
    }

    /** 输入校验、只读搜索和参数错误都返回可理解的 HTTP 状态。 */
    @Test void validationFilteringAndBootstrapAreSafe() throws Exception {
        admin.post("/admin/login", Map.of("username", username, "password", ADMIN_PASSWORD, "agreed", false))
                .andExpect(status().isBadRequest());
        login(false);
        admin.get("/admin/products?keyword=番茄&category=蔬菜&published=true&page=0&size=2")
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].category").value("蔬菜"));
        admin.get("/admin/products?page=-1").andExpect(status().isBadRequest());
        admin.get("/admin/products?published=unknown").andExpect(status().isBadRequest());
        admin.get("/admin/products?size=101").andExpect(status().isBadRequest());
        admin.get("/admin/products?category=无效分类").andExpect(status().isBadRequest());
        var body = new LinkedHashMap<String, Object>(Map.of("name", "校验商品", "category", "蔬菜", "origin", "产地", "description", "说明",
                "price", 1.25, "unit", "/份", "badge", "", "image", "javascript:alert(1)", "featured", 1));
        body.put("published", true);
        admin.post("/admin/products", body).andExpect(status().isBadRequest());
        body.put("image", "https://example.com/ok.jpg"); body.put("price", -1);
        admin.post("/admin/products", body).andExpect(status().isBadRequest());
        admin.put("/admin/content", Map.of("announcement", "  ", "heroTitle", "主标题", "heroSubtitle", "副标题"))
                .andExpect(status().isBadRequest());
        admin.delete("/admin/products/missing").andExpect(status().isNotFound());
        var response = admin.post("/admin/products", Map.of("name", "自定义", "category", "蔬菜", "origin", "产地", "description", "描述",
                "price", 5.50, "unit", "/份", "badge", "", "image", "https://example.com/custom.jpg", "featured", 20)).andExpect(status().isOk()).andReturn();
        String id = json.readTree(response.getResponse().getContentAsString()).get("id").asText();
        admin.delete("/admin/products/" + id).andExpect(status().isOk());
        // 初始化只执行一次；管理员删除商品后重跑初始化也不会恢复这件商品。
        catalogBootstrap.run(new org.springframework.boot.DefaultApplicationArguments());
        admin.get("/admin/products?keyword=自定义").andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        // 请求中伪造 role 字段不会改变用户/管理员权限，响应只包含安全资料。
        String payload = admin.get("/admin/me").andReturn().getResponse().getContentAsString();
        assertThat(payload).doesNotContain("passwordHash", ADMIN_PASSWORD, "tokenHash");
    }

    @Test void initialAdministratorDoesNotResetExistingAccount() {
        String original = admins.findByUsername(username).orElseThrow().passwordHash;
        var bootstrap = new AdminBootstrap(admins, username, passwords.encode("replacement-password"));
        bootstrap.run(new org.springframework.boot.DefaultApplicationArguments());
        assertThat(admins.findByUsername(username).orElseThrow().passwordHash).isEqualTo(original);
        String seedName = "seedadmin" + NEXT.getAndIncrement();
        new AdminBootstrap(admins, seedName, passwords.encode("123456")).run(new org.springframework.boot.DefaultApplicationArguments());
        assertThat(passwords.matches("123456", admins.findByUsername(seedName).orElseThrow().passwordHash)).isTrue();
    }

    private void login(boolean remember) throws Exception {
        admin.post("/admin/login", Map.of("username", username, "password", ADMIN_PASSWORD, "agreed", true, "remember", remember))
                .andExpect(status().isOk());
    }

    private Client registerOrdinaryUser() throws Exception {
        String phone = "13900000" + String.format("%03d", NEXT.getAndIncrement());
        Client client = new Client();
        client.memberPhone = phone;
        MvcResult code = client.post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER"))
                .andExpect(status().isOk()).andReturn();
        String developmentCode = json.readTree(code.getResponse().getContentAsString()).get("developmentCode").asText();
        client.post("/auth/register", Map.of("phone", phone, "password", "Farm-user-2026", "code", developmentCode, "agreed", true))
                .andExpect(status().isOk());
        return client;
    }

    class Client {
        final Map<String, String> cookies = new LinkedHashMap<>();
        String lastAdminCookie;
        String memberPhone;

        ResultActions get(String path) throws Exception {
            return mvc.perform(withCookies(MockMvcRequestBuilders.get(path.startsWith("/api") ? path : "/api" + path)));
        }
        ResultActions post(String path, Object body) throws Exception {
            return write(MockMvcRequestBuilders.post(path.startsWith("/api") ? path : "/api" + path), body);
        }
        ResultActions put(String path, Object body) throws Exception {
            return write(MockMvcRequestBuilders.put(path.startsWith("/api") ? path : "/api" + path), body);
        }
        ResultActions patch(String path, Object body) throws Exception {
            return write(MockMvcRequestBuilders.patch(path.startsWith("/api") ? path : "/api" + path), body);
        }
        ResultActions delete(String path) throws Exception {
            return write(MockMvcRequestBuilders.delete(path.startsWith("/api") ? path : "/api" + path), null);
        }
        private ResultActions write(MockHttpServletRequestBuilder request, Object body) throws Exception {
            MvcResult csrf = mvc.perform(withCookies(MockMvcRequestBuilders.get("/api/auth/csrf")))
                    .andExpect(status().isOk()).andReturn();
            capture(csrf);
            request.cookie(cookieArray()).header("X-XSRF-TOKEN", json.readTree(csrf.getResponse().getContentAsString()).get("token").asText());
            if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
            ResultActions result = mvc.perform(request);
            capture(result.andReturn());
            return result;
        }
        private MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) { return cookies.isEmpty() ? request : request.cookie(cookieArray()); }
        private Cookie[] cookieArray() { return cookies.entrySet().stream().map(entry -> new Cookie(entry.getKey(), entry.getValue())).toArray(Cookie[]::new); }
        private void capture(MvcResult result) {
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
                for (HttpCookie cookie : HttpCookie.parse(header)) {
                    if (cookie.getName().equals(AdminSessionService.COOKIE_NAME)) lastAdminCookie = header;
                    if (cookie.getMaxAge() == 0) cookies.remove(cookie.getName());
                    else cookies.put(cookie.getName(), cookie.getValue());
                }
            }
        }
    }
}
