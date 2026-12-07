package com.hefengji.auth;

import jakarta.validation.constraints.*;

/** 设置接口只接受操作所需字段；expectedUserId 用于发现编辑过程中切换了账号。 */
public final class AccountSecurityDtos {
    private AccountSecurityDtos() {}
    public enum Action { CHANGE_PHONE, BIND_EMAIL, DELETE_ACCOUNT, WITHDRAW_FARMER }

    /** target 为新手机号或邮箱；注销和放弃农户身份时服务端使用当前账号手机号，忽略客户端目标。 */
    public record CodeRequest(@NotNull @Positive Long expectedUserId,
            @NotBlank @Size(max = 64) String currentPassword, @NotNull Action action,
            @Size(max = 254) String target) {}
    public record PhoneRequest(@NotNull @Positive Long expectedUserId,
            @NotBlank @Size(max = 64) String currentPassword,
            @NotBlank @Pattern(regexp = "^1[0-9]{10}$", message = "请输入正确的新手机号") String newPhone,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入六位验证码") String code) {}
    public record PasswordRequest(@NotNull @Positive Long expectedUserId,
            @NotBlank @Size(max = 64) String currentPassword,
            @NotBlank @Size(min = 8, max = 64, message = "新密码需为 8 至 64 位") String newPassword) {}
    public record EmailRequest(@NotNull @Positive Long expectedUserId,
            @NotBlank @Size(max = 64) String currentPassword,
            @NotBlank @Email(message = "请输入有效的邮箱地址") @Size(max = 254) String email,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入六位验证码") String code) {}
    public record DeleteRequest(@NotNull @Positive Long expectedUserId,
            @NotBlank @Size(max = 64) String currentPassword,
            @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "请输入六位验证码") String code,
            @AssertTrue(message = "请确认了解注销后果") boolean confirmed) {}
}
