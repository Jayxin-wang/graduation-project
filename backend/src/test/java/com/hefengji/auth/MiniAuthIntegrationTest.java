package com.hefengji.auth;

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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:mini;MODE=MySQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MiniAuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AccountRepository accounts;
    @Autowired LoginSessionRepository sessions;
    @Autowired PasswordEncoder passwords;
    @Autowired JdbcTemplate db;
    @MockitoBean WechatClient wechat;
    static final AtomicLong NEXT = new AtomicLong(13640000000L);
    static final String PASSWORD = "Layered-field-42";
    static final String BASE = "/api/auth/mini-";
    Account account;

    @BeforeEach void prepare() throws Exception {
        var migration = Files.readString(Path.of("database/mini-wechat-upgrade.sql"));
        db.execute(migration.substring(migration.indexOf("CREATE TABLE"), migration.indexOf(" ENGINE=")));
        account = new Account();
        account.phone = Long.toString(NEXT.incrementAndGet());
        account.passwordHash = passwords.encode(PASSWORD);
        account.nickname = "禾风小农";
        account.createdAt = Instant.now();
        account.agreementVersion = "2026-10-30";
        account = accounts.saveAndFlush(account);
    }

    ResultActions submit(String action, Map<String, ?> body, String token) throws Exception {
        var request = post(BASE + action).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return mvc.perform(request);
    }
    ResultActions me(String token) throws Exception {
        return mvc.perform(get(BASE + "me").header("Authorization", "Bearer " + token));
    }
    String passwordLogin(String role) throws Exception {
        var body = submit("password", Map.of("phone", account.phone, "password", PASSWORD, "agreed", true, "role", "FARMER"), null)
                .andExpect(status().isOk()).andExpect(header().doesNotExist("Set-Cookie"))
                .andExpect(jsonPath("$.user.id").value(account.id.toString())).andExpect(jsonPath("$.user.role").value(role))
                .andReturn().getResponse().getContentAsString();
        // 小程序需要与 Web 共用账号资料；手机号可以作为已登录账号资料返回，
        // 但密码摘要和微信服务端敏感字段绝不能出现在响应中。
        assertThat(body).contains(account.phone).doesNotContain("password", "session_key", "openid");
        String token = json.readTree(body).get("token").asText();
        assertThat(token).hasSize(43);
        return token;
    }

    private String testCode(String phone, String purpose) throws Exception {
        var result = submit("codes", Map.of("phone", phone, "purpose", purpose), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.developmentCode").isNotEmpty());
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("developmentCode").asText();
    }

    @Test void registrationCodeLoginAndPasswordResetKeepTheSameBuyer() throws Exception {
        String phone = Long.toString(NEXT.incrementAndGet());
        var registered = submit("register", Map.of("phone", phone, "password", PASSWORD, "agreed", true,
                        "code", testCode(phone, "REGISTER")), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("USER"));
        String id = json.readTree(registered.andReturn().getResponse().getContentAsString()).at("/user/id").asText();
        submit("code", Map.of("phone", phone, "agreed", true, "code", testCode(phone, "LOGIN")), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(id));
        String updated = "Fresh-harvest-73";
        submit("reset-password", Map.of("phone", phone, "password", updated, "code", testCode(phone, "RESET_PASSWORD")), null)
                .andExpect(status().isOk());
        submit("password", Map.of("phone", phone, "agreed", true, "password", updated), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(id));
    }

    @Test void loginValidatesAgreementAndDatabaseRoles() throws Exception {
        submit("password", Map.of("phone", account.phone, "password", PASSWORD, "agreed", false), null).andExpect(status().isBadRequest());
        submit("password", Map.of("phone", account.phone, "password", "wrong", "agreed", true), null).andExpect(status().isUnauthorized());
        String token = passwordLogin("USER");
        account.role = "FARMER";
        account.farmerStatus = "PENDING";
        accounts.saveAndFlush(account);
        me(token).andExpect(jsonPath("$.user.role").value("USER"));
        account.farmerStatus = "APPROVED";
        accounts.saveAndFlush(account);
        me(token).andExpect(jsonPath("$.user.role").value("FARMER"));
        passwordLogin("FARMER");
        account.role = "ADMIN";
        accounts.saveAndFlush(account);
        me(token).andExpect(status().isUnauthorized());
        submit("password", Map.of("phone", account.phone, "password", PASSWORD, "agreed", true), null).andExpect(status().isForbidden());
    }

    @Test void miniAndWebSessionsAreIsolatedAndRevocable() throws Exception {
        String token = passwordLogin("USER");
        me(token).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").cookie(new Cookie(SessionService.COOKIE_NAME, token))).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "me").cookie(new Cookie(SessionService.COOKIE_NAME, token))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        submit("logout", Map.of(), token).andExpect(status().isOk());
        me(token).andExpect(status().isUnauthorized());
        String next = passwordLogin("USER");
        var session = sessions.findAll().stream().filter(item -> item.account.id.equals(account.id)).findFirst().orElseThrow();
        assertThat(session.tokenHash).isNotEqualTo(next);
        session.expiresAt = Instant.now().minusSeconds(5);
        sessions.saveAndFlush(session);
        me(next).andExpect(status().isUnauthorized());
    }

    @Test void approvedMiniFarmerUsesTheSameFarmerBusinessApi() throws Exception {
        String token = passwordLogin("USER");
        account.role = "FARMER";
        account.farmerStatus = "APPROVED";
        accounts.saveAndFlush(account);

        me(token).andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("FARMER"));
        mvc.perform(get("/api/farmer/statistics").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.productCount").value(0));
        mvc.perform(get("/api/farmer/products?page=0&size=10").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isArray());
    }

    @Test void nestedAddressMutationsUseMiniBearerSecurityChain() throws Exception {
        String token = passwordLogin("USER");
        Map<String, Object> first = Map.of("expectedUserId", account.id, "recipient", "Test One", "phone", "13800000000",
                "province", "Fujian", "city", "Xiamen", "district", "Siming", "detailAddress", "Road 1", "label", "", "defaultAddress", true);
        Map<String, Object> second = Map.of("expectedUserId", account.id, "recipient", "Test Two", "phone", "13800000001",
                "province", "Fujian", "city", "Xiamen", "district", "Siming", "detailAddress", "Road 2", "label", "", "defaultAddress", false);
        String firstResponse = mvc.perform(post(BASE + "addresses").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(first)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String secondResponse = mvc.perform(post(BASE + "addresses").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(second)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long secondId = json.readTree(secondResponse).path("addresses").get(1).path("id").asLong();
        Map<String, Object> edited = new HashMap<>(second);
        edited.put("detailAddress", "Road 2 updated");
        mvc.perform(put(BASE + "addresses/" + secondId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(edited)))
                .andExpect(status().isOk());
        long firstId = json.readTree(firstResponse).path("addresses").get(0).path("id").asLong();
        mvc.perform(patch(BASE + "addresses/" + secondId + "/default").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("expectedUserId", account.id))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].id").value(secondId))
                .andExpect(jsonPath("$.addresses[0].defaultAddress").value(true));
        assertThat(firstId).isNotEqualTo(secondId);
        // 小程序用 PUT，兼容原 PATCH，删除默认地址后自动补选剩余地址。
        var owner = json.writeValueAsBytes(Map.of("expectedUserId", account.id));
        mvc.perform(put(BASE + "addresses/" + firstId + "/default").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].id").value(firstId))
                .andExpect(jsonPath("$.addresses[1].defaultAddress").value(false));
        mvc.perform(delete(BASE + "addresses/" + firstId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.addresses.length()").value(1))
                .andExpect(jsonPath("$.addresses[0].id").value(secondId)).andExpect(jsonPath("$.addresses[0].defaultAddress").value(true));
    }

    @Test void miniProfileCanBeEditedWithTheBearerSession() throws Exception {
        String token = passwordLogin("USER");
        var body = Map.of("expectedUserId", account.id, "nickname", "Updated Profile", "avatarUrl", "",
                "gender", "female", "birthday", "1998-02-03", "region", "Fujian · Xiamen",
                "signature", "Fresh every day", "importLegacy", false);
        mvc.perform(put(BASE + "profile").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.nickname").value("Updated Profile"))
                .andExpect(jsonPath("$.user.gender").value("female"))
                .andExpect(jsonPath("$.user.birthday").value("1998-02-03"))
                .andExpect(jsonPath("$.user.region").value("Fujian · Xiamen"))
                .andExpect(jsonPath("$.user.signature").value("Fresh every day"));
    }

    @Test void wechatNeedsExplicitBindingAndCannotOverwriteAnotherAccount() throws Exception {
        when(wechat.enabled()).thenReturn(true);
        when(wechat.appId()).thenReturn("unit-test-app");
        when(wechat.exchange(anyString())).thenReturn("wechat-user-A");
        var login = Map.of("code", "first", "agreed", true);
        submit("login", login, null).andExpect(status().isConflict());
        String token = passwordLogin("USER");
        var bind = Map.of("code", "second", "password", PASSWORD);
        submit("bind", bind, null).andExpect(status().isUnauthorized());
        submit("bind", Map.of("code", "unused", "password", "wrong"), token).andExpect(status().isBadRequest());
        submit("bind", bind, token).andExpect(status().isOk()).andExpect(jsonPath("$.bound").value(true));
        mvc.perform(get(BASE + "wechat").header("Authorization", "Bearer " + token)).andExpect(jsonPath("$.bound").value(true));
        var originalId = account.id;
        prepare();
        submit("bind", bind, passwordLogin("USER")).andExpect(status().isConflict());
        var response = submit("login", Map.of("code", "third", "agreed", true), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(originalId.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(response).doesNotContain("wechat-user-A", "openid", "session_key");
        submit("unbind", Map.of("password", PASSWORD), token).andExpect(status().isOk());
        submit("login", login, null).andExpect(status().isConflict());
    }

    @Test void miniAccountSecurityUsesBearerAndRevokesSessionsAfterCredentialChanges() throws Exception {
        String token = passwordLogin("USER");
        String security = "/api/auth/mini-security";
        var emailCodeRequest = Map.of("expectedUserId", account.id, "currentPassword", PASSWORD,
                "action", "BIND_EMAIL", "target", "security-check@example.com");
        String emailCodeResponse = mvc.perform(post(security + "/codes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(emailCodeRequest)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String emailCode = json.readTree(emailCodeResponse).path("developmentCode").asText();
        mvc.perform(put(security + "/email").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                                "expectedUserId", account.id, "currentPassword", PASSWORD,
                                "email", "security-check@example.com", "code", emailCode))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value("security-check@example.com"));
        me(token).andExpect(status().isOk());

        String newPhone = Long.toString(NEXT.incrementAndGet());
        var phoneCodeRequest = Map.of("expectedUserId", account.id, "currentPassword", PASSWORD,
                "action", "CHANGE_PHONE", "target", newPhone);
        String phoneCodeResponse = mvc.perform(post(security + "/codes").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(phoneCodeRequest)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String phoneCode = json.readTree(phoneCodeResponse).path("developmentCode").asText();
        mvc.perform(put(security + "/phone").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                                "expectedUserId", account.id, "currentPassword", PASSWORD,
                                "newPhone", newPhone, "code", phoneCode))))
                .andExpect(status().isOk());
        me(token).andExpect(status().isUnauthorized());

        String freshToken = submit("password", Map.of("phone", newPhone, "password", PASSWORD, "agreed", true), null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        freshToken = json.readTree(freshToken).path("token").asText();
        String updatedPassword = "New-field-password-53";
        mvc.perform(put(security + "/password").header("Authorization", "Bearer " + freshToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                                "expectedUserId", account.id, "currentPassword", PASSWORD, "newPassword", updatedPassword))))
                .andExpect(status().isOk());
        me(freshToken).andExpect(status().isUnauthorized());
        String updatedLogin = submit("password", Map.of("phone", newPhone, "password", updatedPassword, "agreed", true), null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String finalToken = json.readTree(updatedLogin).path("token").asText();
        String deleteCodeResponse = mvc.perform(post(security + "/codes").header("Authorization", "Bearer " + finalToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                                "expectedUserId", account.id, "currentPassword", updatedPassword, "action", "DELETE_ACCOUNT"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String deleteCode = json.readTree(deleteCodeResponse).path("developmentCode").asText();
        mvc.perform(delete(security).header("Authorization", "Bearer " + finalToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                                "expectedUserId", account.id, "currentPassword", updatedPassword,
                                "code", deleteCode, "confirmed", true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("账号已注销"));
        me(finalToken).andExpect(status().isUnauthorized());
        assertThat(accounts.findById(account.id)).isEmpty();
    }
    @Test void unavailableWechatDoesNotDisablePasswordLoginOrExposeSecrets() throws Exception {
        mvc.perform(get(BASE + "wechat")).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        passwordLogin("USER");
        var disabled = new WechatClient("", "", json);
        assertThatThrownBy(() -> disabled.exchange("code")).isInstanceOf(ApiException.class);
        assertThat(disabled.parse(json.writeValueAsBytes(Map.of("openid", "user123", "session_key", "hidden")))).isEqualTo("user123");
        assertThatThrownBy(() -> disabled.parse(json.writeValueAsBytes(Map.of("errcode", 40029, "errmsg", "hidden"))))
                .isInstanceOf(ApiException.class).hasMessageNotContaining("hidden");
    }
}
