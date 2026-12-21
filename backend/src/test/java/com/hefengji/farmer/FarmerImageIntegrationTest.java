package com.hefengji.farmer;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpCookie;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 使用 H2 和临时图片目录验证完整上传流程，不修改真实 MySQL 或用户图片。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FarmerImageIntegrationTest {
    static final Path IMAGES = Path.of(System.getProperty("java.io.tmpdir"), "hefengji-farmer-test-" + UUID.randomUUID());
    static final AtomicLong NEXT_PHONE = new AtomicLong(13600000000L);
    static final String PASSWORD = "Farm-upload-2026";

    @DynamicPropertySource static void properties(DynamicPropertyRegistry properties) {
        properties.add("app.farmer.image-directory", IMAGES::toString);
        properties.add("spring.datasource.url", () -> "jdbc:h2:mem:hefengji_farmer_images;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired FarmerApplicationRepository applications;
    Client browser;
    Long ownerId;

    @BeforeEach void register() throws Exception {
        browser = registerClient();
        ownerId = browser.ownerId;
    }

    /** 未明确同意时拒绝申请；校验发生在保存资料之前，不生成申请记录。 */
    @Test void applicationRequiresExplicitAgreementConsent() throws Exception {
        var missing = application("https://example.com/base.jpg");
        missing.remove("agreed");
        browser.post("/account/farmer-application", missing).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请先阅读并同意《禾风集农户入驻服务协议》"));
        var declined = application("https://example.com/base.jpg");
        declined.put("agreed", false);
        browser.post("/account/farmer-application", declined).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("请先阅读并同意《禾风集农户入驻服务协议》"));
        var unset = application("https://example.com/base.jpg");
        unset.put("agreed", null);
        browser.post("/account/farmer-application", unset).andExpect(status().isBadRequest());
        assertThat(applications.findTopByUserIdOrderByCreatedAtDesc(ownerId)).isEmpty();
        browser.post("/account/farmer-application", application("https://example.com/base.jpg"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.application.status").value("PENDING"));
    }

    @Test void uploadAndSubmitApplicationWithOptionalIdentityImage() throws Exception {
        String url = upload(browser, png(64, 40));
        browser.getUrl(url).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("Cache-Control", "no-store"));
        browser.post("/account/farmer-application", application(url))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.application.baseImage").value(url))
                .andExpect(jsonPath("$.application.identityImage").value(""))
                .andExpect(jsonPath("$.application.status").value("PENDING"));
        browser.getUrl("/api/account/farmer-application")
                .andExpect(status().isOk()).andExpect(jsonPath("$.application.baseImage").value(url))
                .andExpect(jsonPath("$.application.baseImages[0]").value(url))
                .andExpect(jsonPath("$.application.identityImages").isEmpty());
        assertThat(applications.findTopByUserIdOrderByCreatedAtDesc(ownerId).orElseThrow().baseImage).isEqualTo(url);
        assertThat(Files.isRegularFile(IMAGES.resolve(url.substring(FarmerImageStorage.URL_PREFIX.length())))).isTrue();
    }

    @Test void miniApplicationPhotosAndStatusAreSharedWithWeb() throws Exception {
        var login = mvc.perform(post("/api/auth/mini-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("phone", browser.phone, "password", PASSWORD, "agreed", true))))
                .andExpect(status().isOk()).andReturn();
        String auth = "Bearer " + json.readTree(login.getResponse().getContentAsString()).path("token").asText();
        String path = "/api/auth/mini-farmer-application";
        var upload = mvc.perform(multipart(path + "/images").file(png(80, 40)).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk()).andReturn();
        String photo = json.readTree(upload.getResponse().getContentAsString()).path("url").asText();
        mvc.perform(get(photo).servletPath(photo).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG));
        var body = application("");
        body.remove("baseImage");
        body.put("baseImages", List.of(photo));
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.AUTHORIZATION, auth)
                        .content(json.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.application.status").value("PENDING"));
        browser.getUrl("/api/account/farmer-application").andExpect(status().isOk())
                .andExpect(jsonPath("$.application.baseImages[0]").value(photo))
                .andExpect(jsonPath("$.application.status").value("PENDING"));
        browser.getUrl(photo).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG));
    }

    @Test void uploadedIdentityAndBaseImagesRemainSeparate() throws Exception {
        String base = upload(browser, png(80, 40));
        String identity = upload(browser, png(40, 60));
        var body = application(base);
        body.put("identityImage", identity);
        browser.post("/account/farmer-application", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.application.baseImage").value(base))
                .andExpect(jsonPath("$.application.identityImage").value(identity));
    }

    @Test void submitApplicationSupportsMultipleImagesAndOperationMaterials() throws Exception {
        String identityFront = upload(browser, png(40, 60));
        String identityBack = upload(browser, png(41, 61));
        String baseFront = upload(browser, png(80, 40));
        String baseBack = upload(browser, png(81, 41));
        String operation = upload(browser, png(90, 45));
        var body = application(baseFront);
        body.remove("baseImage"); // 新前端仅传多图数组，不依赖旧的单图字段。
        body.put("identityImages", List.of(identityFront, identityBack));
        body.put("baseImages", List.of(baseFront, baseBack));
        body.put("operationImages", List.of(operation));
        browser.post("/account/farmer-application", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.maxImagesPerGroup").value(8))
                .andExpect(jsonPath("$.application.identityImages[0]").value(identityFront))
                .andExpect(jsonPath("$.application.identityImages[1]").value(identityBack))
                .andExpect(jsonPath("$.application.baseImages[0]").value(baseFront))
                .andExpect(jsonPath("$.application.baseImages[1]").value(baseBack))
                .andExpect(jsonPath("$.application.operationImages[0]").value(operation));
        // 独立 GET 从数据库重新读取，确认不会仅在提交响应中临时返回数组。
        browser.getUrl("/api/account/farmer-application").andExpect(status().isOk())
                .andExpect(jsonPath("$.application.identityImages.length()").value(2))
                .andExpect(jsonPath("$.application.baseImages[1]").value(baseBack))
                .andExpect(jsonPath("$.application.operationImages[0]").value(operation));
        FarmerApplication stored = applications.findTopByUserIdOrderByCreatedAtDesc(ownerId).orElseThrow();
        assertThat(stored.baseImages).isEqualTo(baseFront + "\n" + baseBack);
        assertThat(stored.operationImages).isEqualTo(operation);

        Client administrator = administrator();
        administrator.getUrl("/api/admin/farmer-applications").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].baseImages[1]").value(baseBack))
                .andExpect(jsonPath("$.items[0].operationImages[0]").value(operation));
        administrator.getUrl(operation).andExpect(status().isOk());
    }

    @Test void validateEveryImageAndEnforceGroupLimit() throws Exception {
        for (String key : List.of("identityImages", "baseImages", "operationImages")) {
            var oversized = application("https://example.com/base.jpg");
            oversized.put(key, java.util.stream.IntStream.range(0, 9).mapToObj(i -> "https://example.com/" + i + ".jpg").toList());
            browser.post("/account/farmer-application", oversized).andExpect(status().isBadRequest());
            var invalid = application("https://example.com/base.jpg");
            invalid.put(key, List.of("https://example.com/valid.jpg", "javascript:alert(1)"));
            browser.post("/account/farmer-application", invalid).andExpect(status().isBadRequest());
            invalid.put(key, Arrays.asList((String) null));
            browser.post("/account/farmer-application", invalid).andExpect(status().isBadRequest());
        }
        var empty = application("https://example.com/old.jpg");
        empty.put("baseImages", List.of());
        browser.post("/account/farmer-application", empty).andExpect(status().isBadRequest());
        assertThat(applications.findTopByUserIdOrderByCreatedAtDesc(ownerId)).isEmpty();
    }

    @Test void rejectImagesOwnedByAnotherUserInEveryGroup() throws Exception {
        Client other = registerClient();
        String otherImage = upload(other, png(20, 20));
        for (String key : List.of("identityImages", "baseImages", "operationImages")) {
            var body = application("https://example.com/base.jpg");
            body.put(key, List.of("https://example.com/valid.jpg", otherImage));
            browser.post("/account/farmer-application", body).andExpect(status().isBadRequest());
        }
        assertThat(applications.findTopByUserIdOrderByCreatedAtDesc(ownerId)).isEmpty();
    }

    @Test void supportEightImagesPerGroupAndFallbackForHistoricalSingleImages() throws Exception {
        var urls = java.util.stream.IntStream.range(0, 8).mapToObj(i -> "https://example.com/" + i + ".jpg").toList();
        var body = application(urls.get(0));
        body.put("identityImages", urls); body.put("baseImages", urls); body.put("operationImages", urls);
        browser.post("/account/farmer-application", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.application.baseImages.length()").value(8))
                .andExpect(jsonPath("$.application.identityImages.length()").value(8))
                .andExpect(jsonPath("$.application.operationImages.length()").value(8));
        jdbc.update("UPDATE farmer_applications SET identity_images='', base_images='', operation_images='' WHERE user_id=?", ownerId);
        browser.getUrl("/api/account/farmer-application").andExpect(status().isOk())
                .andExpect(jsonPath("$.application.baseImages[0]").value(urls.get(0)))
                .andExpect(jsonPath("$.application.identityImages[0]").value(urls.get(0)))
                .andExpect(jsonPath("$.application.operationImages").isEmpty());
    }

    @Test void uploadAndReadRequireLoginAndUploadRequiresCsrf() throws Exception {
        Client guest = new Client();
        guest.upload(png(20, 20)).andExpect(status().isUnauthorized());
        mvc.perform(browser.withCookies(multipart("/api/account/farmer-application/images").file(png(20, 20))))
                .andExpect(status().isForbidden());
        String url = upload(browser, png(20, 20));
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test void anotherMemberCannotReadOrSubmitSomeoneElsesImage() throws Exception {
        String url = upload(browser, png(20, 20));
        Client other = registerClient();
        other.getUrl(url).andExpect(status().isNotFound());
        other.post("/account/farmer-application", application(url)).andExpect(status().isBadRequest());
        browser.getUrl(url).andExpect(status().isOk());
    }

    @Test void administratorCookieCanPreviewApplicantsImage() throws Exception {
        String url = upload(browser, png(20, 20));
        String username = "uploadadmin" + ownerId;
        jdbc.update("INSERT INTO admin_accounts (username, password_hash, display_name, enabled, created_at) VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP)",
                username, passwords.encode(PASSWORD), "图片审核管理员");
        Client administrator = new Client();
        administrator.post("/admin/login", Map.of("username", username, "password", PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk());
        administrator.getUrl(url).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG));
        administrator.upload(png(20, 20)).andExpect(status().isUnauthorized());
    }

    @Test void rejectSpoofedEmptyOversizedAndMissingFiles() throws Exception {
        browser.upload(new MockMultipartFile("file", "fake.jpg", "image/jpeg", "not an image".getBytes()))
                .andExpect(status().isBadRequest());
        browser.upload(new MockMultipartFile("file", "empty.png", "image/png", new byte[0]))
                .andExpect(status().isBadRequest());
        browser.upload(new MockMultipartFile("file", "large.png", "image/png", new byte[5 * 1024 * 1024 + 1]))
                .andExpect(status().isBadRequest());
        browser.write(multipart("/api/account/farmer-application/images"), null).andExpect(status().isBadRequest());
    }

    @Test void resizeLargeImagesAndDoNotUseClientFilename() throws Exception {
        MockMultipartFile file = png(2600, 1300);
        String url = upload(browser, new MockMultipartFile("file", "../../proof.png", "image/png", file.getBytes()));
        assertThat(url).startsWith(FarmerImageStorage.URL_PREFIX + ownerId + "-").endsWith(".jpg").doesNotContain("proof", "..");
        var response = browser.getUrl(url).andExpect(status().isOk()).andReturn();
        var image = ImageIO.read(new ByteArrayInputStream(response.getResponse().getContentAsByteArray()));
        assertThat(image.getWidth()).isEqualTo(2400);
        assertThat(image.getHeight()).isEqualTo(1200);
        browser.getUrl("/api/farmer-images/not-a-generated-file.jpg").andExpect(status().isNotFound());
        var body = application(FarmerImageStorage.URL_PREFIX + ownerId + "-" + UUID.randomUUID() + ".jpg");
        browser.post("/account/farmer-application", body).andExpect(status().isBadRequest());
    }

    @Test void preserveExternalLinksAndRequireBaseImage() throws Exception {
        browser.post("/account/farmer-application", application("")).andExpect(status().isBadRequest());
        browser.post("/account/farmer-application", application("data:image/png;base64,fake")).andExpect(status().isBadRequest());
        browser.post("/account/farmer-application", application("https://example.com/base.jpg"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.application.baseImage").value("https://example.com/base.jpg"));
    }

    @Test void keepFullBaseDetailsWhileSynchronizingShortLegacyFields() throws Exception {
        var body = application("https://example.com/base.jpg");
        body.put("baseName", "禾".repeat(120));
        body.put("baseIntro", "田".repeat(500));
        browser.post("/account/farmer-application", body).andExpect(status().isOk())
                .andExpect(jsonPath("$.application.baseName").value("禾".repeat(120)))
                .andExpect(jsonPath("$.application.baseIntro").value("田".repeat(500)));
    }

    private MockMultipartFile png(int width, int height) throws Exception {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", output);
        return new MockMultipartFile("file", "base.png", "image/png", output.toByteArray());
    }

    private String upload(Client client, MockMultipartFile file) throws Exception {
        var result = client.upload(file).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).path("url").asText();
    }

    private Client administrator() throws Exception {
        String username = "materialadmin" + ownerId;
        jdbc.update("INSERT INTO admin_accounts (username, password_hash, display_name, enabled, created_at) VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP)",
                username, passwords.encode(PASSWORD), "材料审核管理员");
        Client admin = new Client();
        admin.post("/admin/login", Map.of("username", username, "password", PASSWORD, "agreed", true, "remember", false))
                .andExpect(status().isOk());
        return admin;
    }

    private Map<String, Object> application(String image) {
        var body = new LinkedHashMap<String, Object>(Map.of("applicantName", "张小田", "contactPhone", "13800138000", "villageTown", "禾风镇丰收村",
                "baseName", "禾风生态农场", "baseAddress", "丰收村 1 号", "productTypes", "蔬菜、水果", "baseIntro", "顺时种植，供应当季鲜品。",
                "identityImage", "", "baseImage", image, "applicationNote", "申请入驻销售基地农产品。"));
        body.put("agreed", true);
        return body;
    }

    private Client registerClient() throws Exception {
        Client client = new Client();
        String phone = Long.toString(NEXT_PHONE.incrementAndGet());
        client.phone = phone;
        var codeResponse = client.post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER")).andExpect(status().isOk()).andReturn();
        String code = json.readTree(codeResponse.getResponse().getContentAsString()).path("developmentCode").asText();
        var result = client.post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "agreed", true, "code", code))
                .andExpect(status().isOk()).andReturn();
        client.ownerId = json.readTree(result.getResponse().getContentAsString()).path("user").path("id").asLong();
        return client;
    }

    @AfterAll static void cleanup() throws Exception {
        if (Files.exists(IMAGES)) try (var paths = Files.walk(IMAGES)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    /** 保持 Cookie、获取真实 CSRF 令牌，让测试同时经过登录与安全过滤链。 */
    class Client {
        final Map<String, String> cookies = new LinkedHashMap<>();
        String phone;
        Long ownerId;
        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) {
            return cookies.isEmpty() ? request : request.cookie(cookies.entrySet().stream()
                    .map(entry -> new Cookie(entry.getKey(), entry.getValue())).toArray(Cookie[]::new));
        }
        ResultActions getUrl(String url) throws Exception { return mvc.perform(withCookies(get(url))); }
        ResultActions post(String path, Object body) throws Exception { return write(MockMvcRequestBuilders.post("/api" + path), body); }
        ResultActions upload(MockMultipartFile file) throws Exception {
            return write(multipart("/api/account/farmer-application/images").file(file), null);
        }
        ResultActions write(MockHttpServletRequestBuilder request, Object body) throws Exception {
            var csrf = getUrl("/api/auth/csrf").andExpect(status().isOk()).andReturn();
            capture(csrf);
            request.header("X-XSRF-TOKEN", json.readTree(csrf.getResponse().getContentAsString()).path("token").asText());
            if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
            var result = mvc.perform(withCookies(request));
            capture(result.andReturn());
            return result;
        }
        void capture(MvcResult result) {
            for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
                for (HttpCookie cookie : HttpCookie.parse(header)) {
                    if (cookie.getMaxAge() == 0) cookies.remove(cookie.getName());
                    else cookies.put(cookie.getName(), cookie.getValue());
                }
            }
        }
    }
}
