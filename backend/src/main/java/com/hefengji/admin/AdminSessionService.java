package com.hefengji.admin;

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

/** 管理员凭证生命周期：每次从数据库确认 enabled 和有效期，不信任浏览器角色标记。 */
@Service
public class AdminSessionService {
    public static final String COOKIE_NAME = "HFJ_ADMIN_SESSION";
    private final AdminSessionRepository sessions;
    private final boolean secure;
    private final SecureRandom random = new SecureRandom();
    public AdminSessionService(AdminSessionRepository sessions, @Value("${app.auth.cookie-secure:false}") boolean secure) {
        this.sessions = sessions;
        this.secure = secure;
    }
    @Transactional
    public void create(AdminAccount account, boolean remember, HttpServletRequest request, HttpServletResponse response) {
        revoke(request);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Duration lifetime = remember ? Duration.ofDays(7) : Duration.ofMinutes(30);
        AdminSession session = new AdminSession();
        session.tokenHash = hash(token);
        session.admin = account;
        session.expiresAt = Instant.now().plus(lifetime);
        sessions.save(session);
        var cookie = cookie(token);
        if (remember) cookie.maxAge(lifetime);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.build().toString());
    }
    @Transactional(readOnly = true)
    public Optional<AdminDtos.AdminView> findAdmin(HttpServletRequest request) {
        String token = token(request);
        if (token == null) return Optional.empty();
        return sessions.findById(hash(token))
                .filter(session -> session.expiresAt.isAfter(Instant.now()) && session.admin.enabled)
                .map(session -> AdminDtos.AdminView.of(session.admin));
    }
    @Transactional
    public void logout(HttpServletRequest request, HttpServletResponse response) {
        revoke(request);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("").maxAge(Duration.ZERO).build().toString());
    }
    private void revoke(HttpServletRequest request) {
        String token = token(request);
        if (token != null) sessions.deleteById(hash(token));
    }
    private String token(HttpServletRequest request) {
        Cookie value = WebUtils.getCookie(request, COOKIE_NAME);
        return value != null && value.getValue().matches("[A-Za-z0-9_-]{43}") ? value.getValue() : null;
    }
    private ResponseCookie.ResponseCookieBuilder cookie(String token) {
        return ResponseCookie.from(COOKIE_NAME, token).httpOnly(true).secure(secure).sameSite("Lax").path("/");
    }
    private String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
    @Scheduled(fixedDelay = 3600000) @Transactional
    public void cleanExpiredSessions() { sessions.deleteByExpiresAtBefore(Instant.now()); }
}

