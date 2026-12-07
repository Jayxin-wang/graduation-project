package com.hefengji.address;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.*;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import java.net.HttpCookie;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 地址接口全链路测试，连接独立 H2；不读写真实 MySQL 的收货地址。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AddressIntegrationTest {
    static final AtomicLong NEXT = new AtomicLong(13600000000L);
    static final String PASSWORD = "Address-demo-2026";
    @DynamicPropertySource static void properties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> "jdbc:h2:mem:hefengji_addresses;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE");
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AddressRepository addresses;
    Client browser;
    @BeforeEach void register() throws Exception { browser = new Client(); browser.register(); }

    @Test void newAccountStartsEmpty() throws Exception {
        browser.get("/addresses").andExpect(status().isOk()).andExpect(jsonPath("$.ownerId").value(browser.ownerId))
                .andExpect(jsonPath("$.addresses").isEmpty()).andExpect(jsonPath("$.limit").value(20));
    }
    @Test void createEditAndFreshLoginReadPersistedAddress() throws Exception {
        var input = valid(browser); input.put("recipient", "  小田  ");
        input.put("userId", 1); input.put("role", "ADMIN");
        long id = firstId(browser.post("/addresses", input).andExpect(status().isOk()).andReturn());
        DeliveryAddress stored = addresses.findById(id).orElseThrow();
        assertThat(stored.recipient).isEqualTo("小田"); assertThat(stored.defaultAddress).isTrue();
        input.put("recipient", "新收货人"); input.put("detailAddress", "新田村 8 组 12 号");
        browser.put("/addresses/" + id, input).andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].recipient").value("新收货人"));
        browser.post("/auth/logout", Map.of()).andExpect(status().isOk());
        Client relogin = new Client();
        relogin.post("/auth/login", Map.of("phone", browser.phone, "password", PASSWORD, "method", "PASSWORD", "agreed", true, "remember", false)).andExpect(status().isOk());
        relogin.get("/addresses").andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].detailAddress").value("新田村 8 组 12 号"));
    }
    @Test void defaultSelectionAndDeletionKeepExactlyOneDefault() throws Exception {
        long first = firstId(browser.post("/addresses", valid(browser)).andExpect(status().isOk()).andReturn());
        var other = valid(browser); other.put("recipient", "另一位");
        browser.post("/addresses", other).andExpect(status().isOk());
        long second = addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(browser.ownerId).stream().filter(a -> !a.id.equals(first)).findFirst().orElseThrow().id;
        browser.patch("/addresses/" + second + "/default", owner(browser)).andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].id").value(second));
        assertThat(addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(browser.ownerId).stream().filter(a -> a.defaultAddress).count()).isEqualTo(1);
        browser.delete("/addresses/" + second, owner(browser)).andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].id").value(first)).andExpect(jsonPath("$.addresses[0].defaultAddress").value(true));
        browser.delete("/addresses/" + first, owner(browser)).andExpect(status().isOk()).andExpect(jsonPath("$.addresses").isEmpty());
    }
    @Test void editingDefaultWithoutCheckedFlagDoesNotLoseDefault() throws Exception {
        long first = firstId(browser.post("/addresses", valid(browser)).andExpect(status().isOk()).andReturn());
        browser.post("/addresses", valid(browser)).andExpect(status().isOk());
        browser.put("/addresses/" + first, valid(browser)).andExpect(status().isOk()).andExpect(jsonPath("$.addresses[0].defaultAddress").value(true));
    }
    @Test void anotherAccountCannotListOrChangeOwnersAddress() throws Exception {
        long id = firstId(browser.post("/addresses", valid(browser)).andExpect(status().isOk()).andReturn());
        Client attacker = new Client(); attacker.register();
        attacker.get("/addresses").andExpect(status().isOk()).andExpect(jsonPath("$.addresses").isEmpty());
        attacker.put("/addresses/" + id, valid(attacker)).andExpect(status().isNotFound());
        attacker.patch("/addresses/" + id + "/default", owner(attacker)).andExpect(status().isNotFound());
        attacker.delete("/addresses/" + id, owner(attacker)).andExpect(status().isNotFound());
        assertThat(addresses.findById(id)).isPresent();
    }
    @Test void staleAccountGuardRejectsEveryWrite() throws Exception {
        long id = firstId(browser.post("/addresses", valid(browser)).andExpect(status().isOk()).andReturn());
        var stale = valid(browser); stale.put("expectedUserId", browser.ownerId + 10000);
        browser.post("/addresses", stale).andExpect(status().isConflict());
        browser.put("/addresses/" + id, stale).andExpect(status().isConflict());
        var wrong = Map.of("expectedUserId", browser.ownerId + 10000);
        browser.patch("/addresses/" + id + "/default", wrong).andExpect(status().isConflict());
        browser.delete("/addresses/" + id, wrong).andExpect(status().isConflict());
    }
    @Test void authenticationCsrfAndOrdinaryUserRoleAreRequired() throws Exception {
        mvc.perform(get("/api/addresses")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/addresses").with(user("administrator").roles("ADMIN"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/addresses").cookie(browser.array()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(valid(browser))))
                .andExpect(status().isForbidden());
        assertThat(addresses.countByUser_Id(browser.ownerId)).isZero();
    }
    @Test void validationDoesNotPartiallyPersistInvalidData() throws Exception {
        for (var bad : Map.<String,Object>of("recipient", "  ", "phone", "123", "province", "", "city", "", "district", "  ", "detailAddress", " ", "label", "forged").entrySet()) {
            var input = valid(browser); input.put(bad.getKey(), bad.getValue());
            browser.post("/addresses", input).andExpect(status().isBadRequest());
        }
        var input = valid(browser); input.put("detailAddress", "长".repeat(161));
        browser.post("/addresses", input).andExpect(status().isBadRequest());
        input = valid(browser); input.remove("expectedUserId"); browser.post("/addresses", input).andExpect(status().isBadRequest());
        assertThat(addresses.countByUser_Id(browser.ownerId)).isZero();
    }
    @Test void maximumAddressCountIsEnforced() throws Exception {
        for (int i=0; i<20; i++) browser.post("/addresses", valid(browser)).andExpect(status().isOk());
        browser.post("/addresses", valid(browser)).andExpect(status().isConflict());
        assertThat(addresses.countByUser_Id(browser.ownerId)).isEqualTo(20);
    }
    @Test void concurrentDefaultChangesDoNotCreateTwoDefaults() throws Exception {
        browser.post("/addresses", valid(browser)).andExpect(status().isOk()); browser.post("/addresses", valid(browser)).andExpect(status().isOk());
        var rows = addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(browser.ownerId);
        Client left = browser.copy(), right = browser.copy();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> left.patch("/addresses/" + rows.get(0).id + "/default", owner(browser)).andExpect(status().isOk()));
            var b = pool.submit(() -> right.patch("/addresses/" + rows.get(1).id + "/default", owner(browser)).andExpect(status().isOk()));
            a.get(10, TimeUnit.SECONDS); b.get(10, TimeUnit.SECONDS);
            assertThat(addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(browser.ownerId).stream().filter(item -> item.defaultAddress).count()).isEqualTo(1);
        } finally { pool.shutdownNow(); }
    }
    private Map<String,Object> valid(Client client) {
        var body = new LinkedHashMap<String,Object>();
        body.put("expectedUserId", client.ownerId); body.put("recipient", "小田"); body.put("phone", "13800138000");
        body.put("province", "广东省"); body.put("city", "广州市"); body.put("district", "天河区");
        body.put("detailAddress", "禾风路 8 号 2 栋 301"); body.put("label", "家"); body.put("defaultAddress", false); return body;
    }
    private Map<String,Object> owner(Client client) { return Map.of("expectedUserId", client.ownerId); }
    private long firstId(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsString()).path("addresses").get(0).path("id").asLong(); }
    class Client {
        final Map<String,String> cookies = new LinkedHashMap<>(); Long ownerId; String phone;
        Client copy() { Client copy = new Client(); copy.cookies.putAll(cookies); copy.ownerId = ownerId; return copy; }
        void register() throws Exception {
            phone = Long.toString(NEXT.incrementAndGet());
            var code = post("/auth/codes", Map.of("phone", phone, "purpose", "REGISTER")).andExpect(status().isOk()).andReturn();
            var created = post("/auth/register", Map.of("phone", phone, "password", PASSWORD, "agreed", true,
                    "code", json.readTree(code.getResponse().getContentAsString()).path("developmentCode").asText())).andExpect(status().isOk()).andReturn();
            ownerId = json.readTree(created.getResponse().getContentAsString()).path("user").path("id").asLong();
        }
        Cookie[] array() { return cookies.entrySet().stream().map(e -> new Cookie(e.getKey(), e.getValue())).toArray(Cookie[]::new); }
        MockHttpServletRequestBuilder cookie(MockHttpServletRequestBuilder request) { return cookies.isEmpty() ? request : request.cookie(array()); }
        ResultActions get(String path) throws Exception { return mvc.perform(cookie(MockMvcRequestBuilders.get("/api" + path))); }
        ResultActions post(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.post("/api" + path), body); }
        ResultActions put(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.put("/api" + path), body); }
        ResultActions patch(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.patch("/api" + path), body); }
        ResultActions delete(String path,Object body) throws Exception { return write(MockMvcRequestBuilders.delete("/api" + path), body); }
        ResultActions write(MockHttpServletRequestBuilder request,Object body) throws Exception {
            var csrf = get("/auth/csrf").andExpect(status().isOk()).andReturn(); capture(csrf);
            var result = mvc.perform(cookie(request).header("X-XSRF-TOKEN", json.readTree(csrf.getResponse().getContentAsString()).path("token").asText())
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
