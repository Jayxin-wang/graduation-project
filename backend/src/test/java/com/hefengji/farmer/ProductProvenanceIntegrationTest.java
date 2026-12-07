package com.hefengji.farmer;

import com.fasterxml.jackson.databind.*;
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
import java.io.ByteArrayOutputStream;
import java.net.HttpCookie;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 真正经过登录、CSRF、图片解码和数据库保存；测试库及文件目录与用户运行数据隔离。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_provenance;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductProvenanceIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13580000000L);
    static final String PASSWORD = "Product-images-2026";
    static final Path DIRECTORY = Path.of("target", "provenance-tests-" + UUID.randomUUID()).toAbsolutePath().normalize();
    @DynamicPropertySource static void storage(DynamicPropertyRegistry properties) { properties.add("app.product.image-directory", DIRECTORY::toString); }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    Client farmer, admin;

    @BeforeEach void prepare() throws Exception {
        String username = "traceadmin" + NEXT.incrementAndGet();
        jdbc.update("INSERT INTO admin_accounts(username,password_hash,display_name,enabled,created_at) VALUES (?,?,?,?,?)",
                username, passwords.encode(PASSWORD), "图片测试管理员", true, java.sql.Timestamp.from(Instant.now()));
        admin = new Client();
        admin.post("/admin/login", Map.of("username", username, "password", PASSWORD, "agreed", true, "remember", false)).andExpect(status().isOk());
        farmer = register();
        // 这里仅准备认证农户测试数据，入驻申请流程已有独立集成测试。
        jdbc.update("UPDATE users SET role='FARMER', farmer_status='APPROVED' WHERE id=?", farmer.id);
    }


    @Test void legacyProductsAndUnknownBooleansRemainCompatible() throws Exception {
        var plain = body(farmer.post("/farmer/products", input(List.of(upload(farmer)))).andExpect(status().isOk()));
        assertThat(plain.path("provenance").isNull()).isTrue();
        var request = traced(); trace(request).remove("farmyardManure"); trace(request).remove("greenhouse"); trace(request).remove("photos");
        var result = body(farmer.post("/farmer/products", request).andExpect(status().isOk()));
        assertThat(result.path("provenance").path("farmyardManure").isNull()).isTrue();
        assertThat(result.path("provenance").path("greenhouse").isNull()).isTrue();
        assertThat(result.path("provenance").path("photos").isEmpty()).isTrue();
        farmer.get("/farmer/products").andExpect(status().isOk()).andExpect(jsonPath("$.supportsProvenance").value(true));
    }
    @Test void roundTripKeepsDatesCaptionsAndSeparatePhotoGallery() throws Exception {
        var request = traced(); String first = upload(farmer), second = upload(farmer);
        trace(request).put("photos", List.of(Map.of("url", first, "caption", "  清晨采摘  "), Map.of("url", second, "caption", "基地实拍")));
        String id = create(request);
        var stored = json.readTree(jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id));
        assertThat(stored.path("villageTown").asText()).isEqualTo("青禾镇丰收村");
        assertThat(stored.path("sowingDate").asText()).isEqualTo("2026-03-01");
        assertThat(stored.path("farmyardManure").asBoolean()).isTrue(); assertThat(stored.path("greenhouse").asBoolean()).isFalse();
        assertThat(stored.path("photos").get(0).path("caption").asText()).isEqualTo("清晨采摘");
        assertThat(stored.path("photos").get(1).path("url").asText()).isEqualTo(second);
        var reloaded = find(body(farmer.get("/farmer/products").andExpect(status().isOk())).path("items"), id);
        assertThat(reloaded.path("provenance")).isEqualTo(stored);
        assertThat(reloaded.path("images").size()).isEqualTo(1); assertThat(reloaded.path("image").asText()).isNotEqualTo(first);
    }
    @Test void pendingRejectedAndEditedProvenanceNeverLeaksIntoPublicCatalog() throws Exception {
        var request = traced(); String id = create(request); assertThat(publicItem(id).isMissingNode()).isTrue();
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isConflict());
        admin.patch("/admin/products/" + id + "/approval", Map.of("published", true)).andExpect(status().isOk()).andExpect(jsonPath("$.provenance.baseName").value("青禾家庭农场"));
        assertThat(publicItem(id).isMissingNode()).isTrue();
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
        assertThat(publicItem(id).path("provenance").path("baseName").asText()).isEqualTo("青禾家庭农场");
        trace(request).put("baseName", "新基地");
        farmer.put("/farmer/products/" + id, request).andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("PENDING")).andExpect(jsonPath("$.published").value(false));
        assertThat(publicItem(id).isMissingNode()).isTrue();
        admin.patch("/admin/products/" + id + "/approval", Map.of("published", false, "note", "核实基地资料")).andExpect(status().isOk());
        assertThat(publicItem(id).isMissingNode()).isTrue();
        farmer.put("/farmer/products/" + id, request).andExpect(status().isOk()).andExpect(jsonPath("$.reviewNote").value(""));
        approveAndPublish(id); assertThat(publicItem(id).path("provenance").path("baseName").asText()).isEqualTo("新基地");
    }
    @Test void onlyTheOwningFarmerCanSave() throws Exception {
        var request = traced(); String id = create(request); Client other = otherFarmer();
        var forged = input(List.of(upload(other))); forged.put("provenance", trace(request));
        other.put("/farmer/products/" + id, forged).andExpect(status().isNotFound());
        new Client().post("/farmer/products", request).andExpect(status().isUnauthorized());
        register().post("/farmer/products", request).andExpect(status().isForbidden());
        assertThat(json.readTree(jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id)).path("baseName").asText()).isEqualTo("青禾家庭农场");
    }
    @Test void rejectsForeignPrivateMissingExternalAndDuplicatePhotos() throws Exception {
        var request = traced();
        for (String url : List.of(upload(otherFarmer()), "https://example.com/f.jpg", "/api/farmer-images/" + farmer.id + "-" + UUID.randomUUID() + ".jpg", "/api/product-images/" + farmer.id + "-" + UUID.randomUUID() + ".jpg")) {
            trace(request).put("photos", List.of(Map.of("url", url))); farmer.post("/farmer/products", request).andExpect(status().isBadRequest());
        }
        String own = upload(farmer); trace(request).put("photos", List.of(Map.of("url", own), Map.of("url", own)));
        farmer.post("/farmer/products", request).andExpect(status().isBadRequest());
    }
    @Test void validatesNestedFieldsDatesAndLimits() throws Exception {
        var request = traced(); var p = trace(request);
        p.put("villageTown", "   "); invalid(request); p.put("villageTown", "青禾镇");
        p.put("growingMethod", "INVALID"); invalid(request); p.put("growingMethod", "GREENHOUSE"); invalid(request); p.put("growingMethod", "OPEN_FIELD");
        p.put("expectedMarketDate", "2026-02-01"); invalid(request); p.put("expectedMarketDate", "2026-09-01");
        p.put("sowingDate", "2026-02-30"); invalid(request); p.put("sowingDate", "2026-03-01");
        p.put("productionDescription", "a".repeat(2001)); invalid(request); p.put("productionDescription", "实际生产过程");
        p.put("photos", Collections.nCopies(9, Map.of("url", "https://example.com/a.jpg"))); invalid(request);
        p.put("photos", List.of(Map.of("url", upload(farmer), "caption", "a".repeat(121)))); invalid(request);
    }
    @Test void failedUpdateDoesNotChangeExistingDataOrApproval() throws Exception {
        var request = traced(); String id = create(request); approveAndPublish(id);
        String previous = jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id);
        trace(request).put("photos", List.of(Map.of("url", "/api/farmer-images/private.jpg")));
        farmer.put("/farmer/products/" + id, request).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id)).isEqualTo(previous);
        assertThat(publicItem(id).path("approvalStatus").asText()).isEqualTo("APPROVED");
    }
    @Test void explicitNullRemovesProvenanceWithoutDeletingTheProduct() throws Exception {
        var request = traced(); String id = create(request); request.put("provenance", null);
        farmer.put("/farmer/products/" + id, request).andExpect(status().isOk()).andExpect(jsonPath("$.provenance").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_products WHERE id=? AND provenance IS NULL", Integer.class, id)).isEqualTo(1);
    }
    void invalid(Map<String,Object> request) throws Exception { farmer.post("/farmer/products", request).andExpect(status().isBadRequest()); }
    String create(Map<String,Object> request) throws Exception { return body(farmer.post("/farmer/products", request).andExpect(status().isOk())).path("id").asText(); }
    Client otherFarmer() throws Exception { Client c = register(); jdbc.update("UPDATE users SET role='FARMER',farmer_status='APPROVED' WHERE id=?", c.id); return c; }
    void approveAndPublish(String id) throws Exception {
        admin.patch("/admin/products/" + id + "/approval", Map.of("published", true)).andExpect(status().isOk());
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
    }
    JsonNode publicItem(String id) throws Exception { return find(body(new Client().get("/catalog").andExpect(status().isOk())).path("products"), id); }
    JsonNode find(JsonNode values, String id) { for (var value : values) if (value.path("id").asText().equals(id)) return value; return com.fasterxml.jackson.databind.node.MissingNode.getInstance(); }
    @SuppressWarnings("unchecked") Map<String,Object> trace(Map<String,Object> request) { return (Map<String,Object>) request.get("provenance"); }
    Map<String,Object> traced() throws Exception {
        var request = input(List.of(upload(farmer))); var p = new LinkedHashMap<String,Object>();
        p.put("villageTown", "  青禾镇丰收村  "); p.put("baseName", "青禾家庭农场"); p.put("growingMethod", "OPEN_FIELD");
        p.put("farmyardManure", true); p.put("greenhouse", false); p.put("fertilizerNotes", "腐熟农家肥");
        p.put("sowingDate", "2026-03-01"); p.put("expectedMarketDate", "2026-09-01"); p.put("harvestCycle", "成熟后 1—2 天内采摘");
        p.put("productionDescription", "人工管护，按成熟度分次采摘。"); p.put("photos", List.of()); request.put("provenance", p); return request;
    }
    Map<String, Object> input(List<String> images) {
        var result = new LinkedHashMap<String, Object>(Map.of("name", "图片测试商品", "category", "蔬菜", "origin", "禾风镇", "description", "新鲜采摘", "price", 12.5, "unit", "/ 500g", "badge", "现采", "stock", 20));
        if (images != null) result.put("images", images);
        return result;
    }
    MockMultipartFile png() throws Exception {
        var output = new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB), "png", output);
        return new MockMultipartFile("file", "../../商品.png", "image/png", output.toByteArray());
    }
    String upload(Client client) throws Exception { return body(client.upload(png()).andExpect(status().isOk())).path("url").asText(); }
    JsonNode body(ResultActions result) throws Exception { return json.readTree(result.andReturn().getResponse().getContentAsString()); }
    Client register() throws Exception {
        Client c = new Client(); String phone = Long.toString(NEXT.incrementAndGet());
        String code = body(c.post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER")).andExpect(status().isOk())).path("developmentCode").asText();
        c.id = body(c.post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "code", code, "agreed", true)).andExpect(status().isOk())).path("user").path("id").asLong();
        return c;
    }
    @AfterAll static void cleanup() throws Exception {
        if (Files.exists(DIRECTORY)) try (var paths = Files.walk(DIRECTORY)) {
            for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) if (p.toAbsolutePath().normalize().startsWith(DIRECTORY)) Files.deleteIfExists(p);
        }
    }
    class Client {
        Long id; final Map<String,String> jar = new LinkedHashMap<>();
        MockHttpServletRequestBuilder cookies(MockHttpServletRequestBuilder request) { return jar.isEmpty() ? request : request.cookie(jar.entrySet().stream().map(e -> new Cookie(e.getKey(),e.getValue())).toArray(Cookie[]::new)); }
        ResultActions get(String p) throws Exception { return mvc.perform(cookies(MockMvcRequestBuilders.get("/api" + p))); }
        ResultActions post(String p,Object b) throws Exception { return write(MockMvcRequestBuilders.post("/api" + p),b); }
        ResultActions put(String p,Object b) throws Exception { return write(MockMvcRequestBuilders.put("/api" + p),b); }
        ResultActions patch(String p,Object b) throws Exception { return write(MockMvcRequestBuilders.patch("/api" + p),b); }
        ResultActions upload(MockMultipartFile file) throws Exception { return write(multipart("/api/farmer/products/images").file(file),null); }
        ResultActions write(MockHttpServletRequestBuilder request,Object data) throws Exception {
            var csrf = get("/auth/csrf").andExpect(status().isOk()).andReturn(); capture(csrf);
            request.header("X-XSRF-TOKEN",json.readTree(csrf.getResponse().getContentAsString()).path("token").asText());
            if(data!=null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data));
            var result = mvc.perform(cookies(request)); capture(result.andReturn()); return result;
        }
        void capture(MvcResult result) { for(String header: result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) for(HttpCookie cookie:HttpCookie.parse(header)) { if(cookie.getMaxAge()==0)jar.remove(cookie.getName());else jar.put(cookie.getName(),cookie.getValue()); } }
    }
}
