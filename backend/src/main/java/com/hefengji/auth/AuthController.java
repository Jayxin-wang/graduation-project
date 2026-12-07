package com.hefengji.auth;

import com.hefengji.admin.AdminSessionService;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.*;
import org.springframework.web.bind.annotation.*;
import java.time.Duration;
import java.util.Map;

/**
 * 认证控制层：把 HTTP JSON 请求交给业务服务，并组织响应和 Cookie。
 * @Valid 执行 DTO 参数校验；此处不直接操作 SQL，也不返回密码摘要。
 * 统一地址前缀为 /api/auth，对应前端 src/api/auth.js。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final SessionService sessions;
    private final VerificationCodeService codes;
    private final RequestLimiter limiter;
    private final CookieCsrfTokenRepository csrf;
    private final AdminSessionService adminSessions;

    // 构造器注入：依赖由 Spring 创建和提供，方便测试时替换。
    public AuthController(AuthService auth, SessionService sessions, VerificationCodeService codes,
                          RequestLimiter limiter, CookieCsrfTokenRepository csrf, AdminSessionService adminSessions) {
        this.auth = auth;
        this.sessions = sessions;
        this.codes = codes;
        this.limiter = limiter;
        this.csrf = csrf;
        this.adminSessions = adminSessions;
    }

    /** 向前端提供当前 CSRF 令牌；后续 POST 需在 X-XSRF-TOKEN 请求头中带回。 */
    @GetMapping("/csrf")
    Map<String, String> csrf(CsrfToken token) { return Map.of("token", token.getToken()); }

    /** 返回过滤器已确认的当前身份；未登录请求在安全配置处被拦截为 401。 */
    @GetMapping("/me")
    AuthDtos.UserResponse me(@AuthenticationPrincipal AuthDtos.UserView user) { return new AuthDtos.UserResponse(user); }

    /** 按注册、登录或重置用途申请验证码，先应用来源 IP 的请求频率限制。 */
    @PostMapping("/codes")
    AuthDtos.CodeResponse sendCode(@Valid @RequestBody AuthDtos.CodeRequest body, HttpServletRequest request) {
        rateLimit(request);
        // 安全设置验证码必须在已登录接口验证当前密码后申请，不能走匿名入口。
        if (!java.util.Set.of(AuthDtos.Purpose.REGISTER, AuthDtos.Purpose.LOGIN, AuthDtos.Purpose.RESET_PASSWORD).contains(body.purpose())) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "请在账号安全页面获取该验证码");
        }
        return codes.send(body.phone(), body.purpose());
    }

    /** 创建账号后直接签发登录 Cookie；清除旧 CSRF 令牌，下一次写操作重新获取。 */
    @PostMapping("/register")
    AuthDtos.UserResponse register(@Valid @RequestBody AuthDtos.RegisterRequest body,
                                   HttpServletRequest request, HttpServletResponse response) {
        rateLimit(request);
        Account account = auth.register(body);
        // 普通账号注册成功后清理同一浏览器可能遗留的管理员凭证，避免出现双重身份。
        adminSessions.logout(request, response);
        sessions.create(account, false, request, response);
        csrf.saveToken(null, request, response);
        return new AuthDtos.UserResponse(AuthDtos.UserView.of(account));
    }

    /** 密码或验证码校验通过后创建登录凭证，remember 决定凭证有效期。 */
    @PostMapping("/login")
    AuthDtos.UserResponse login(@Valid @RequestBody AuthDtos.LoginRequest body,
                                HttpServletRequest request, HttpServletResponse response) {
        rateLimit(request);
        Account account = auth.login(body);
        // 普通用户登录和管理员登录互斥：先撤销管理员 Cookie，再签发用户 Cookie。
        adminSessions.logout(request, response);
        sessions.create(account, body.remember(), request, response);
        csrf.saveToken(null, request, response);
        return new AuthDtos.UserResponse(AuthDtos.UserView.of(account));
    }

    /** 更新密码并撤销旧登录，再清除当前浏览器 Cookie，要求重新登录。 */
    @PostMapping("/reset-password")
    AuthDtos.MessageResponse reset(@Valid @RequestBody AuthDtos.ResetRequest body,
                                   HttpServletRequest request, HttpServletResponse response) {
        rateLimit(request);
        auth.reset(body);
        sessions.logout(request, response);
        adminSessions.logout(request, response);
        csrf.saveToken(null, request, response);
        return new AuthDtos.MessageResponse("密码已更新，请重新登录");
    }

    /** 撤销当前凭证并让 Cookie 立即过期；重复退出也可得到正常响应。 */
    @PostMapping("/logout")
    AuthDtos.MessageResponse logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.logout(request, response);
        // 退出商城账号时也清理旧管理员凭证，防止刷新后后台入口重新出现。
        adminSessions.logout(request, response);
        csrf.saveToken(null, request, response);
        return new AuthDtos.MessageResponse("已退出登录");
    }

    // 同一来源 IP 在 10 分钟内最多通过此入口计数 100 次，防止无节制请求。
    private void rateLimit(HttpServletRequest request) {
        limiter.check("ip:" + request.getRemoteAddr(), 100, Duration.ofMinutes(10));
    }
}
