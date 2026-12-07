package com.hefengji.auth;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.time.*;

/**
 * 认证业务层：注册、密码/验证码登录、找回密码；协调仓储、摘要算法与验证码服务。
 * @Transactional 保证同一次数据库业务中的写入统一提交或回滚。
 */
@Service
public class AuthService {
    private final AccountRepository accounts;
    private final LoginSessionRepository sessions;
    private final VerificationCodeService codes;
    private final PasswordEncoder passwords;
    private final RequestLimiter limiter;
    // 账号不存在时也进行密码摘要校验，减少通过耗时差异推测账号存在性的机会。
    private final String dummyHash;

    public AuthService(AccountRepository accounts, LoginSessionRepository sessions, VerificationCodeService codes,
                       PasswordEncoder passwords, RequestLimiter limiter) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.codes = codes;
        this.passwords = passwords;
        this.limiter = limiter;
        this.dummyHash = passwords.encode("unused-timing-protection");
    }

    /** 检查手机号唯一性与注册验证码，保存 BCrypt 摘要和协议版本，生成默认昵称。 */
    @Transactional
    public Account register(AuthDtos.RegisterRequest request) {
        validatePassword(request.password());
        if (accounts.existsByPhone(request.phone())) throw new ApiException(HttpStatus.CONFLICT, "该手机号已注册，请直接登录");
        codes.verify(request.phone(), AuthDtos.Purpose.REGISTER, request.code());
        Account account = new Account();
        account.phone = request.phone();
        account.passwordHash = passwords.encode(request.password());
        account.nickname = "禾风用户" + request.phone().substring(7);
        account.agreementVersion = "2026-10-30";
        account.createdAt = Instant.now();
        return accounts.saveAndFlush(account);
    }

    /** 按登录方式校验；错误密码统一提示，验证码登录也要求手机号已经注册。 */
    @Transactional(readOnly = true)
    public Account login(AuthDtos.LoginRequest request) {
        limiter.check("login:" + request.phone(), 10, Duration.ofMinutes(10));
        Account account = accounts.findByPhone(request.phone()).orElse(null);
        if (request.method() == AuthDtos.Method.PASSWORD) {
            String password = request.password() == null ? "" : request.password();
            boolean valid = password.getBytes(StandardCharsets.UTF_8).length <= 72
                    && passwords.matches(password, account == null ? dummyHash : account.passwordHash);
            if (account == null || !valid) throw new ApiException(HttpStatus.UNAUTHORIZED, "账号或密码不正确");
        } else {
            codes.verify(request.phone(), AuthDtos.Purpose.LOGIN, request.code());
            if (account == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先注册禾风集账号");
        }
        return account;
    }

    /** 校验重置验证码后更新摘要，并删除该账号全部登录凭证，使旧设备登录失效。 */
    @Transactional
    public void reset(AuthDtos.ResetRequest request) {
        validatePassword(request.password());
        codes.verify(request.phone(), AuthDtos.Purpose.RESET_PASSWORD, request.code());
        Account account = accounts.findByPhone(request.phone()).orElseThrow(
                () -> new ApiException(HttpStatus.BAD_REQUEST, "没有找到该手机号对应的账号"));
        account.passwordHash = passwords.encode(request.password());
        sessions.deleteByAccountId(account.id); // 找回密码后让所有设备的旧登录失效。
    }

    /** BCrypt 对输入字节长度有限制：除字符数规则外，再检查 UTF-8 不超过 72 字节。 */
    private void validatePassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "密码的 UTF-8 长度不能超过 72 字节，请减少汉字或表情");
        }
    }
}
