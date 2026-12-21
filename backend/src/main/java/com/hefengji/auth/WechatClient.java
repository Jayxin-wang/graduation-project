package com.hefengji.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import java.io.IOException;
import java.net.http.*;
import java.time.Duration;

/** 服务端使用一次性 code 换取当前小程序下的微信身份。请求地址及响应含敏感数据，均不写日志。 */
@Component
public class WechatClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final String appId;
    private final String secret;
    private final ObjectMapper json;

    public WechatClient(@Value("${app.wechat.app-id:}") String appId,
                        @Value("${app.wechat.app-secret:}") String secret, ObjectMapper json) {
        this.appId = appId.trim();
        this.secret = secret.trim();
        this.json = json;
    }

    boolean enabled() { return !appId.isBlank() && !secret.isBlank(); }
    String appId() { return appId; }

    String exchange(String code) {
        if (!enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "微信快捷登录尚未配置，请使用禾风集账号登录");
        var uri = UriComponentsBuilder.fromUriString("https://api.weixin.qq.com/sns/jscode2session")
                .queryParam("appid", "{id}").queryParam("secret", "{secret}")
                .queryParam("js_code", "{code}").queryParam("grant_type", "authorization_code")
                .encode().buildAndExpand(appId, secret, code).toUri();
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(6)).GET().build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) throw unavailable();
            return parse(response.body());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException error) {
            throw unavailable();
        }
    }

    String parse(byte[] body) throws IOException {
        var result = json.readTree(body);
        int error = result.path("errcode").asInt(0);
        if (error == 40029 || error == 40163) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "微信登录凭证已失效，请重新点击微信登录");
        }
        if (error == 45011) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "微信登录过于频繁，请稍后再试");
        if (error != 0 || !result.path("openid").isTextual() || result.path("openid").asText().isBlank()) {
            throw unavailable();
        }
        return result.path("openid").asText();
    }

    private ApiException unavailable() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "微信身份校验失败，请稍后重试或使用禾风集账号登录");
    }
}
