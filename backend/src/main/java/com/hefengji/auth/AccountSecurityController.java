package com.hefengji.auth;

import com.hefengji.admin.AdminSessionService;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

/** 仅普通用户可访问，所有写操作仍需登录 Cookie 和 CSRF 令牌。 */
@RestController
@RequestMapping("/api/account/security")
public class AccountSecurityController {
    private final AccountSecurityService security;
    private final SessionService sessions;
    private final AdminSessionService admins;
    private final CookieCsrfTokenRepository csrf;
    public AccountSecurityController(AccountSecurityService security, SessionService sessions,
            AdminSessionService admins, CookieCsrfTokenRepository csrf) {
        this.security = security; this.sessions = sessions; this.admins = admins; this.csrf = csrf;
    }
    @PostMapping("/codes")
    AuthDtos.CodeResponse codes(@AuthenticationPrincipal AuthDtos.UserView user,
            @Valid @RequestBody AccountSecurityDtos.CodeRequest body) { return security.sendCode(user, body); }
    @PutMapping("/phone")
    AuthDtos.MessageResponse phone(@AuthenticationPrincipal AuthDtos.UserView user,
            @Valid @RequestBody AccountSecurityDtos.PhoneRequest body, HttpServletRequest request, HttpServletResponse response) {
        security.changePhone(user, body); clearLogin(request, response);
        return new AuthDtos.MessageResponse("手机号已修改，请使用新手机号重新登录");
    }
    @PutMapping("/password")
    AuthDtos.MessageResponse password(@AuthenticationPrincipal AuthDtos.UserView user,
            @Valid @RequestBody AccountSecurityDtos.PasswordRequest body, HttpServletRequest request, HttpServletResponse response) {
        security.changePassword(user, body); clearLogin(request, response);
        return new AuthDtos.MessageResponse("密码已修改，请重新登录");
    }
    @PutMapping("/email")
    AuthDtos.UserResponse email(@AuthenticationPrincipal AuthDtos.UserView user,
            @Valid @RequestBody AccountSecurityDtos.EmailRequest body) { return new AuthDtos.UserResponse(security.bindEmail(user, body)); }
    @DeleteMapping
    AuthDtos.MessageResponse delete(@AuthenticationPrincipal AuthDtos.UserView user,
            @Valid @RequestBody AccountSecurityDtos.DeleteRequest body, HttpServletRequest request, HttpServletResponse response) {
        security.deleteAccount(user, body); clearLogin(request, response);
        return new AuthDtos.MessageResponse("账号已注销");
    }
    private void clearLogin(HttpServletRequest request, HttpServletResponse response) {
        sessions.logout(request, response); admins.logout(request, response); csrf.saveToken(null, request, response);
    }
}
