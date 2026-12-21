package com.hefengji.auth;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 小程序使用 Bearer 会话访问账号安全操作；实际校验与网页版共用同一业务服务。 */
@RestController
@RequestMapping("/api/auth/mini-security")
class MiniAccountSecurityController {
    private final AccountSecurityService security;

    MiniAccountSecurityController(AccountSecurityService security) { this.security = security; }

    @PostMapping("/codes")
    AuthDtos.CodeResponse codes(@AuthenticationPrincipal AuthDtos.UserView user,
                                @Valid @RequestBody AccountSecurityDtos.CodeRequest body) {
        return security.sendCode(user, body);
    }

    @PutMapping("/phone")
    AuthDtos.MessageResponse phone(@AuthenticationPrincipal AuthDtos.UserView user,
                                   @Valid @RequestBody AccountSecurityDtos.PhoneRequest body) {
        security.changePhone(user, body);
        return new AuthDtos.MessageResponse("手机号已修改，请使用新手机号重新登录");
    }

    @PutMapping("/password")
    AuthDtos.MessageResponse password(@AuthenticationPrincipal AuthDtos.UserView user,
                                      @Valid @RequestBody AccountSecurityDtos.PasswordRequest body) {
        security.changePassword(user, body);
        return new AuthDtos.MessageResponse("密码已修改，请使用新密码重新登录");
    }

    @PutMapping("/email")
    AuthDtos.UserResponse email(@AuthenticationPrincipal AuthDtos.UserView user,
                                @Valid @RequestBody AccountSecurityDtos.EmailRequest body) {
        return new AuthDtos.UserResponse(security.bindEmail(user, body));
    }

    @DeleteMapping
    AuthDtos.MessageResponse delete(@AuthenticationPrincipal AuthDtos.UserView user,
                                    @Valid @RequestBody AccountSecurityDtos.DeleteRequest body) {
        security.deleteAccount(user, body);
        return new AuthDtos.MessageResponse("账号已注销");
    }
}