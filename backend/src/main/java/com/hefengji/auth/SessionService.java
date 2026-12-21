package com.hefengji.auth;

import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.WebUtils;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

/** 数据库保存登录状态，浏览器只收到 HttpOnly Cookie，不用 localStorage 保存身份。 */
@Service
public class SessionService {
    public static final String COOKIE_NAME = "HFJ_SESSION";
    private final LoginSessionRepository sessions;
    private final boolean secureCookie;
    private final SecureRandom random = new SecureRandom();

    public SessionService(LoginSessionRepository sessions, @Value("${app.auth.cookie-secure:false}") boolean secureCookie) {
        this.sessions = sessions;
        this.secureCookie = secureCookie;
    }

    /** 生成 32 字节随机凭证；默认有效 30 分钟，“记住我”有效 7 天。 */
    @Transactional
    public void create(Account account, boolean remember, HttpServletRequest request, HttpServletResponse response) {
        revoke(request); // 每次登录都替换凭证，旧凭证不能继续使用。
        Duration lifetime = remember ? Duration.ofDays(7) : Duration.ofMinutes(30);
        String token = issue(account, lifetime, "");
        ResponseCookie.ResponseCookieBuilder cookie = cookie(token);
        if (remember) cookie.maxAge(lifetime); // 未勾选时使用浏览器会话 Cookie。
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.build().toString());
    }

    /** 读取 Cookie → 验证格式 → 计算摘要查询数据库 → 确认未过期 → 返回公开资料。 */
    @Transactional(readOnly = true)
    public Optional<AuthDtos.UserView> findUser(HttpServletRequest request) {
        String token = token(request);
        if (token == null) return Optional.empty();
        return find(hash(token));
    }

    // 共用过期清理、改密和注销撤销逻辑。分开摘要域，Web Cookie 和小程序凭证不能互用。
    private static final String MINI = "mini:";

    @Transactional
    public String createMini(Account account) {
        return createMini(account, true);
    }

    /** 小程序“记住我”对应七天凭证；未勾选时使用较短的会话有效期。 */
    @Transactional
    public String createMini(Account account, boolean remember) {
        return issue(account, remember ? Duration.ofDays(7) : Duration.ofMinutes(30), MINI);
    }

    private String issue(Account account, Duration lifetime, String domain) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LoginSession session = new LoginSession();
        session.tokenHash = hash(domain + token);
        session.account = account;
        session.expiresAt = Instant.now().plus(lifetime);
        sessions.save(session);
        return token;
    }

    private Optional<AuthDtos.UserView> find(String digest) {
        return sessions.findById(digest).filter(session -> session.expiresAt.isAfter(Instant.now()))
                .map(session -> AuthDtos.UserView.of(session.account));
    }

    private Optional<String> miniDigest(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.matches("(?i)Bearer [A-Za-z0-9_-]{43}")) return Optional.empty();
        return Optional.of(hash(MINI + header.substring(7)));
    }

    @Transactional(readOnly = true)
    public Optional<AuthDtos.UserView> findMiniUser(HttpServletRequest request) {
        return miniDigest(request).flatMap(this::find).filter(user ->
                "USER".equals(user.role()) || "FARMER".equals(user.role()));
    }

    @Transactional
    public void logoutMini(HttpServletRequest request) {
        miniDigest(request).ifPresent(sessions::deleteById);
    }

    /** 同时删除服务端记录和浏览器 Cookie，复制出来的旧凭证也无法继续使用。 */
    @Transactional
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        revoke(request);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("").maxAge(Duration.ZERO).build().toString());
    }

    /** 撤销当前请求携带的凭证；用于重复登录和主动退出。 */
    private void revoke(HttpServletRequest request) {
        String token = token(request);
        if (token != null) sessions.deleteById(hash(token));
    }

    /** 仅接受符合既定长度与字符集的 Cookie，格式异常视为未登录。 */
    private String token(HttpServletRequest request) {
        Cookie cookie = WebUtils.getCookie(request, COOKIE_NAME);
        return cookie != null && cookie.getValue().matches("[A-Za-z0-9_-]{43}") ? cookie.getValue() : null;
    }

    /** HttpOnly 防止脚本读取登录凭证，SameSite=Lax 限制部分跨站携带；正式 HTTPS 应启用 Secure。 */
    private ResponseCookie.ResponseCookieBuilder cookie(String value) {
        return ResponseCookie.from(COOKIE_NAME, value).httpOnly(true).secure(secureCookie).sameSite("Lax").path("/");
    }

    /** 单向 SHA-256 摘要用于凭证查找；它与账号密码使用的 BCrypt 是两套用途。 */
    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }

    /** 每小时清理一次过期凭证；身份查询本身也检查过期，不依赖清理时机。 */
    @Scheduled(fixedDelay = 3600000)
    @Transactional
    public void cleanExpiredSessions() { sessions.deleteByExpiresAtBefore(Instant.now()); }
}
