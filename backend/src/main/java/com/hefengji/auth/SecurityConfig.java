package com.hefengji.auth;

import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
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

    /** 小程序专用端点及显式携带 Authorization 的买家订单请求只认小程序会话，绝不回退到 Cookie。 */
    @Bean @Order(1)
    SecurityFilterChain miniSecurity(HttpSecurity http, SessionService sessions) throws Exception {
        return http.securityMatcher(request -> {
                String path = request.getRequestURI().substring(request.getContextPath().length());
                return path.startsWith("/api/auth/mini-") || path.equals("/api/ai/mini-chat")
                        || (request.getHeader(HttpHeaders.AUTHORIZATION) != null
                            && (path.equals("/api/orders") || path.startsWith("/api/orders/")));
            })
            .csrf(csrf -> csrf.disable())
            .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(config -> config.disable())
            .logout(config -> config.disable())
            .authorizeHttpRequests(config -> config
                .requestMatchers(HttpMethod.POST, "/api/auth/mini-login", "/api/auth/mini-password",
                        "/api/auth/mini-codes", "/api/auth/mini-code", "/api/auth/mini-register",
                        "/api/auth/mini-reset-password", "/api/ai/mini-chat").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/mini-wechat").permitAll()
                .requestMatchers("/api/orders", "/api/orders/**").hasRole("USER")
                .requestMatchers(HttpMethod.GET, "/api/auth/mini-me", "/api/auth/mini-profile", "/api/auth/mini-addresses", "/api/auth/mini-favorites", "/api/auth/mini-cart", "/api/auth/mini-farmer-application").hasRole("USER")
                .requestMatchers(HttpMethod.POST, "/api/auth/mini-logout", "/api/auth/mini-bind", "/api/auth/mini-unbind", "/api/auth/mini-addresses", "/api/auth/mini-farmer-application", "/api/auth/mini-farmer-application/images").hasRole("USER")
                .requestMatchers(HttpMethod.PUT, "/api/auth/mini-profile", "/api/auth/mini-addresses/*", "/api/auth/mini-addresses/*/default", "/api/auth/mini-favorites", "/api/auth/mini-cart").hasRole("USER")
                .requestMatchers(HttpMethod.PATCH, "/api/auth/mini-addresses/*/default").hasRole("USER")
                .requestMatchers(HttpMethod.POST, "/api/auth/mini-security/codes").hasRole("USER")
                .requestMatchers(HttpMethod.PUT, "/api/auth/mini-security/phone", "/api/auth/mini-security/password", "/api/auth/mini-security/email").hasRole("USER")
                .requestMatchers(HttpMethod.DELETE, "/api/auth/mini-security").hasRole("USER")
                .requestMatchers(HttpMethod.DELETE, "/api/auth/mini-addresses/*").hasRole("USER")
                .anyRequest().denyAll())
            .exceptionHandling(config -> config.authenticationEntryPoint((request, response, error) -> {
                response.setStatus(401);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"message\":\"登录已过期，请重新登录\"}");
            }))
            .addFilterBefore(new SessionAuthenticationFilter(sessions::findMiniUser), AnonymousAuthenticationFilter.class)
            .build();
    }

    /**
     * 农户经营接口同时服务 Web Cookie 会话与小程序 Bearer 会话，业务数据仍只有同一套 /api/farmer API。
     * Web 请求继续校验 CSRF；只有带有效格式小程序 Bearer 的请求跳过 CSRF，并从 mini session 恢复身份。
     */
    @Bean @Order(2)
    SecurityFilterChain farmerBusinessSecurity(HttpSecurity http, SessionService sessions,
                                                CookieCsrfTokenRepository csrf) throws Exception {
        var requestHandler = new CsrfTokenRequestAttributeHandler();
        return http.securityMatcher(request -> request.getRequestURI().startsWith(request.getContextPath() + "/api/farmer/"))
            .csrf(config -> config.csrfTokenRepository(csrf).csrfTokenRequestHandler(requestHandler)
                    .ignoringRequestMatchers(request -> isMiniBearer(request)))
            .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(config -> config.disable())
            .logout(config -> config.disable())
            .authorizeHttpRequests(config -> config.anyRequest().hasRole("FARMER"))
            .exceptionHandling(config -> config
                .authenticationEntryPoint((request, response, error) -> {
                    response.setStatus(401);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"message\":\"登录已过期，请重新登录\"}");
                })
                .accessDeniedHandler((request, response, error) -> {
                    response.setStatus(403);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"message\":\"需要已认证的农户身份\"}");
                }))
            .addFilterBefore(new SessionAuthenticationFilter(request ->
                    request.getHeader(HttpHeaders.AUTHORIZATION) != null
                            ? sessions.findMiniUser(request) : sessions.findUser(request)),
                    AnonymousAuthenticationFilter.class)
            .build();
    }

    private static boolean isMiniBearer(jakarta.servlet.http.HttpServletRequest request) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        return authorization != null && authorization.matches("(?i)Bearer [A-Za-z0-9_-]{43}");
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
            .addFilterBefore(new SessionAuthenticationFilter(request ->
                    request.getServletPath().startsWith("/api/farmer-images/")
                            && request.getHeader(HttpHeaders.AUTHORIZATION) != null
                            ? sessions.findMiniUser(request) : sessions.findUser(request)), AnonymousAuthenticationFilter.class)
            .addFilterAfter(new AdminAuthenticationFilter(adminSessions), SessionAuthenticationFilter.class);
        return http.build();
    }
}
