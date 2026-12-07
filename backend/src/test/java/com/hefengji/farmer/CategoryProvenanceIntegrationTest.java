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
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_category_provenance;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CategoryProvenanceIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13590000000L);
    static final String PASSWORD = "Product-images-2026";
    static final Path DIRECTORY = Path.of("target", "category-provenance-tests-" + UUID.randomUUID()).toAbsolutePath().normalize();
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


    /** 九个分类逐一经过真实保存、重新加载、审核、上架和公开目录，使用独立 H2。 */
    @Test void allNineCategoriesRoundTripAndAreVisibleOnlyAfterApprovalAndPublication() throws Exception {
        List<Fixture> fixtures = List.of(
            new Fixture("蔬菜", "VEGETABLE", Map.of("variety", "粉果番茄", "harvestingMethod", "人工采收")),
            new Fixture("水果", "FRUIT", Map.of("variety", "红富士", "maturityDescription", "按实际成熟度分次采摘", "pickingMethod", "人工采摘")),
            new Fixture("粮油", "GRAIN", Map.of("variety", "水稻", "processingMethod", "碾米", "processingDate", "2026-10-01")),
            new Fixture("菌菇", "MUSHROOM", Map.of("cultivationMethod", "BAG", "substrate", "木屑培养基", "inoculationDate", "2026-03-01", "firstHarvestDate", "2026-04-01")),
            new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "EGGS", "rearingMethod", "FREE_RANGE", "eggCollectionDate", "2026-11-01")),
            new Fixture("川海生鲜", "AQUATIC", Map.of("subtype", "FARMED", "waterArea", "青禾养殖塘", "waterType", "FRESHWATER", "farmingMethod", "池塘养殖")),
            new Fixture("乳制鲜品", "DAIRY", Map.of("milkAnimal", "COW", "milkSource", "青禾牧场", "milkingDate", "2026-11-01", "processingDate", "2026-11-02")),
            new Fixture("清野芳集", "BOTANICAL", Map.of("subtype", "HONEY", "nectarSource", "槐花", "apiaryEnvironment", "林地蜂场")),
            new Fixture("礼盒", "GIFT", Map.of("contents", "苹果、香菇", "sourceDescription", "分别来自两处基地", "packingDate", "2026-11-01"))
        );
        String gallery = upload(farmer), fieldPhoto = upload(farmer);
        for (Fixture fixture : fixtures) {
            var request = request(fixture, gallery); trace(request).put("photos", List.of(Map.of("url", fieldPhoto, "caption", "生产实拍")));
            String id = create(request); assertThat(publicItem(id).isMissingNode()).isTrue();
            var stored = json.readTree(jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id));
            assertThat(stored.path("profileType").asText()).isEqualTo(fixture.profile());
            assertThat(stored.path("details")).isEqualTo(json.valueToTree(fixture.details()));
            var reloaded = find(body(farmer.get("/farmer/products?size=50").andExpect(status().isOk())).path("items"), id);
            assertThat(reloaded.path("provenance")).isEqualTo(stored);
            admin.patch("/admin/products/" + id + "/approval", Map.of("published", true)).andExpect(status().isOk()).andExpect(jsonPath("$.provenance.profileType").value(fixture.profile()));
            assertThat(publicItem(id).isMissingNode()).isTrue();
            farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
            assertThat(publicItem(id).path("provenance")).isEqualTo(stored);
            assertThat(publicItem(id).path("images").size()).isEqualTo(1);
        }
        farmer.get("/farmer/products").andExpect(status().isOk()).andExpect(jsonPath("$.provenanceVersion").value(2));
    }
    @Test void supportsEveryBotanicalSubtypeAndAquaticAndMeatVariants() throws Exception {
        var variants = List.of(
            new Fixture("清野芳集", "BOTANICAL", Map.of("subtype", "TEA", "teaVariety", "龙井", "pickingDate", "2026-04-01")),
            new Fixture("清野芳集", "BOTANICAL", Map.of("subtype", "FLOWER_TEA", "flowerMaterials", "菊花", "pickingDate", "2026-09-01")),
            new Fixture("清野芳集", "BOTANICAL", Map.of("subtype", "HONEY", "nectarSource", "槐花", "collectionDate", "2026-05-01")),
            new Fixture("清野芳集", "BOTANICAL", Map.of("subtype", "BEE_PRODUCT", "beeMaterials", "蜂蜡", "collectionDate", "2026-05-01")),
            new Fixture("川海生鲜", "AQUATIC", Map.of("subtype", "WILD_CAUGHT", "catchMethod", "网捕", "harvestDate", "2026-11-01")),
            new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "POULTRY", "productionDate", "2026-11-01")),
            new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "LIVESTOCK", "productionDate", "2026-11-01")),
            new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "OTHER", "productionDate", "2026-11-01"))
        );
        String image = upload(farmer);
        for (var fixture : variants) {
            var result = body(farmer.post("/farmer/products", request(fixture, image)).andExpect(status().isOk()));
            assertThat(result.path("provenance").path("details")).isEqualTo(json.valueToTree(fixture.details()));
            assertThat(result.path("provenance").path("farmyardManure").isNull()).isTrue();
        }
    }
    @Test void rejectsForgedProfilesUnknownKeysInvalidSubtypesAndHiddenFields() throws Exception {
        String image = upload(farmer);
        invalid(request(new Fixture("蔬菜", "DAIRY", Map.of()), image));
        invalid(request(new Fixture("乳制鲜品", "DAIRY", Map.of("unknownKey", "任意内容")), image));
        invalid(request(new Fixture("清野芳集", "BOTANICAL", Map.of()), image));
        invalid(request(new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "TEA")), image));
        invalid(request(new Fixture("川海生鲜", "AQUATIC", Map.of("subtype", "WILD_CAUGHT", "feedDescription", "不应出现的养殖饵料")), image));
        invalid(request(new Fixture("清野芳集", "BOTANICAL", Map.of("subtype", "HONEY", "teaVariety", "不能混入的茶叶品种")), image));
        invalid(request(new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "EGGS", "productionDate", "2026-11-01")), image));
        invalid(request(new Fixture("菌菇", "MUSHROOM", Map.of("cultivationMethod", "INVALID")), image));
        invalid(request(new Fixture("水果", "FRUIT", Map.of("variety", "a".repeat(81))), image));
        invalid(request(new Fixture("礼盒", "GIFT", Map.of("contents", "a".repeat(501))), image));
    }
    @Test void validatesCategoryDatesAndLeavesApprovedDataUntouchedAfterFailure() throws Exception {
        String image = upload(farmer);
        for (String date : List.of("2026-02-30", "2026/11/01", "yesterday"))
            invalid(request(new Fixture("礼盒", "GIFT", Map.of("packingDate", date)), image));
        invalid(request(new Fixture("菌菇", "MUSHROOM", Map.of("inoculationDate", "2026-04-01", "firstHarvestDate", "2026-03-01")), image));
        var request = request(new Fixture("乳制鲜品", "DAIRY", Map.of("milkingDate", "2026-11-01", "processingDate", "2026-11-02")), image);
        String id = create(request); approveAndPublish(id);
        String before = jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id);
        trace(request).put("details", Map.of("milkingDate", "2026-11-02", "processingDate", "2026-11-01"));
        farmer.put("/farmer/products/" + id, request).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id)).isEqualTo(before);
        assertThat(publicItem(id).path("approvalStatus").asText()).isEqualTo("APPROVED");
    }
    @Test void categoryChangeRequiresNewReviewAndDoesNotKeepInactivePlantingFields() throws Exception {
        String image = upload(farmer);
        var request = request(new Fixture("蔬菜", "VEGETABLE", Map.of("variety", "番茄")), image);
        trace(request).put("growingMethod", "OPEN_FIELD"); trace(request).put("farmyardManure", true);
        String id = create(request); approveAndPublish(id);
        request.put("category", "乳制鲜品"); trace(request).put("profileType", "DAIRY"); trace(request).put("details", Map.of("milkSource", "禾风牧场"));
        farmer.put("/farmer/products/" + id, request).andExpect(status().isOk()).andExpect(jsonPath("$.approvalStatus").value("PENDING"))
            .andExpect(jsonPath("$.provenance.profileType").value("DAIRY")).andExpect(jsonPath("$.provenance.farmyardManure").doesNotExist());
        assertThat(publicItem(id).isMissingNode()).isTrue();
        var saved = json.readTree(jdbc.queryForObject("SELECT provenance FROM shop_products WHERE id=?", String.class, id));
        assertThat(saved.path("growingMethod").asText()).isEmpty(); assertThat(saved.path("details").has("variety")).isFalse();
        assertThat(saved.path("legacyPlanting").isNull()).isTrue();
    }
    @Test void oldNonPlantingJsonCanBeReadAndMigratesToExplicitHistoricalInformation() throws Exception {
        String image = upload(farmer);
        var request = request(new Fixture("禽蛋鲜肉", "LIVESTOCK", Map.of("subtype", "EGGS")), image);
        String id = create(request); var old = new LinkedHashMap<>(trace(request));
        old.remove("profileType"); old.remove("details"); old.put("growingMethod", "NOT_APPLICABLE"); old.put("harvestCycle", "原来填写的出栏说明");
        jdbc.update("UPDATE shop_products SET provenance=? WHERE id=?", json.writeValueAsString(old), id);
        var loaded = find(body(farmer.get("/farmer/products").andExpect(status().isOk())).path("items"), id);
        assertThat(loaded.path("provenance").path("harvestCycle").asText()).isEqualTo("原来填写的出栏说明");
        request.put("provenance", old);
        var result = body(farmer.put("/farmer/products/" + id, request).andExpect(status().isOk()));
        assertThat(result.path("provenance").path("profileType").asText()).isEqualTo("LIVESTOCK");
        assertThat(result.path("provenance").path("legacyPlanting").path("harvestCycle").asText()).isEqualTo("原来填写的出栏说明");
        assertThat(result.path("provenance").path("harvestCycle").asText()).isEmpty();
        var updated = new LinkedHashMap<String,Object>(json.convertValue(result.path("provenance"), Map.class));
        updated.put("details", Map.of("subtype", "EGGS")); request.put("provenance", updated);
        farmer.put("/farmer/products/" + id, request).andExpect(status().isOk()).andExpect(jsonPath("$.provenance.legacyPlanting.harvestCycle").value("原来填写的出栏说明"));
    }
    record Fixture(String category, String profile, Map<String,String> details) {}
    Map<String,Object> request(Fixture fixture, String image) {
        var request = input(List.of(image)); request.put("category", fixture.category());
        var trace = new LinkedHashMap<String,Object>(); trace.put("villageTown", "青禾镇"); trace.put("baseName", "禾风基地");
        trace.put("profileType", fixture.profile()); trace.put("details", fixture.details()); trace.put("photos", List.of());
        trace.put("productionDescription", "农户如实填写的生产说明"); request.put("provenance", trace); return request;
    }
    String create(Map<String,Object> request) throws Exception { return body(farmer.post("/farmer/products", request).andExpect(status().isOk())).path("id").asText(); }
    void invalid(Map<String,Object> request) throws Exception { farmer.post("/farmer/products", request).andExpect(status().isBadRequest()); }
    void approveAndPublish(String id) throws Exception { admin.patch("/admin/products/" + id + "/approval", Map.of("published", true)).andExpect(status().isOk()); farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk()); }
    @SuppressWarnings("unchecked") Map<String,Object> trace(Map<String,Object> request) { return (Map<String,Object>) request.get("provenance"); }
    JsonNode publicItem(String id) throws Exception { return find(body(new Client().get("/catalog").andExpect(status().isOk())).path("products"), id); }
    JsonNode find(JsonNode array, String id) { for (var item : array) if (item.path("id").asText().equals(id)) return item; return com.fasterxml.jackson.databind.node.MissingNode.getInstance(); }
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
