package com.hefengji.auth;

import org.springframework.context.annotation.*;
import com.hefengji.admin.AdminAuthenticationFilter;
import com.hefengji.admin.AdminSessionService;
import org.springframework.http.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.*;

/**
 * 安全规则集中配置：密码摘要、CSRF、公开接口、受保护接口和错误响应。
 * 自定义登录记录存于 MySQL；STATELESS 表示不使用 Servlet HttpSession 保存身份，
 * 不能据此把本项目称为 JWT 或完全无服务端状态的认证。
 */
@Configuration
public class SecurityConfig {
    // BCrypt 成本因子为 12；摘要自带随机盐，同一密码每次编码结果也可不同。
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }

    /** CSRF Cookie 可由脚本读取，但登录 Cookie 仍为 HttpOnly；两者作用不同。 */
    @Bean CookieCsrfTokenRepository csrfTokenRepository() {
        var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.sameSite("Lax").path("/"));
        return repository;
    }

    /** 声明哪些 URL 可匿名请求，其余 /api 需要认证；未匹配路径默认拒绝。 */
    @Bean SecurityFilterChain securityFilterChain(HttpSecurity http, SessionService sessions,
                                                 CookieCsrfTokenRepository csrf, AdminSessionService adminSessions) throws Exception {
        // 前端先请求 /api/auth/csrf，再把返回的令牌作为 X-XSRF-TOKEN 请求头提交。
        var requestHandler = new CsrfTokenRequestAttributeHandler();
        http.csrf(config -> config.csrfTokenRepository(csrf).csrfTokenRequestHandler(requestHandler))
            .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(config -> config.disable())
            .formLogin(config -> config.disable())
            .httpBasic(config -> config.disable())
            .logout(config -> config.disable())
            .authorizeHttpRequests(config -> config
                .requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/api/health", "/api/catalog", "/api/avatars/*", "/api/product-images/*", "/api/review-images/*", "/api/products/*/reviews").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register", "/api/auth/codes",
                        "/api/auth/reset-password", "/api/auth/logout", "/api/admin/login", "/api/ai/chat").permitAll()
                // 顺序很重要：管理员规则必须先于通用 /api/** 登录规则。
                .requestMatchers("/api/account/security", "/api/account/security/**").hasRole("USER")
                .requestMatchers("/api/addresses", "/api/addresses/**").hasRole("USER")
                .requestMatchers("/api/shopping/**").hasRole("USER")
                .requestMatchers("/api/orders", "/api/orders/**").hasRole("USER")
                .requestMatchers("/api/account/farmer-application", "/api/account/farmer-application/**").hasRole("USER")
                .requestMatchers(HttpMethod.GET, "/api/farmer-images/**").hasAnyRole("USER", "ADMIN")
                .requestMatchers("/api/farmer/**").hasRole("FARMER")
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers("/api/**").authenticated()
                .anyRequest().denyAll())
            .exceptionHandling(config -> config
                .authenticationEntryPoint((request, response, error) -> {
                    response.setStatus(401);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"message\":\"请先登录\"}");
                })
                .accessDeniedHandler((request, response, error) -> {
                    response.setStatus(403);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(request.getServletPath().startsWith("/api/admin/") && !request.getMethod().equals("POST")
                            ? "{\"message\":\"需要管理员权限\"}" : "{\"message\":\"权限不足或请求验证失败，请刷新页面重试\"}");
                }))
            .addFilterBefore(new SessionAuthenticationFilter(sessions), AnonymousAuthenticationFilter.class)
            .addFilterAfter(new AdminAuthenticationFilter(adminSessions), SessionAuthenticationFilter.class);
        return http.build();
    }
}
