package com.hefengji.auth;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 每次请求根据 Cookie 到数据库确认身份，修改前端存储不能伪造登录。 */
public class SessionAuthenticationFilter extends OncePerRequestFilter {
    private final SessionService sessions;
    public SessionAuthenticationFilter(SessionService sessions) { this.sessions = sessions; }

    /** 在匿名身份判断前恢复用户；有有效凭证则把用户写入本次请求的安全上下文。 */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        sessions.findUser(request).ifPresent(user -> {
            var authorities = new ArrayList<SimpleGrantedAuthority>();
            authorities.add(new SimpleGrantedAuthority("ROLE_USER"));
            if ("FARMER".equals(user.role()) && "APPROVED".equals(user.farmerStatus())) {
                authorities.add(new SimpleGrantedAuthority("ROLE_FARMER"));
            }
            var authentication = UsernamePasswordAuthenticationToken.authenticated(user, null,
                    authorities);
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
        });
        // 无论有无有效凭证都继续过滤链，具体接口是否允许游客由 SecurityConfig 决定。
        chain.doFilter(request, response);
    }
}
