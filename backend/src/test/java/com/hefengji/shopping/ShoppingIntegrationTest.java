package com.hefengji.shopping;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hefengji.catalog.CatalogDtos;
import com.hefengji.catalog.CatalogService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.math.BigDecimal;
import java.net.HttpCookie;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 验证收藏和购物袋按普通用户隔离，并验证勾选状态能持久化。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:hefengji_shopping;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShoppingIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CatalogService catalog;

    static final AtomicLong NEXT_PHONE = new AtomicLong(13900000000L);
    static final String PASSWORD = "Farm-pass-2026";
    String productId;

    @BeforeEach
    void prepareProduct() {
        var product = catalog.save(null, new CatalogDtos.ProductInput(
                "测试苹果", "水果", "测试产地", "用于收藏和购物袋隔离测试",
                new BigDecimal("12.50"), "500g", "测试", "https://example.com/apple.jpg", 1, true));
        productId = product.id();
    }

    @Test
    void favoritesAndCartAreSeparatedByUserAndKeepSelection() throws Exception {
        Client first = new Client();
        long firstId = first.register(nextPhone(), PASSWORD);
        first.put("/shopping/favorites", Map.of(
                "expectedUserId", firstId,
                "items", List.of(Map.of("productId", productId, "quantity", 1, "selected", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.favoriteIds[0]").value(productId));
        first.put("/shopping/cart", Map.of(
                "expectedUserId", firstId,
                "items", List.of(Map.of("productId", productId, "quantity", 2, "selected", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items['" + productId + "'].quantity").value(2))
                .andExpect(jsonPath("$.items['" + productId + "'].selected").value(false));

        Client second = new Client();
        long secondId = second.register(nextPhone(), PASSWORD);
        second.get("/shopping/favorites").andExpect(status().isOk()).andExpect(jsonPath("$.favoriteIds").isEmpty());
        second.get("/shopping/cart").andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());

        first.get("/shopping/favorites").andExpect(status().isOk()).andExpect(jsonPath("$.ownerId").value(firstId));
        first.get("/shopping/cart").andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(firstId))
                .andExpect(jsonPath("$.items['" + productId + "'].quantity").value(2))
                .andExpect(jsonPath("$.items['" + productId + "'].selected").value(false));
        assertThat(secondId).isNotEqualTo(firstId);
    }

    @Test
    void oldSnapshotsCannotRestoreRemovedItemsOrOverwriteNewFavorites() throws Exception {
        Client buyer = new Client();
        long id = buyer.register(nextPhone(), PASSWORD);
        var item = Map.of("productId", productId, "quantity", 1, "selected", true);
        var add = Map.of("expectedUserId", id, "items", List.of(item), "expectedFavorites", List.of());
        buyer.put("/shopping/favorites", add).andExpect(status().isOk());
        buyer.put("/shopping/favorites", Map.of("expectedUserId", id, "items", List.of(), "expectedFavorites", List.of()))
                .andExpect(status().isConflict());
        buyer.get("/shopping/favorites").andExpect(jsonPath("$.favoriteIds[0]").value(productId));
        buyer.put("/shopping/cart", Map.of("expectedUserId", id, "items", List.of(item), "expectedCart", Map.of()))
                .andExpect(status().isOk());
        var before = Map.of(productId, Map.of("quantity", 1, "selected", true));
        buyer.put("/shopping/cart", Map.of("expectedUserId", id, "items", List.of(Map.of("productId", productId,
                "quantity", 2, "selected", false)), "expectedCart", before)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items['" + productId + "'].selected").value(false));
        buyer.put("/shopping/cart", Map.of("expectedUserId", id, "items", List.of(item), "expectedCart", before))
                .andExpect(status().isConflict());
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['" + productId + "'].quantity").value(2));
    }

    @Test
    void unavailableItemsStaySavedButDoNotBlockOtherPurchasesOrFavorites() throws Exception {
        Client buyer = new Client();
        long id = buyer.register(nextPhone(), PASSWORD);
        String hidden = productId;
        var old = Map.of("productId", hidden, "quantity", 2, "selected", true);
        var initial = Map.of("expectedUserId", id, "items", List.of(old));
        buyer.put("/shopping/cart", initial).andExpect(status().isOk());
        buyer.put("/shopping/favorites", initial).andExpect(status().isOk());
        catalog.publish(hidden, false);
        prepareProduct();
        var active = Map.of("productId", productId, "quantity", 1, "selected", true);
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['" + hidden + "'].selected").value(false));
        buyer.put("/shopping/cart", Map.of("expectedUserId", id, "items", List.of(
                Map.of("productId", hidden, "quantity", 2, "selected", false), active),
                "expectedCart", Map.of(hidden, Map.of("quantity", 2, "selected", false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items['" + productId + "'].selected").value(true));
        buyer.put("/shopping/favorites", Map.of("expectedUserId", id, "items", List.of(old, active), "expectedFavorites", List.of(hidden)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.favoriteIds.length()").value(2));
        buyer.post("/orders", Map.of("expectedUserId", id, "recipient", "测试用户", "phone", "13800000000", "address", "测试省测试市测试路1号",
                "items", List.of(Map.of("productId", productId, "quantity", 1)))).andExpect(status().isOk());
        buyer.get("/shopping/cart").andExpect(jsonPath("$.items['" + hidden + "'].quantity").value(2));
        buyer.put("/shopping/cart", Map.of("expectedUserId", id, "items", List.of())).andExpect(status().isOk());
        buyer.put("/shopping/cart", initial).andExpect(status().isBadRequest());
        buyer.put("/shopping/favorites", Map.of("expectedUserId", id, "items", List.of())).andExpect(status().isOk());
        buyer.put("/shopping/favorites", initial).andExpect(status().isBadRequest());
    }

    @Test
    void anonymousCannotReadOrWriteShoppingData() throws Exception {
        mvc.perform(MockMvcRequestBuilders.get("/api/shopping/favorites")).andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.get("/api/shopping/cart")).andExpect(status().isUnauthorized());
        mvc.perform(MockMvcRequestBuilders.put("/api/shopping/cart").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("expectedUserId", 1, "items", List.of()))))
                .andExpect(status().isForbidden());
    }

    private String nextPhone() { return Long.toString(NEXT_PHONE.incrementAndGet()); }

    class Client {
        final Map<String, String> cookies = new LinkedHashMap<>();

        MockHttpServletRequestBuilder withCookies(MockHttpServletRequestBuilder request) {
            if (cookies.isEmpty()) return request;
            return request.cookie(cookies.entrySet().stream()
                    .map(entry -> new jakarta.servlet.http.Cookie(entry.getKey(), entry.getValue()))
                    .toArray(jakarta.servlet.http.Cookie[]::new));
        }

        ResultActions get(String path) throws Exception {
            return mvc.perform(withCookies(MockMvcRequestBuilders.get("/api" + path)));
        }

        ResultActions post(String path, Object body) throws Exception {
            return write(MockMvcRequestBuilders.post("/api" + path), body);
        }

        ResultActions put(String path, Object body) throws Exception {
            return write(MockMvcRequestBuilders.put("/api" + path), body);
        }

        ResultActions write(MockHttpServletRequestBuilder request, Object body) throws Exception {
            MvcResult csrf = mvc.perform(withCookies(MockMvcRequestBuilders.get("/api/auth/csrf")))
                    .andExpect(status().isOk()).andReturn();
            capture(csrf);
            String token = json.readTree(csrf.getResponse().getContentAsString()).path("token").asText();
            ResultActions result = mvc.perform(withCookies(request)
                    .header("X-XSRF-TOKEN", token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(body)));
            capture(result.andReturn());
            return result;
        }

        long register(String phone, String password) throws Exception {
            MvcResult codeResult = post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER"))
                    .andExpect(status().isOk()).andReturn();
            String code = json.readTree(codeResult.getResponse().getContentAsString())
                    .path("developmentCode").asText();
            MvcResult result = post("/auth/register", Map.of(
                    "phone", phone, "password", password, "code", code, "agreed", true))
                    .andExpect(status().isOk()).andReturn();
            return json.readTree(result.getResponse().getContentAsString()).path("user").path("id").asLong();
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
