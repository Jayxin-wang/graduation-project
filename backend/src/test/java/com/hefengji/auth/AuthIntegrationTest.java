package com.hefengji.auth;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.net.HttpCookie;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 使用真实 Security 过滤器、Controller、Service 和 Repository，测试数据库用 H2。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AccountRepository accounts;
    @Autowired LoginSessionRepository sessions;
    @Autowired PasswordEncoder passwords;
    static final AtomicLong NEXT_PHONE = new AtomicLong(13800000000L);
    static final String PASSWORD = "Farm-pass-2026";
    String phone;
    Client client;

    // 每个用例使用不同的演示手机号和独立 Cookie 容器，避免用例间账号冲突。
    @BeforeEach void prepare() { phone = Long.toString(NEXT_PHONE.incrementAndGet()); client = new Client(); }

    /** 验证游客无法读取资料，缺失 CSRF 的写请求被拒绝。 */
    @Test void anonymousCannotReadProfileAndCsrfIsRequired() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    /** 验证注册落库的是 BCrypt 摘要，Cookie 能恢复身份，响应不包含密码。 */
    @Test void registrationStoresBcryptAndRestoresProfileFromCookie() throws Exception {
        var response = client.register(phone, PASSWORD).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("passwordHash", PASSWORD, "tokenHash");
        Account account = accounts.findByPhone(phone).orElseThrow();
        assertThat(account.passwordHash).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(passwords.matches(PASSWORD, account.passwordHash)).isTrue();
        client.me().andExpect(status().isOk()).andExpect(jsonPath("$.user.phone").value(phone));
        assertThat(client.lastSessionCookie).contains("HttpOnly", "SameSite=Lax").doesNotContain("Max-Age");
    }

    /** 验证错误密码被拒绝，以及“记住我”与普通登录的 Cookie 有效期。 */
    @Test void loginChecksDatabasePasswordAndRememberMeSetsCookieLifetime() throws Exception {
        client.register(phone, PASSWORD).andExpect(status().isOk());
        client.post("/auth/logout", Map.of()).andExpect(status().isOk());
        client.login(phone, "wrong-password", false).andExpect(status().isUnauthorized());
        client.login(phone, PASSWORD, true).andExpect(status().isOk());
        assertThat(client.lastSessionCookie).contains("Max-Age=604800", "HttpOnly");
        client.me().andExpect(status().isOk());
    }

    /** 验证退出后即便重用之前复制的 Cookie，也无法恢复登录。 */
    @Test void logoutRevokesCopiedCookie() throws Exception {
        client.register(phone, PASSWORD).andExpect(status().isOk());
        Cookie stolen = new Cookie(SessionService.COOKIE_NAME, client.cookies.get(SessionService.COOKIE_NAME));
        client.post("/auth/logout", Map.of()).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(stolen)).andExpect(status().isUnauthorized());
    }

    /** 验证手机号唯一约束与协议必选规则。 */
    @Test void duplicatePhoneAndMissingAgreementAreRejected() throws Exception {
        client.register(phone, PASSWORD).andExpect(status().isOk());
        String secondCode = new Client().code(phone, "LOGIN");
        client.post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "code", secondCode, "agreed", true))
                .andExpect(status().isConflict());
        client.post("/auth/login", Map.of("phone", phone, "password", PASSWORD, "method", "PASSWORD", "agreed", false))
                .andExpect(status().isBadRequest());
    }

    /** 验证密码重置使各设备旧登录及旧密码同时失效。 */
    @Test void resetPasswordRevokesAllDevicesAndOldPassword() throws Exception {
        client.register(phone, PASSWORD).andExpect(status().isOk());
        Client secondDevice = new Client();
        secondDevice.login(phone, PASSWORD, true).andExpect(status().isOk());
        String code = client.code(phone, "RESET_PASSWORD");
        client.post("/auth/reset-password", Map.of("phone", phone, "password", "New-password-2026", "code", code))
                .andExpect(status().isOk());
        secondDevice.me().andExpect(status().isUnauthorized());
        client.login(phone, PASSWORD, false).andExpect(status().isUnauthorized());
        client.login(phone, "New-password-2026", false).andExpect(status().isOk());
    }

    /** 验证验证码用途隔离、一次使用和重复发送频率限制。 */
    @Test void codesArePurposeBoundSingleUseAndThrottled() throws Exception {
        client.register(phone, PASSWORD).andExpect(status().isOk());
        String code = client.code(phone, "LOGIN");
        client.post("/auth/reset-password", Map.of("phone", phone, "password", "New-password-2026", "code", code))
                .andExpect(status().isBadRequest());
        Map<String, Object> login = Map.of("phone", phone, "method", "CODE", "code", code, "agreed", true);
        client.post("/auth/login", login).andExpect(status().isOk());
        client.post("/auth/login", login).andExpect(status().isBadRequest());
        client.post("/auth/codes", Map.of("phone", phone, "purpose", "LOGIN")).andExpect(status().isTooManyRequests());
    }

    /** 验证已过期记录与伪造凭证均不能认证。 */
    @Test void expiredAndTamperedCookiesCannotAuthenticate() throws Exception {
        client.register(phone, PASSWORD).andExpect(status().isOk());
        Account account = accounts.findByPhone(phone).orElseThrow();
        LoginSession session = sessions.findAll().stream().filter(item -> item.account.id.equals(account.id)).findFirst().orElseThrow();
        session.expiresAt = Instant.now().minusSeconds(1);
        sessions.saveAndFlush(session);
        client.me().andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").cookie(new Cookie(SessionService.COOKIE_NAME, "a".repeat(43))))
                .andExpect(status().isUnauthorized());
    }

    /** 验证连续输错五次后，即使输入原正确验证码也不能继续使用。 */
    @Test void invalidCodeIsLockedAfterFiveAttempts() throws Exception {
        String code = client.code(phone, "REGISTER");
        String wrongCode = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            client.post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "code", wrongCode, "agreed", true))
                    .andExpect(status().isBadRequest());
        }
        client.post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "code", code, "agreed", true))
                .andExpect(status().isBadRequest());
        assertThat(accounts.existsByPhone(phone)).isFalse();
    }

    /** 验证提交的 CSRF 请求头必须与令牌存储匹配。 */
    @Test void csrfCookieAndHeaderMustMatch() throws Exception {
        client.csrf();
        mvc.perform(post("/api/auth/logout").cookie(client.cookieArray()).header("X-XSRF-TOKEN", "wrong-token")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    /** 模拟浏览器保存 Cookie，以及 axios 先取 CSRF 再提交 JSON 的完整流程。 */
    class Client {
        final Map<String, String> cookies = new HashMap<>();
        String lastSessionCookie;
        Cookie[] cookieArray() { return cookies.entrySet().stream().map(e -> new Cookie(e.getKey(), e.getValue())).toArray(Cookie[]::new); }
        void capture(MvcResult result) {
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
                for (HttpCookie cookie : HttpCookie.parse(header)) {
                    if (cookie.getName().equals(SessionService.COOKIE_NAME)) lastSessionCookie = header;
                    if (cookie.getMaxAge() == 0) cookies.remove(cookie.getName());
                    else cookies.put(cookie.getName(), cookie.getValue());
                }
            }
        }
        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder builder) {
            return cookies.isEmpty() ? builder : builder.cookie(cookieArray());
        }
        String csrf() throws Exception {
            MvcResult result = mvc.perform(withCookies(get("/api/auth/csrf"))).andExpect(status().isOk()).andReturn();
            capture(result);
            return json.readTree(result.getResponse().getContentAsString()).get("token").asText();
        }
        ResultActions post(String endpoint, Object body) throws Exception {
            String token = csrf();
            ResultActions result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api" + endpoint)
                    .cookie(cookieArray()).header("X-XSRF-TOKEN", token).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(body)));
            capture(result.andReturn());
            return result;
        }
        String code(String phone, String purpose) throws Exception {
            var result = post("/auth/codes", Map.of("phone", phone, "purpose", purpose)).andExpect(status().isOk()).andReturn();
            return json.readTree(result.getResponse().getContentAsString()).get("developmentCode").asText();
        }
        ResultActions register(String phone, String password) throws Exception {
            return post("/auth/register", Map.of("phone", phone, "password", password, "code", code(phone, "REGISTER"), "agreed", true));
        }
        ResultActions login(String phone, String password, boolean remember) throws Exception {
            return post("/auth/login", Map.of("phone", phone, "password", password, "method", "PASSWORD", "remember", remember, "agreed", true));
        }
        ResultActions me() throws Exception { return mvc.perform(withCookies(get("/api/auth/me"))); }
    }
}
