package com.hefengji.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hefengji.auth.ApiException;
import com.hefengji.auth.AuthDtos;
import com.hefengji.auth.AccountRepository;
import com.hefengji.auth.SessionService;
import com.hefengji.catalog.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** 查询真实关系表，但只在独立H2内存库中运行，不修改开发MySQL。 */
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:hefengji_ai;MODE=MySQL;DB_CLOSE_DELAY=-1", "app.ai.deepseek.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AiCatalogIntegrationTest {
    @Autowired AiCatalogService service;
    @Autowired AccountRepository accounts;
    @Autowired SessionService sessions;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @BeforeEach void prepare() {
        for(String column:List.of("order_item_id BIGINT","product_rating DECIMAL(2,1)","logistics_rating DECIMAL(2,1)","service_rating DECIMAL(2,1)","overall_rating DECIMAL(3,2)","images TEXT"))
            jdbc.execute("ALTER TABLE product_comments ADD COLUMN IF NOT EXISTS "+column);
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_review_order_item ON product_comments(order_item_id)");
        jdbc.update("UPDATE shop_products SET published=false");
    }
    @Test void combinesCategoryOriginAndBudgetWithoutLeakingHiddenProducts() {
        var wanted=product("测试苹果","水果","四川 · 成都","28",true,"APPROVED");
        product("昂贵苹果","水果","四川 · 成都","80",true,"APPROVED");
        product("浙江苹果","水果","浙江 · 安吉","20",true,"APPROVED");
        product("未审核苹果","水果","四川 · 成都","20",true,"PENDING");
        product("已下架苹果","水果","四川 · 成都","20",false,"APPROVED");
        var result=service.prepare(request("给我推荐50元以内的四川水果"),null);
        assertThat(result.cards()).extracting(AiDtos.Recommendation::id).containsExactly(wanted.id());
        assertThat(result.count()).isEqualTo(1);
        assertThat(result.publicFacts()).doesNotContain("未审核苹果","已下架苹果","浙江苹果","昂贵苹果");
    }
    @Test void rangeAndOrderingAreAppliedInDatabase() {
        var cheap=product("苹果","水果","四川","20",true,"APPROVED");
        var costly=product("苹果","水果","四川","40",true,"APPROVED");
        product("苹果","水果","四川","10",true,"APPROVED");
        var result=service.prepare(request("推荐20到50元的水果，价格从高到低"),null);
        assertThat(result.cards()).extracting(AiDtos.Recommendation::id).containsExactly(costly.id(),cheap.id());
    }
    @Test void impossibleOriginDoesNotSilentlyRecommendOtherOrigins() {
        product("苹果","水果","浙江 · 安吉","20",true,"APPROVED");
        assertThat(service.prepare(request("推荐四川水果"),null).cards()).isEmpty();
    }
    @Test void explicitKeywordIsEscapedRatherThanInterpretedAsSqlPattern() {
        product("苹果","水果","四川","20",true,"APPROVED");
        var filter=new AiDtos.SearchFilters("","",null,null,null,false,null,"featured","%' OR 1=1 --");
        assertThat(service.prepare(new AiDtos.ChatRequest("筛选商品",null,null,filter),null).cards()).isEmpty();
    }
    @Test void detailQuestionsStayOnCurrentProductAndIncludeCategoryProvenance() {
        var dairy=product("牧场奶酪","乳制鲜品","内蒙古","32",true,"APPROVED");
        dairy.setProvenance(new ProductProvenance("禾风镇","牧场基地","",null,null,"",null,"",null,"传统制作",List.of(),"DAIRY",Map.of("storageMethod","2-6℃冷藏"),null));
        products.saveAndFlush(dairy);
        var result=service.prepare(new AiDtos.ChatRequest("这个应该怎样保存？",null,dairy.id()),null);
        assertThat(result.requested()).isFalse(); assertThat(result.cards()).isEmpty();
        assertThat(result.publicFacts()).contains("牧场奶酪","冷藏","储存").doesNotContain("使用农家肥");
    }
    @Test void similarProductsUseCurrentCategoryAndExcludeCurrentProduct() {
        var first=product("第一款苹果","水果","四川","20",true,"APPROVED");
        var other=product("另一款梨","水果","安徽","25",true,"APPROVED");
        product("茶叶","清野芳集","浙江","20",true,"APPROVED");
        assertThat(service.prepare(new AiDtos.ChatRequest("推荐几款同类商品",null,first.id()),null).cards())
                .extracting(AiDtos.Recommendation::id).containsExactly(other.id());
    }
    @Test void detailRejectsHiddenProductInsteadOfUsingAnotherProduct() {
        var hidden=product("隐藏商品","蔬菜","四川","20",false,"APPROVED");
        assertThatThrownBy(()->service.prepare(new AiDtos.ChatRequest("介绍一下",null,hidden.id()),null)).isInstanceOf(ApiException.class);
    }
    @Test void minRatingUsesRealPurchaseReviewsAndExcludesUnratedProducts() {
        var good=product("高分苹果","水果","四川","20",true,"APPROVED");
        var lower=product("普通苹果","水果","四川","20",true,"APPROVED");
        product("暂无评价苹果","水果","四川","20",true,"APPROVED");
        review(good.id(),4.5,91001); review(lower.id(),3.0,91002);
        var filter=new AiDtos.SearchFilters("水果","",null,null,null,false,new BigDecimal("4"),"rating","");
        var result=service.prepare(new AiDtos.ChatRequest("推荐水果",null,null,filter),null);
        assertThat(result.cards()).extracting(AiDtos.Recommendation::id).containsExactly(good.id());
        assertThat(result.cards().get(0).rating()).isEqualByComparingTo("4.5");
    }
    @Test void favoritesAreScopedToAuthenticatedUserAndAnonymousAccessIsRejected() {
        var first=product("苹果","水果","四川","20",true,"APPROVED");
        var other=product("梨","水果","安徽","20",true,"APPROVED");
        user(80001,"13900008001"); user(80002,"13900008002");
        jdbc.update("INSERT INTO user_favorites(user_id,product_id,created_at) VALUES(?,?,?)",80001,first.id(),Instant.now());
        jdbc.update("INSERT INTO user_favorites(user_id,product_id,created_at) VALUES(?,?,?)",80002,other.id(),Instant.now());
        var filter=new AiDtos.SearchFilters("","",null,null,null,true,null,"featured","");
        var request=new AiDtos.ChatRequest("推荐我的收藏",null,null,filter);
        assertThatThrownBy(()->service.prepare(request,null)).isInstanceOf(ApiException.class);
        assertThat(service.prepare(request,view(80001L)).cards()).extracting(AiDtos.Recommendation::id).containsExactly(first.id());
        assertThat(service.prepare(request,view(80002L)).cards()).extracting(AiDtos.Recommendation::id).containsExactly(other.id());
    }
    @Test void miniChatUsesTheSameCatalogAndAuthenticatedFavorites() throws Exception {
        var apple=product("苹果","水果","四川","20",true,"APPROVED");
        product("梨","水果","安徽","18",true,"APPROVED");
        String path="/api/ai/mini-chat";
        mvc.perform(post(path).contentType("application/json").content("{\"message\":\"推荐四川水果\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recommendations[0].id").value(apple.id()))
                .andExpect(jsonPath("$.configured").value(false));
        String body="{\"message\":\"推荐商品\",\"filters\":{\"favoritesOnly\":true}}";
        mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        user(80003,"13900008003");
        jdbc.update("INSERT INTO user_favorites(user_id,product_id,created_at) VALUES(?,?,?)",80003,apple.id(),Instant.now());
        String token=sessions.createMini(accounts.findById(80003L).orElseThrow());
        mvc.perform(post(path).header("Authorization","Bearer "+token).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matchCount").value(1))
                .andExpect(jsonPath("$.recommendations[0].id").value(apple.id()));
        mvc.perform(post(path).contentType("application/json").content("{\"message\":\"推荐\",\"filters\":{\"minRating\":6}}"))
                .andExpect(status().isBadRequest());
    }
    @Test void endpointSupportsAnonymousSearchAndEnforcesCsrfAndValidation() throws Exception {
        var p=product("苹果","水果","四川","20",true,"APPROVED");
        mvc.perform(post("/api/ai/chat").with(csrf()).contentType("application/json").content("{\"message\":\"推荐四川水果\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.recommendations[0].id").value(p.id())).andExpect(jsonPath("$.configured").value(false));
        mvc.perform(post("/api/ai/chat").contentType("application/json").content("{\"message\":\"你好\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/ai/chat").with(csrf()).contentType("application/json").content("{\"message\":\"筛选\",\"filters\":{\"minRating\":6}}"))
                .andExpect(status().isBadRequest());
    }
    private AiDtos.ChatRequest request(String message) { return new AiDtos.ChatRequest(message,null,null); }
    private ShopProduct product(String name,String category,String origin,String price,boolean published,String approval) {
        var p=new ShopProduct(); p.initializeFarmer("ai-"+UUID.randomUUID(),Instant.now());
        p.updateFarmer(name,category,origin,"商品公开简介",new BigDecimal(price),"/ 500g","","https://example.com/product.jpg",10,Instant.now());
        p.setPublished(published); p.setApprovalStatus(approval); return products.saveAndFlush(p);
    }
    private void review(String id,double score,long itemId) {
        jdbc.update("INSERT INTO product_comments(product_id,buyer_id,product_name,buyer_nickname,content,reply,created_at,order_item_id,overall_rating,images) VALUES(?,1,'商品','秘密昵称','很好吃','',?,?,?,'')",id,Instant.now(),itemId,score);
    }
    private void user(long id,String phone) {
        jdbc.update("INSERT INTO users(id,phone,password_hash,nickname,gender,region,signature,agreement_version,created_at,role,farmer_status,farmer_name,farmer_contact,farmer_intro) VALUES(?,?,'hash','测试用户','secret','','','test',?,'USER','NONE','','','')",id,phone,Instant.now());
    }
    private AuthDtos.UserView view(Long id) { return new AuthDtos.UserView(id,"13900000000","用户","","secret",null,"","","",null,"USER","NONE","","",""); }
}
