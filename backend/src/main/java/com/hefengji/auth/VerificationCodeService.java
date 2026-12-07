package com.hefengji.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

/**
 * 开发验证码服务：按“用途:手机号”隔离验证码，保存摘要、失效时刻和输错次数。
 * 当前仅保存在本进程内存，重启即失效；未接真实短信，不验证真实手机号所有权。
 * synchronized 使单实例的发送与校验互斥，正式多实例环境应改用共享存储。
 */
@Service
public class VerificationCodeService {
    // 有效期 5 分钟；同一手机号同一用途的再次发送至少间隔 60 秒。
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final Duration COOLDOWN = Duration.ofSeconds(60);
    private record Code(byte[] digest, Instant expiresAt, Instant sentAt, int failures) {}
    private final Map<String, Code> codes = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final RequestLimiter limiter;
    private final boolean developmentCodes;

    public VerificationCodeService(RequestLimiter limiter, @Value("${app.auth.development-codes:false}") boolean developmentCodes) {
        this.limiter = limiter;
        this.developmentCodes = developmentCodes;
    }

    /** 应用冷却与次数限制，生成六位随机码；开发模式才会把明码返回给页面演示。 */
    public synchronized AuthDtos.CodeResponse send(String phone, AuthDtos.Purpose purpose) {
        if (!developmentCodes) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, purpose == AuthDtos.Purpose.BIND_EMAIL ? "邮件服务尚未配置，请联系开发者" : "短信服务尚未配置，请联系开发者");
        }
        Instant now = Instant.now();
        codes.entrySet().removeIf(entry -> entry.getValue().expiresAt().isBefore(now));
        String key = purpose + ":" + phone;
        // 发送冷却独立于验证码存储，成功使用验证码后仍不能绕过发送间隔。
        limiter.check("cooldown:" + key, 1, COOLDOWN);
        limiter.check("send:" + phone, 5, Duration.ofHours(1));
        if (codes.size() >= 10000) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "请稍后重试");
        String value = String.format("%06d", random.nextInt(1000000));
        codes.put(key, new Code(digest(value), now.plus(LIFETIME), now, 0));
        // 仅本地开发模式返回验证码；这里是未来对接短信供应商的位置。
        return new AuthDtos.CodeResponse((purpose == AuthDtos.Purpose.BIND_EMAIL ? "本地开发验证码已生成，未发送邮件" : "本地开发验证码已生成，未发送短信"), 60, 300, value);
    }

    /** 校验用途、手机号、有效期及摘要；成功一次即删除，输错五次后作废。 */
    public synchronized void verify(String phone, AuthDtos.Purpose purpose, String submitted) {
        String key = purpose + ":" + phone;
        Code code = codes.get(key);
        if (code == null || !code.expiresAt().isAfter(Instant.now())) {
            codes.remove(key);
            throw new ApiException(HttpStatus.BAD_REQUEST, "验证码不存在或已过期，请重新获取");
        }
        if (submitted == null || !MessageDigest.isEqual(code.digest(), digest(submitted))) {
            if (code.failures() >= 4) codes.remove(key);
            else codes.put(key, new Code(code.digest(), code.expiresAt(), code.sentAt(), code.failures() + 1));
            throw new ApiException(HttpStatus.BAD_REQUEST, "验证码不正确");
        }
        codes.remove(key); // 验证成功后立即作废，防止重复使用。
    }

    /** 内存中保存摘要，使用 SHA-256 处理传入验证码。 */
    private byte[] digest(String value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)); }
        catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
}
