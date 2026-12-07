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
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_product_images;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FarmerProductImageIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13570000000L);
    static final String PASSWORD = "Product-images-2026";
    static final Path DIRECTORY = Path.of("target", "product-image-tests-" + UUID.randomUUID()).toAbsolutePath().normalize();
    @DynamicPropertySource static void storage(DynamicPropertyRegistry properties) { properties.add("app.product.image-directory", DIRECTORY::toString); }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    Client farmer, admin;

    @BeforeEach void prepare() throws Exception {
        String username = "imagesadmin" + NEXT.incrementAndGet();
        jdbc.update("INSERT INTO admin_accounts(username,password_hash,display_name,enabled,created_at) VALUES (?,?,?,?,?)",
                username, passwords.encode(PASSWORD), "图片测试管理员", true, java.sql.Timestamp.from(Instant.now()));
        admin = new Client();
        admin.post("/admin/login", Map.of("username", username, "password", PASSWORD, "agreed", true, "remember", false)).andExpect(status().isOk());
        farmer = register();
        // 这里仅准备认证农户测试数据，入驻申请流程已有独立集成测试。
        jdbc.update("UPDATE users SET role='FARMER', farmer_status='APPROVED' WHERE id=?", farmer.id);
    }

    @Test void uploadRequiresFarmerAndCsrfAndNormalizesPublicProductImage() throws Exception {
        Client guest = new Client(), regular = register();
        guest.upload(png()).andExpect(status().isUnauthorized());
        regular.upload(png()).andExpect(status().isForbidden());
        // 管理员 Cookie 不用于农户接口认证。
        admin.upload(png()).andExpect(status().isUnauthorized());
        mvc.perform(farmer.cookies(multipart("/api/farmer/products/images").file(png()))).andExpect(status().isForbidden());
        String url = upload(farmer);
        assertThat(url).startsWith("/api/product-images/" + farmer.id + "-").endsWith(".jpg");
        byte[] bytes = mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(header().string("X-Content-Type-Options", "nosniff")).andReturn().getResponse().getContentAsByteArray();
        assertThat(ImageIO.read(new java.io.ByteArrayInputStream(bytes))).isNotNull();
        jdbc.update("UPDATE users SET role='USER',farmer_status='REVOKED' WHERE id=?", farmer.id);
        farmer.upload(png()).andExpect(status().isForbidden());
    }

    @Test void adminCanUploadProductAndProvenanceImagesWithoutSharingFarmerImageNamespace() throws Exception {
        Client guest = new Client();
        Client regular = register();
        guest.uploadAdmin(png()).andExpect(status().isUnauthorized());
        regular.uploadAdmin(png()).andExpect(status().isForbidden());
        farmer.uploadAdmin(png()).andExpect(status().isForbidden());

        String image = body(admin.uploadAdmin(png()).andExpect(status().isOk())).path("url").asText();
        assertThat(image).startsWith("/api/product-images/admin-").endsWith(".jpg");
        mvc.perform(get(image)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_JPEG));

        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("villageTown", "禾风镇丰收村");
        provenance.put("baseName", "禾风家庭农场");
        provenance.put("growingMethod", "OPEN_FIELD");
        provenance.put("farmyardManure", true);
        provenance.put("greenhouse", false);
        provenance.put("harvestCycle", "成熟后及时采摘");
        provenance.put("productionDescription", "当天采收并完成分拣");
        provenance.put("photos", List.of(Map.of("url", image, "caption", "田间实拍")));
        provenance.put("profileType", "VEGETABLE");
        provenance.put("details", Map.of("variety", "粉果番茄"));

        Map<String, Object> product = new LinkedHashMap<>();
        product.put("name", "管理员溯源商品");
        product.put("category", "蔬菜");
        product.put("origin", "四川省禾风镇");
        product.put("description", "本地文件上传与溯源集成测试");
        product.put("price", 12.50);
        product.put("unit", "/ 500g");
        product.put("badge", "测试");
        product.put("image", image);
        product.put("images", List.of(image));
        product.put("stock", 30);
        product.put("featured", 8);
        product.put("published", false);
        product.put("provenance", provenance);

        String id = body(admin.post("/admin/products", product).andExpect(status().isOk())
                .andExpect(jsonPath("$.images[0]").value(image))
                .andExpect(jsonPath("$.image").value(image))
                .andExpect(jsonPath("$.stock").value(30))
                .andExpect(jsonPath("$.provenance.villageTown").value("禾风镇丰收村"))
                .andExpect(jsonPath("$.provenance.photos[0].url").value(image))).path("id").asText();

        admin.put("/admin/products/" + id, product).andExpect(status().isOk())
                .andExpect(jsonPath("$.provenance.profileType").value("VEGETABLE"));
        farmer.post("/farmer/products", input(List.of(image))).andExpect(status().isBadRequest());

        String farmerImage = upload(farmer);
        product.put("image", farmerImage);
        product.put("images", List.of(farmerImage));
        admin.post("/admin/products", product).andExpect(status().isBadRequest());
    }

    @Test void invalidFilesAndForgedPathsCannotBeSavedOrRead() throws Exception {
        farmer.upload(new MockMultipartFile("file", "empty.png", "image/png", new byte[0])).andExpect(status().isBadRequest());
        farmer.upload(new MockMultipartFile("file", "fake.png", "image/png", "<svg onload='alert(1)'/>".getBytes())).andExpect(status().isBadRequest());
        farmer.upload(new MockMultipartFile("file", "large.png", "image/png", new byte[5 * 1024 * 1024 + 1])).andExpect(status().isBadRequest());
        farmer.write(multipart("/api/farmer/products/images"), null).andExpect(status().isBadRequest());
        mvc.perform(get("/api/product-images/not-a-generated-file.jpg")).andExpect(status().isNotFound());
        String absent = "/api/product-images/" + farmer.id + "-" + UUID.randomUUID() + ".jpg";
        farmer.post("/farmer/products", input(List.of(absent))).andExpect(status().isBadRequest());
        String privateProof = "/api/farmer-images/" + farmer.id + "-" + UUID.randomUUID() + ".jpg";
        farmer.post("/farmer/products", input(List.of(privateProof))).andExpect(status().isBadRequest());
    }

    @Test void eightImagesPersistInOrderWithFirstCoverAndSurviveReloadAndApproval() throws Exception {
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < 8; i++) urls.add(upload(farmer));
        JsonNode created = body(farmer.post("/farmer/products", input(urls)).andExpect(status().isOk())
                .andExpect(jsonPath("$.image").value(urls.get(0))).andExpect(jsonPath("$.images.length()").value(8))
                .andExpect(jsonPath("$.approvalStatus").value("PENDING")).andExpect(jsonPath("$.published").value(false)));
        String id = created.path("id").asText();
        assertThat(jdbc.queryForObject("SELECT images FROM shop_products WHERE id=?", String.class, id)).isEqualTo(String.join("\n", urls));
        JsonNode list = body(farmer.get("/farmer/products").andExpect(status().isOk()).andExpect(jsonPath("$.maxProductImages").value(8)));
        assertThat(json.convertValue(list.path("items").get(0).path("images"), List.class)).containsExactlyElementsOf(urls);
        admin.patch("/admin/products/" + id + "/approval", Map.of("published", true)).andExpect(status().isOk());
        farmer.patch("/farmer/products/" + id + "/publication", Map.of("published", true)).andExpect(status().isOk());
        JsonNode catalog = body(new Client().get("/catalog").andExpect(status().isOk()));
        JsonNode item = null;
        for (JsonNode product : catalog.path("products")) if (id.equals(product.path("id").asText())) item = product;
        assertThat(item).isNotNull();
        assertThat(item.path("image").asText()).isEqualTo(urls.get(0));
        assertThat(item.path("images").size()).isEqualTo(8);
    }

    @Test void adminProductListReturnsAllFarmerImagesForReview() throws Exception {
        List<String> urls = List.of(upload(farmer), upload(farmer), upload(farmer));
        String id = body(farmer.post("/farmer/products", input(urls)).andExpect(status().isOk())).path("id").asText();

        JsonNode result = body(admin.get("/admin/products?source=FARMER&keyword=图片测试商品").andExpect(status().isOk()));
        JsonNode item = null;
        for (JsonNode product : result.path("items")) {
            if (id.equals(product.path("id").asText())) {
                item = product;
                break;
            }
        }
        assertThat(item).isNotNull();
        assertThat(item.path("image").asText()).isEqualTo(urls.get(0));
        assertThat(json.convertValue(item.path("images"), List.class)).containsExactlyElementsOf(urls);
    }

    @Test void emptyNineDuplicateOrForeignImagesRejectWithoutCreatingProduct() throws Exception {
        List<String> urls = new ArrayList<>(); for (int i = 0; i < 9; i++) urls.add(upload(farmer));
        Long before = jdbc.queryForObject("SELECT COUNT(*) FROM shop_products WHERE owner_id=?", Long.class, farmer.id);
        farmer.post("/farmer/products", input(List.of())).andExpect(status().isBadRequest());
        farmer.post("/farmer/products", input(urls)).andExpect(status().isBadRequest());
        farmer.post("/farmer/products", input(List.of(urls.get(0), urls.get(0)))).andExpect(status().isBadRequest());
        farmer.post("/farmer/products", input(List.of(" "))).andExpect(status().isBadRequest());
        Client other = register(); jdbc.update("UPDATE users SET role='FARMER',farmer_status='APPROVED' WHERE id=?", other.id);
        farmer.post("/farmer/products", input(List.of(upload(other)))).andExpect(status().isBadRequest());
        farmer.post("/farmer/products", input(List.of("https://example.com/new-remote.jpg"))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shop_products WHERE owner_id=?", Long.class, farmer.id)).isEqualTo(before);
    }

    @Test void editRemovesImagesChangesCoverAndResubmitsWithoutAffectingOtherFarmers() throws Exception {
        List<String> original = List.of(upload(farmer), upload(farmer), upload(farmer));
        String id = body(farmer.post("/farmer/products", input(original)).andExpect(status().isOk())).path("id").asText();
        admin.patch("/admin/products/" + id + "/approval", Map.of("published", false, "note", "补充实拍")).andExpect(status().isOk());
        List<String> next = List.of(original.get(1), upload(farmer));
        farmer.put("/farmer/products/" + id, input(next)).andExpect(status().isOk()).andExpect(jsonPath("$.image").value(next.get(0)))
                .andExpect(jsonPath("$.images.length()").value(2)).andExpect(jsonPath("$.reviewNote").value(""))
                .andExpect(jsonPath("$.approvalStatus").value("PENDING")).andExpect(jsonPath("$.published").value(false));
        assertThat(jdbc.queryForObject("SELECT images FROM shop_products WHERE id=?", String.class, id)).isEqualTo(String.join("\n", next));
        Client other = register(); jdbc.update("UPDATE users SET role='FARMER',farmer_status='APPROVED' WHERE id=?", other.id);
        other.put("/farmer/products/" + id, input(List.of(upload(other)))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT images FROM shop_products WHERE id=?", String.class, id)).isEqualTo(String.join("\n", next));
    }

    @Test void legacySingleImageCanRemainButNewArrayCannotAddRemoteUrls() throws Exception {
        var legacy = input(null); legacy.remove("images"); legacy.put("image", "https://example.com/old.jpg");
        String id = body(farmer.post("/farmer/products", legacy).andExpect(status().isOk())).path("id").asText();
        // 模拟升级前没有多图字段内容的商品，读取时仍按单图回显。
        jdbc.update("UPDATE shop_products SET images='' WHERE id=?", id);
        farmer.get("/farmer/products").andExpect(status().isOk()).andExpect(jsonPath("$.items[0].images[0]").value("https://example.com/old.jpg"));
        farmer.put("/farmer/products/" + id, input(List.of("https://example.com/old.jpg", upload(farmer)))).andExpect(status().isOk());
        farmer.put("/farmer/products/" + id, input(List.of("https://example.com/another.jpg"))).andExpect(status().isBadRequest());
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
        ResultActions uploadAdmin(MockMultipartFile file) throws Exception { return write(multipart("/api/admin/products/images").file(file),null); }
        ResultActions write(MockHttpServletRequestBuilder request,Object data) throws Exception {
            var csrf = get("/auth/csrf").andExpect(status().isOk()).andReturn(); capture(csrf);
            request.header("X-XSRF-TOKEN",json.readTree(csrf.getResponse().getContentAsString()).path("token").asText());
            if(data!=null) request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data));
            var result = mvc.perform(cookies(request)); capture(result.andReturn()); return result;
        }
        void capture(MvcResult result) { for(String header: result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) for(HttpCookie cookie:HttpCookie.parse(header)) { if(cookie.getMaxAge()==0)jar.remove(cookie.getName());else jar.put(cookie.getName(),cookie.getValue()); } }
    }
}
