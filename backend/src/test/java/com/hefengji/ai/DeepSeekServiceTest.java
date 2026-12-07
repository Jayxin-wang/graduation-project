package com.hefengji.ai;

import com.hefengji.auth.ApiException;
import com.hefengji.auth.RequestLimiter;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

class DeepSeekServiceTest {
    private AiCatalogService catalog(boolean requested) {
        AiCatalogService catalog = mock(AiCatalogService.class);
        when(catalog.prepare(any(),isNull())).thenReturn(new AiCatalogService.Context(List.of(),List.of(),0,requested,"真实商品上下文"));
        return catalog;
    }
    @Test void missingKeyKeepsSetupHintForGeneralQuestions() {
        var service = new DeepSeekService(catalog(false),new RequestLimiter(),"https://api.deepseek.com",true,"","deepseek-flash");
        var response = service.chat(new AiDtos.ChatRequest("你好",null,null),"127.0.0.1");
        assertFalse(response.configured()); assertTrue(response.message().contains("DEEPSEEK_API_KEY"));
    }
    @Test void missingKeyReturnsHonestEmptySearchInsteadOfInventingProducts() {
        var service = new DeepSeekService(catalog(true),new RequestLimiter(),"https://api.deepseek.com",false,"","deepseek-flash");
        var response = service.chat(new AiDtos.ChatRequest("推荐水果",null,null),"127.0.0.1");
        assertFalse(response.configured()); assertTrue(response.recommendationRequested());
        assertTrue(response.message().contains("没有找到")); assertTrue(response.recommendations().isEmpty());
    }
    @Test void limitsAnonymousChatRequestsByIp() {
        var service = new DeepSeekService(catalog(false),new RequestLimiter(),"https://api.deepseek.com",false,"","deepseek-flash");
        var request = new AiDtos.ChatRequest("你好",null,null);
        for (int i=0;i<20;i++) service.chat(request,"127.0.0.2");
        assertThrows(ApiException.class,()->service.chat(request,"127.0.0.2"));
    }
    @Test void cloudRequestUsesRetrievedFactsAndNeverAcceptsInventedCardMetadata() throws Exception {
        var requestBody = new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] reply="{\"choices\":[{\"message\":{\"content\":\"可以查看推荐卡片。\"}}],\"recommendations\":[{\"id\":\"invented-product\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type","application/json");
            exchange.sendResponseHeaders(200,reply.length); exchange.getResponseBody().write(reply); exchange.close();
        });
        server.start();
        try {
            var service=new DeepSeekService(catalog(true),new RequestLimiter(),"http://127.0.0.1:"+server.getAddress().getPort(),true,"test-key","test-model");
            var response=service.chat(new AiDtos.ChatRequest("推荐水果",null,null),"127.0.0.3");
            assertTrue(response.configured()); assertTrue(response.recommendations().isEmpty());
            assertTrue(requestBody.get().contains("真实商品上下文"));
            assertFalse(requestBody.get().contains("test-key"));
        } finally { server.stop(0); }
    }
}
