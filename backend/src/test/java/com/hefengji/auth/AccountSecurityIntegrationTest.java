package com.hefengji.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hefengji.address.AddressRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import java.net.HttpCookie;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;

/** 在独立 H2 数据库验证安全设置，不触碰本机真实账号、密码和收货地址。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountSecurityIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13300000000L);
    static final String PASSWORD = "Farm-security-2026";
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> "jdbc:h2:mem:hefengji_security;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AccountRepository accounts;
    @Autowired AddressRepository addresses;
    @Autowired LoginSessionRepository sessions;
    @Autowired PasswordEncoder passwords;
    @Autowired VerificationCodeService codes;
    Client browser;
    Long ownerId;
    String phone;

    @BeforeEach void prepare() throws Exception {
        browser = new Client(); phone = Long.toString(NEXT.incrementAndGet());
        ownerId = register(browser, phone);
    }
    long register(Client client, String number) throws Exception {
        var sent = client.post("/auth/codes", Map.of("phone", number, "purpose", "REGISTER")).andExpect(status().isOk()).andReturn();
        var result = client.post("/auth/register", Map.of("phone", number, "password", PASSWORD, "agreed", true,
                "code", json.readTree(sent.getResponse().getContentAsString()).path("developmentCode").asText()))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("user").path("id").asLong();
    }
    Map<String,Object> body() { var body = new LinkedHashMap<String,Object>(); body.put("expectedUserId", ownerId); body.put("currentPassword", PASSWORD); return body; }
    String code(String action, String target) throws Exception {
        var input = body(); input.put("action", action); input.put("target", target);
        var result = browser.post("/account/security/codes", input).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("developmentCode").asText();
    }
    Client secondLogin() throws Exception {
        Client client = new Client(); login(client, phone, PASSWORD).andExpect(status().isOk()); return client;
    }
    ResultActions login(Client client, String number, String password) throws Exception {
        return client.post("/auth/login", Map.of("phone", number, "password", password, "method", "PASSWORD", "agreed", true, "remember", false));
    }
    void addAddress(Client client, long id) throws Exception {
        client.post("/addresses", Map.of("expectedUserId", id, "recipient", "测试收货人", "phone", "13800138000",
                "province", "广东省", "city", "广州市", "district", "天河区", "detailAddress", "测试街道 12 号", "label", "家", "defaultAddress", true)).andExpect(status().isOk());
    }

    @Test void visitorsAdminsAndMissingCsrfAreRejected() throws Exception {
        new Client().put("/account/security/password", Map.of()).andExpect(status().isUnauthorized());
        Client administrator = new Client();
        var token = administrator.get("/auth/csrf").andExpect(status().isOk()).andReturn(); administrator.capture(token);
        mvc.perform(put("/api/account/security/password").with(user("admin").roles("ADMIN")).cookie(administrator.array())
                .header("X-XSRF-TOKEN", json.readTree(token.getResponse().getContentAsString()).path("token").asText())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/account/security/password").cookie(browser.array())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }
    @Test void anonymousCodeRouteCannotIssueSecurityCodes() throws Exception {
        for (String action : List.of("CHANGE_PHONE", "BIND_EMAIL", "DELETE_ACCOUNT")) {
            new Client().post("/auth/codes", Map.of("phone", phone, "purpose", action)).andExpect(status().isBadRequest());
        }
    }
    @Test void wrongPasswordCannotRequestCodesOrChangeData() throws Exception {
        var input = body(); input.put("currentPassword", "Wrong-password"); input.put("newPassword", "New-security-2026");
        browser.put("/account/security/password", input).andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("当前密码不正确"));
        input.put("action", "BIND_EMAIL"); input.put("target", "wrong@example.com");
        browser.post("/account/security/codes", input).andExpect(status().isBadRequest());
        assertThat(passwords.matches(PASSWORD, accounts.findById(ownerId).orElseThrow().passwordHash)).isTrue();
        browser.get("/auth/me").andExpect(status().isOk());
    }
    @Test void staleAccountIdCannotTargetAnotherUser() throws Exception {
        var input = body(); input.put("expectedUserId", ownerId + 10000); input.put("newPassword", "New-security-2026");
        browser.put("/account/security/password", input).andExpect(status().isConflict());
        input.put("action", "DELETE_ACCOUNT"); input.put("target", phone);
        browser.post("/account/security/codes", input).andExpect(status().isConflict());
        assertThat(accounts.existsById(ownerId)).isTrue();
    }
    @Test void passwordUpdateStoresHashAndRevokesEverySession() throws Exception {
        Client other = secondLogin(); String original = accounts.findById(ownerId).orElseThrow().passwordHash;
        var input = body(); input.put("newPassword", "New-security-2026");
        browser.put("/account/security/password", input).andExpect(status().isOk());
        var account = accounts.findById(ownerId).orElseThrow();
        assertThat(account.passwordHash).isNotEqualTo(original).isNotEqualTo("New-security-2026");
        assertThat(passwords.matches("New-security-2026", account.passwordHash)).isTrue();
        browser.get("/auth/me").andExpect(status().isUnauthorized()); other.get("/auth/me").andExpect(status().isUnauthorized());
        login(new Client(), phone, PASSWORD).andExpect(status().isUnauthorized());
        login(browser, phone, "New-security-2026").andExpect(status().isOk());
    }
    @Test void sameShortAndOversizedUtf8PasswordsAreRejected() throws Exception {
        for (String next : List.of(PASSWORD, "short", "汉".repeat(30))) {
            var input = body(); input.put("newPassword", next);
            browser.put("/account/security/password", input).andExpect(status().isBadRequest());
        }
    }
    @Test void phoneUpdatePreservesUserAndAddressesAndRequiresNewLogin() throws Exception {
        Client other = secondLogin(); addAddress(browser, ownerId);
        String next = Long.toString(NEXT.incrementAndGet()); String value = code("CHANGE_PHONE", next);
        var input = body(); input.put("newPhone", next); input.put("code", value);
        browser.put("/account/security/phone", input).andExpect(status().isOk());
        assertThat(accounts.findById(ownerId).orElseThrow().phone).isEqualTo(next);
        assertThat(addresses.countByUser_Id(ownerId)).isEqualTo(1);
        other.get("/auth/me").andExpect(status().isUnauthorized()); browser.get("/auth/me").andExpect(status().isUnauthorized());
        login(new Client(), phone, PASSWORD).andExpect(status().isUnauthorized());
        login(browser, next, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(ownerId));
    }
    @Test void registeredPhoneAndInvalidTargetsAreRejectedBeforeIssuingCodes() throws Exception {
        String occupied = Long.toString(NEXT.incrementAndGet()); register(new Client(), occupied);
        for (String target : List.of(occupied, phone, "123")) {
            var input = body(); input.put("action", "CHANGE_PHONE"); input.put("target", target);
            browser.post("/account/security/codes", input).andExpect(target.equals(occupied) ? status().isConflict() : status().isBadRequest());
        }
        var invalid = body(); invalid.put("action", "BIND_EMAIL"); invalid.put("target", "not-an-email");
        browser.post("/account/security/codes", invalid).andExpect(status().isBadRequest());
        assertThat(accounts.findById(ownerId).orElseThrow().phone).isEqualTo(phone);
    }
    @Test void emailIsVerifiedNormalizedUniqueAndReadAfterRelogin() throws Exception {
        String email = "user" + ownerId + "@example.com"; String value = code("BIND_EMAIL", email.toUpperCase(Locale.ROOT));
        var input = body(); input.put("email", email.toUpperCase(Locale.ROOT)); input.put("code", value);
        browser.put("/account/security/email", input).andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(email));
        assertThat(accounts.findById(ownerId).orElseThrow().email).isEqualTo(email);
        browser.get("/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(email));
        login(new Client(), phone, PASSWORD).andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(email));
        Client another = new Client(); long anotherId = register(another, Long.toString(NEXT.incrementAndGet()));
        another.post("/account/security/codes", Map.of("expectedUserId", anotherId, "currentPassword", PASSWORD, "action", "BIND_EMAIL", "target", email)).andExpect(status().isConflict());
        assertThatThrownBy(() -> codes.verify("account:" + ownerId + ":" + email, AuthDtos.Purpose.BIND_EMAIL, value)).isInstanceOf(ApiException.class);
    }
    @Test void codeIsBoundToTargetOwnerAndPurposeAndCannotBeReplayed() throws Exception {
        String email = "scoped" + ownerId + "@example.com"; String value = code("BIND_EMAIL", email);
        var wrongTarget = body(); wrongTarget.put("email", "other" + email); wrongTarget.put("code", value);
        browser.put("/account/security/email", wrongTarget).andExpect(status().isBadRequest());
        var deletion = body(); deletion.put("code", value); deletion.put("confirmed", true);
        browser.delete("/account/security", deletion).andExpect(status().isBadRequest());
        Client other = new Client(); long id = register(other, Long.toString(NEXT.incrementAndGet()));
        other.put("/account/security/email", Map.of("expectedUserId", id, "currentPassword", PASSWORD, "email", email, "code", value)).andExpect(status().isBadRequest());
        var correct = body(); correct.put("email", email); correct.put("code", value);
        browser.put("/account/security/email", correct).andExpect(status().isOk());
    }
    @Test void deletionRequiresConsentAndRemovesOnlyCurrentUsersData() throws Exception {
        Client otherSession = secondLogin(); addAddress(browser, ownerId);
        Client otherUser = new Client(); long otherId = register(otherUser, Long.toString(NEXT.incrementAndGet())); addAddress(otherUser, otherId);
        String value = code("DELETE_ACCOUNT", "ignored-client-target");
        var input = body(); input.put("code", value); input.put("confirmed", false);
        browser.delete("/account/security", input).andExpect(status().isBadRequest());
        assertThat(accounts.existsById(ownerId)).isTrue();
        input.put("confirmed", true);
        browser.delete("/account/security", input).andExpect(status().isOk());
        assertThat(accounts.existsById(ownerId)).isFalse(); assertThat(addresses.countByUser_Id(ownerId)).isZero();
        browser.get("/auth/me").andExpect(status().isUnauthorized()); otherSession.get("/auth/me").andExpect(status().isUnauthorized());
        assertThat(accounts.existsById(otherId)).isTrue(); assertThat(addresses.countByUser_Id(otherId)).isEqualTo(1);
        otherUser.get("/auth/me").andExpect(status().isOk());
    }
    @Test void unavailableEmailProviderDoesNotPretendToSendMail() {
        VerificationCodeService production = new VerificationCodeService(new RequestLimiter(), false);
        assertThatThrownBy(() -> production.send("account:1:a@example.com", AuthDtos.Purpose.BIND_EMAIL))
                .isInstanceOf(ApiException.class).hasMessage("邮件服务尚未配置，请联系开发者");
    }

    /** 与浏览器相同：保存 Cookie，每次写操作先取最新 CSRF 令牌。 */
    class Client {
        final Map<String,String> cookies = new LinkedHashMap<>();
        Cookie[] array() { return cookies.entrySet().stream().map(e -> new Cookie(e.getKey(), e.getValue())).toArray(Cookie[]::new); }
        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) { return cookies.isEmpty() ? request : request.cookie(array()); }
        ResultActions get(String path) throws Exception { return mvc.perform(withCookies(MockMvcRequestBuilders.get("/api" + path))); }
        ResultActions post(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.post("/api" + path), body); }
        ResultActions delete(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.delete("/api" + path), body); }
        ResultActions put(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.put("/api" + path), body); }
        ResultActions write(MockHttpServletRequestBuilder request,Object body) throws Exception {
            var csrf = get("/auth/csrf").andExpect(status().isOk()).andReturn(); capture(csrf);
            var result = mvc.perform(withCookies(request).header("X-XSRF-TOKEN",json.readTree(csrf.getResponse().getContentAsString()).path("token").asText())
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
            capture(result.andReturn()); return result;
        }
        void capture(MvcResult result) {
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) for (HttpCookie cookie : HttpCookie.parse(header)) {
                if (cookie.getMaxAge() == 0) cookies.remove(cookie.getName()); else cookies.put(cookie.getName(), cookie.getValue());
            }
        }
    }
}
