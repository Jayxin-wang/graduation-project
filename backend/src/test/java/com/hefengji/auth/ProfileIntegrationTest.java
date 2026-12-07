package com.hefengji.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.HttpCookie;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 真实资料接口回归：使用内存数据库与独立临时头像目录，不修改本机 MySQL 的用户。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13700000000L);
    static final Path AVATARS = Path.of(System.getProperty("java.io.tmpdir"), "hefengji-profile-test-" + UUID.randomUUID());
    static final String PASSWORD = "Farm-profile-2026";
    @DynamicPropertySource static void testProperties(DynamicPropertyRegistry properties) {
        properties.add("app.profile.avatar-directory", AVATARS::toString);
        properties.add("spring.datasource.url", () -> "jdbc:h2:mem:hefengji_profile;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AccountRepository accounts;
    Client browser;
    Long ownerId;
    String phone;

    @BeforeEach void register() throws Exception {
        browser = new Client();
        phone = Long.toString(NEXT.incrementAndGet());
        var code = browser.post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER")).andExpect(status().isOk()).andReturn();
        var response = browser.post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "agreed", true,
                "code", json.readTree(code.getResponse().getContentAsString()).get("developmentCode").asText()))
                .andExpect(status().isOk()).andReturn();
        ownerId = json.readTree(response.getResponse().getContentAsString()).path("user").path("id").asLong();
    }

    @Test void savedProfileIsInDatabaseAndReadByANewLogin() throws Exception {
        String originalHash = accounts.findById(ownerId).orElseThrow().passwordHash;
        var input = validProfile();
        input.put("nickname", "  小田爱种田  ");
        input.put("phone", "13999999999"); input.put("passwordHash", "forged"); input.put("role", "ADMIN");
        var response = browser.put("/auth/profile", input).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.nickname").value("小田爱种田"))
                .andExpect(jsonPath("$.user.gender").value("male"))
                .andExpect(jsonPath("$.user.birthday").value("2003-06-15"))
                .andExpect(jsonPath("$.user.profileUpdatedAt").isNotEmpty()).andReturn();
        assertThat(response.getResponse().getContentAsString()).doesNotContain("passwordHash", originalHash, PASSWORD);
        var saved = accounts.findById(ownerId).orElseThrow();
        assertThat(saved.phone).isEqualTo(phone);
        assertThat(saved.passwordHash).isEqualTo(originalHash);
        assertThat(saved.region).isEqualTo("广东省 · 广州市");
        assertThat(saved.signature).isEqualTo("认真生活，好好吃饭");
        Client otherBrowser = new Client();
        otherBrowser.post("/auth/login", Map.of("phone", phone, "password", PASSWORD, "method", "PASSWORD", "agreed", true))
                .andExpect(status().isOk());
        otherBrowser.get("/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.user.signature").value(saved.signature))
                .andExpect(jsonPath("$.user.nickname").value(saved.nickname));
    }

    @Test void authenticationAndCsrfAreRequired() throws Exception {
        mvc.perform(put("/api/auth/profile").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(validProfile())))
                .andExpect(status().isForbidden());
        new Client().put("/auth/profile", validProfile()).andExpect(status().isUnauthorized());
    }

    @Test void cannotUpdateAnotherAccountOrAnOldAccountAfterSwitch() throws Exception {
        var input = validProfile();
        input.put("expectedUserId", ownerId + 10000);
        browser.put("/auth/profile", input).andExpect(status().isConflict());
        assertThat(accounts.findById(ownerId).orElseThrow().profileUpdatedAt).isNull();
    }

    @Test void invalidFieldsDoNotPartiallyChangeDatabase() throws Exception {
        for (var entry : Map.<String,Object>of("gender", "ADMIN", "birthday", "2999-01-01", "nickname", " ",
                "region", "地".repeat(51), "signature", "签".repeat(81)).entrySet()) {
            var input = validProfile(); input.put(entry.getKey(), entry.getValue());
            browser.put("/auth/profile", input).andExpect(status().isBadRequest());
        }
        var input = validProfile(); input.put("birthday", "1899-01-01");
        browser.put("/auth/profile", input).andExpect(status().isBadRequest());
        input = validProfile(); input.put("birthday", "2023-02-30");
        browser.put("/auth/profile", input).andExpect(status().isBadRequest());
        assertThat(accounts.findById(ownerId).orElseThrow().profileUpdatedAt).isNull();
    }

    @Test void legacyImportRunsOnceAndCannotOverwriteLaterEdits() throws Exception {
        var input = validProfile(); input.put("importLegacy", true);
        browser.put("/auth/profile", input).andExpect(status().isOk());
        input.put("nickname", "数据库里的新昵称"); input.put("importLegacy", false);
        browser.put("/auth/profile", input).andExpect(status().isOk());
        input.put("nickname", "另一浏览器的旧昵称"); input.put("importLegacy", true);
        browser.put("/auth/profile", input).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.nickname").value("数据库里的新昵称"));
    }

    @Test void avatarIsServedPersistentlyAndOldFilesAreCleanedAfterCommit() throws Exception {
        var input = validProfile(); input.put("avatarUrl", image(16));
        var result = browser.put("/auth/profile", input).andExpect(status().isOk()).andReturn();
        String first = json.readTree(result.getResponse().getContentAsString()).path("user").path("avatarUrl").asText();
        assertThat(first).startsWith("/api/avatars/").endsWith(".jpg");
        assertThat(accounts.findById(ownerId).orElseThrow().avatarUrl).isEqualTo(first);
        mvc.perform(get(first)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
        input.put("avatarUrl", first);
        browser.put("/auth/profile", input).andExpect(status().isOk()).andExpect(jsonPath("$.user.avatarUrl").value(first));
        input.put("avatarUrl", image(32));
        result = browser.put("/auth/profile", input).andExpect(status().isOk()).andReturn();
        String second = json.readTree(result.getResponse().getContentAsString()).path("user").path("avatarUrl").asText();
        assertThat(second).isNotEqualTo(first);
        mvc.perform(get(first)).andExpect(status().isNotFound());
        mvc.perform(get(second)).andExpect(status().isOk());
        input.put("avatarUrl", "");
        browser.put("/auth/profile", input).andExpect(status().isOk()).andExpect(jsonPath("$.user.avatarUrl").isEmpty());
        mvc.perform(get(second)).andExpect(status().isNotFound());
    }

    @Test void forgedOversizedAndForeignAvatarsAreRejected() throws Exception {
        for (String value : List.of("data:image/svg+xml;base64,PHN2Zz4=", "data:image/jpeg;base64,aGVsbG8=",
                "/api/avatars/" + UUID.randomUUID() + ".jpg", image(1025))) {
            var input = validProfile(); input.put("avatarUrl", value);
            browser.put("/auth/profile", input).andExpect(status().isBadRequest());
        }
        assertThat(accounts.findById(ownerId).orElseThrow().avatarUrl).isNull();
        assertThat(accounts.findById(ownerId).orElseThrow().profileUpdatedAt).isNull();
        mvc.perform(get("/api/avatars/not-a-generated-file.jpg")).andExpect(status().isNotFound());
    }

    @Test void optionalFieldsCanBeClearedWithoutLosingLogin() throws Exception {
        browser.put("/auth/profile", validProfile()).andExpect(status().isOk());
        var input = validProfile(); input.put("birthday", null); input.put("region", ""); input.put("signature", ""); input.put("gender", "secret");
        browser.put("/auth/profile", input).andExpect(status().isOk()).andExpect(jsonPath("$.user.birthday").isEmpty());
        var account = accounts.findById(ownerId).orElseThrow();
        assertThat(account.birthday).isNull(); assertThat(account.region).isEmpty(); assertThat(account.signature).isEmpty();
        browser.get("/auth/me").andExpect(status().isOk()).andExpect(jsonPath("$.user.gender").value("secret"));
    }

    @Test void concurrentLegacyImportCannotOverwriteManualSave() throws Exception {
        Client importing = new Client(); importing.cookies.putAll(browser.cookies);
        Client editing = new Client(); editing.cookies.putAll(browser.cookies);
        var legacy = validProfile(); legacy.put("nickname", "旧浏览器昵称"); legacy.put("importLegacy", true);
        var manual = validProfile(); manual.put("nickname", "用户主动保存的新昵称");
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> importing.put("/auth/profile", legacy).andExpect(status().isOk()));
            var second = executor.submit(() -> editing.put("/auth/profile", manual).andExpect(status().isOk()));
            first.get(10, TimeUnit.SECONDS); second.get(10, TimeUnit.SECONDS);
            assertThat(accounts.findById(ownerId).orElseThrow().nickname).isEqualTo("用户主动保存的新昵称");
        } finally { executor.shutdownNow(); }
    }

    private Map<String,Object> validProfile() {
        var body = new LinkedHashMap<String,Object>();
        body.put("expectedUserId", ownerId); body.put("nickname", "小田爱种田"); body.put("avatarUrl", "");
        body.put("gender", "male"); body.put("birthday", "2003-06-15"); body.put("region", "广东省 · 广州市");
        body.put("signature", "认真生活，好好吃饭"); body.put("importLegacy", false); return body;
    }
    private String image(int size) throws Exception {
        var image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream(); ImageIO.write(image, "png", bytes);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
    @AfterAll static void cleanup() throws Exception {
        if (Files.exists(AVATARS)) try (var paths = Files.walk(AVATARS)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    /** 与浏览器相同：保存 Cookie，每次写操作先取最新 CSRF 令牌。 */
    class Client {
        final Map<String,String> cookies = new LinkedHashMap<>();
        Cookie[] array() { return cookies.entrySet().stream().map(e -> new Cookie(e.getKey(), e.getValue())).toArray(Cookie[]::new); }
        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) { return cookies.isEmpty() ? request : request.cookie(array()); }
        ResultActions get(String path) throws Exception { return mvc.perform(withCookies(MockMvcRequestBuilders.get("/api" + path))); }
        ResultActions post(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.post("/api" + path), body); }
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
