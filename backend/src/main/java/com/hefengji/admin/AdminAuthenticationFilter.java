package com.hefengji.admin;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;

/** 管理员接口及受保护的农户申请图片解析管理员 Cookie；普通用户不能获得 ROLE_ADMIN。 */
public class AdminAuthenticationFilter extends OncePerRequestFilter {
    private final AdminSessionService sessions;
    public AdminAuthenticationFilter(AdminSessionService sessions) { this.sessions = sessions; }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        return !path.startsWith(context + "/api/admin/") && !path.startsWith(context + "/api/farmer-images/");
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // 同一浏览器若同时携带旧用户 Cookie，优先保留普通用户身份。
        // 这样旧的双 Cookie 状态不能绕过“管理员登录与普通登录互斥”的规则。
        var current = SecurityContextHolder.getContext().getAuthentication();
        if (current == null || !current.isAuthenticated()) {
            sessions.findAdmin(request).ifPresent(admin -> {
                var auth = UsernamePasswordAuthenticationToken.authenticated(admin, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(auth);
                SecurityContextHolder.setContext(context);
            });
        }
        chain.doFilter(request, response);
    }
}

