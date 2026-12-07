package com.hefengji.auth;

import jakarta.validation.constraints.*;

/** 接口入参和返回值。返回资料排除了密码、验证码和登录凭证。 */
public final class AuthDtos {
    private AuthDtos() {}
    // 不同用途的验证码不能混用；枚举字符串会出现在接口 JSON 中。
    public enum Purpose { REGISTER, LOGIN, RESET_PASSWORD, CHANGE_PHONE, BIND_EMAIL, DELETE_ACCOUNT, WITHDRAW_FARMER }
    public enum Method { PASSWORD, CODE }

    /** 验证码申请只需要手机号与用途；手机号格式在进入 Controller 前验证。 */
    public record CodeRequest(@NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的手机号") String phone,
                              @NotNull Purpose purpose) {}
    /** 注册输入：11 位手机号、8～64 位密码、6 位验证码、协议同意状态。 */
    public record RegisterRequest(@NotBlank @Pattern(regexp = "^1[0-9]{10}$") String phone,
                                  @NotBlank @Size(min = 8, max = 64, message = "密码需为 8 至 64 位") String password,
                                  @NotBlank @Pattern(regexp = "^[0-9]{6}$") String code,
                                  @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed) {}
    /** 登录输入：method 决定使用 password 或 code；remember 是“记住我”。 */
    public record LoginRequest(@NotBlank @Pattern(regexp = "^1[0-9]{10}$") String phone,
                               @NotNull Method method, @Size(max = 64) String password,
                               @Pattern(regexp = "^[0-9]{6}$") String code,
                               @AssertTrue(message = "请先同意用户协议和隐私政策") boolean agreed,
                               boolean remember) {}
    /** 重置输入：手机号、新密码和专用于 RESET_PASSWORD 的验证码。 */
    public record ResetRequest(@NotBlank @Pattern(regexp = "^1[0-9]{10}$") String phone,
                               @NotBlank @Size(min = 8, max = 64, message = "密码需为 8 至 64 位") String password,
                               @NotBlank @Pattern(regexp = "^[0-9]{6}$") String code) {}
    /** 公开资料白名单；实体 Account 不能整体直接返回，以免泄露密码摘要。 */
    public record UserView(Long id, String phone, String nickname, String avatarUrl,
                           String gender, java.time.LocalDate birthday, String region, String signature, String email,
                           java.time.Instant profileUpdatedAt, String role, String farmerStatus,
                           String farmerName, String farmerContact, String farmerIntro) {
        public static UserView of(Account account) {
            return new UserView(account.id, account.phone, account.nickname, account.avatarUrl,
                    account.gender, account.birthday, account.region, account.signature, account.email, account.profileUpdatedAt,
                    account.role, account.farmerStatus, account.farmerName, account.farmerContact, account.farmerIntro);
        }
    }
    // 使用统一 JSON 外壳 { user: ... }，方便前端提取身份。
    public record UserResponse(UserView user) {}
    public record MessageResponse(String message) {}
    // developmentCode 仅本机开发模式返回；生产短信尚未对接。
    public record CodeResponse(String message, int retryAfterSeconds, int expiresInSeconds, String developmentCode) {}
}
