package com.hefengji.auth;

import com.hefengji.address.AddressDtos;
import com.hefengji.address.AddressService;
import com.hefengji.shopping.ShoppingDtos;
import com.hefengji.shopping.ShoppingService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class MiniAuthController {
    private final AuthService auth;
    private final MiniAuthService mini;
    private final SessionService sessions;
    private final WechatClient wechat;
    private final RequestLimiter limiter;
    private final VerificationCodeService codes;
    private final ProfileService profiles;
    private final AddressService addresses;
    private final ShoppingService shopping;

    public MiniAuthController(AuthService auth, MiniAuthService mini, SessionService sessions,
                              WechatClient wechat, RequestLimiter limiter, ProfileService profiles,
                              AddressService addresses, ShoppingService shopping,
                              VerificationCodeService codes) {
        this.auth = auth;
        this.mini = mini;
        this.sessions = sessions;
        this.wechat = wechat;
        this.limiter = limiter;
        this.codes = codes;
        this.profiles = profiles;
        this.addresses = addresses;
        this.shopping = shopping;
    }

    record Password(@NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的手机号") String phone,
                    @NotBlank @Size(max = 64) String password,
                    @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed,
                    boolean remember) {}
    record CodeRequest(@NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的手机号") String phone,
                       @NotNull AuthDtos.Purpose purpose) {}
    record CodeLogin(@NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的手机号") String phone,
                     @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入 6 位验证码") String code,
                     @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed,
                     boolean remember) {}
    record Register(@NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的手机号") String phone,
                    @NotBlank @Size(min = 8, max = 64, message = "密码需为 8 至 64 位") String password,
                    @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入 6 位验证码") String code,
                    @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed,
                    boolean remember) {}
    record ResetPassword(@NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的手机号") String phone,
                         @NotBlank @Size(min = 8, max = 64, message = "密码需为 8 至 64 位") String password,
                         @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入 6 位验证码") String code) {}
    record WechatLogin(@NotBlank @Size(max = 256) String code,
                       @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed,
                       boolean remember) {}
    record Bind(@NotBlank @Size(max = 256) String code, @NotBlank @Size(max = 64) String password) {}
    record Unbind(@NotBlank @Size(max = 64) String password) {}

    private void rateLimit(HttpServletRequest request) {
        limiter.check("ip:" + request.getRemoteAddr(), 100, Duration.ofMinutes(10));
    }

    @PostMapping("/mini-password")
    MiniAuthService.Login password(@Valid @RequestBody Password input, HttpServletRequest request) {
        rateLimit(request);
        var account = auth.login(new AuthDtos.LoginRequest(input.phone(), AuthDtos.Method.PASSWORD,
                input.password(), null, input.agreed(), false));
        return mini.passwordLogin(account, input.remember());
    }

    @PostMapping("/mini-codes")
    AuthDtos.CodeResponse sendCode(@Valid @RequestBody CodeRequest input, HttpServletRequest request) {
        rateLimit(request);
        if (!java.util.Set.of(AuthDtos.Purpose.LOGIN, AuthDtos.Purpose.REGISTER, AuthDtos.Purpose.RESET_PASSWORD)
                .contains(input.purpose())) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "验证码用途不正确");
        }
        return codes.send(input.phone(), input.purpose());
    }

    @PostMapping("/mini-code")
    MiniAuthService.Login code(@Valid @RequestBody CodeLogin input, HttpServletRequest request) {
        rateLimit(request);
        var account = auth.login(new AuthDtos.LoginRequest(input.phone(), AuthDtos.Method.CODE,
                null, input.code(), input.agreed(), input.remember()));
        return mini.codeLogin(account, input.remember());
    }

    @PostMapping("/mini-register")
    MiniAuthService.Login register(@Valid @RequestBody Register input, HttpServletRequest request) {
        rateLimit(request);
        var account = auth.register(new AuthDtos.RegisterRequest(input.phone(), input.password(), input.code(), input.agreed()));
        return mini.passwordLogin(account, input.remember());
    }

    @PostMapping("/mini-reset-password")
    AuthDtos.MessageResponse resetPassword(@Valid @RequestBody ResetPassword input, HttpServletRequest request) {
        rateLimit(request);
        auth.reset(new AuthDtos.ResetRequest(input.phone(), input.password(), input.code()));
        return new AuthDtos.MessageResponse("密码已更新，请使用新密码登录");
    }

    @PostMapping("/mini-login")
    MiniAuthService.Login login(@Valid @RequestBody WechatLogin input, HttpServletRequest request) {
        rateLimit(request);
        return mini.wechatLogin(wechat.exchange(input.code()), input.remember());
    }

    @GetMapping("/mini-me")
    Map<String, MiniAuthService.User> me(@AuthenticationPrincipal AuthDtos.UserView user) {
        return Map.of("user", MiniAuthService.User.from(user));
    }

    @PutMapping("/mini-profile")
    Map<String, MiniAuthService.User> profile(@AuthenticationPrincipal AuthDtos.UserView user,
                                               @Valid @RequestBody ProfileDtos.UpdateRequest input) {
        return Map.of("user", MiniAuthService.User.from(profiles.update(user, input)));
    }

    @GetMapping("/mini-addresses")
    AddressDtos.AddressList addressList(@AuthenticationPrincipal AuthDtos.UserView user) {
        return addresses.list(user);
    }

    @PostMapping("/mini-addresses")
    AddressDtos.AddressList createAddress(@AuthenticationPrincipal AuthDtos.UserView user,
                                          @Valid @RequestBody AddressDtos.SaveRequest input) {
        return addresses.save(user, null, input);
    }

    @PutMapping("/mini-addresses/{id}")
    AddressDtos.AddressList updateAddress(@AuthenticationPrincipal AuthDtos.UserView user,
                                           @PathVariable Long id,
                                           @Valid @RequestBody AddressDtos.SaveRequest input) {
        return addresses.save(user, id, input);
    }

    @RequestMapping(path = "/mini-addresses/{id}/default", method = {RequestMethod.PUT, RequestMethod.PATCH})
    AddressDtos.AddressList defaultAddress(@AuthenticationPrincipal AuthDtos.UserView user,
                                           @PathVariable Long id,
                                           @Valid @RequestBody AddressDtos.OwnerRequest input) {
        return addresses.makeDefault(user, id, input);
    }

    @DeleteMapping("/mini-addresses/{id}")
    AddressDtos.AddressList deleteAddress(@AuthenticationPrincipal AuthDtos.UserView user,
                                          @PathVariable Long id,
                                          @Valid @RequestBody AddressDtos.OwnerRequest input) {
        return addresses.delete(user, id, input);
    }

    @GetMapping("/mini-favorites")
    ShoppingDtos.FavoriteResponse favorites(@AuthenticationPrincipal AuthDtos.UserView user) {
        return shopping.favoriteList(user);
    }

    @PutMapping("/mini-favorites")
    ShoppingDtos.FavoriteResponse saveFavorites(@AuthenticationPrincipal AuthDtos.UserView user,
                                                @Valid @RequestBody ShoppingDtos.UpdateRequest input) {
        return shopping.replaceFavorites(user, input);
    }

    @GetMapping("/mini-cart")
    ShoppingDtos.CartResponse cart(@AuthenticationPrincipal AuthDtos.UserView user) {
        return shopping.cartList(user);
    }

    @PutMapping("/mini-cart")
    ShoppingDtos.CartResponse saveCart(@AuthenticationPrincipal AuthDtos.UserView user,
                                       @Valid @RequestBody ShoppingDtos.UpdateRequest input) {
        return shopping.replaceCart(user, input);
    }

    @PostMapping("/mini-logout")
    AuthDtos.MessageResponse logout(HttpServletRequest request) {
        sessions.logoutMini(request);
        return new AuthDtos.MessageResponse("已退出登录");
    }

    @GetMapping("/mini-wechat")
    MiniAuthService.WechatStatus status(@AuthenticationPrincipal AuthDtos.UserView user) {
        return mini.status(user);
    }

    @PostMapping("/mini-bind")
    MiniAuthService.WechatStatus bind(@AuthenticationPrincipal AuthDtos.UserView user,
                                     @Valid @RequestBody Bind input, HttpServletRequest request) {
        rateLimit(request);
        return mini.changeBinding(user, input.password(), wechat.exchange(input.code()));
    }

    @PostMapping("/mini-unbind")
    MiniAuthService.WechatStatus unbind(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody Unbind input) {
        return mini.changeBinding(user, input.password(), null);
    }
}
