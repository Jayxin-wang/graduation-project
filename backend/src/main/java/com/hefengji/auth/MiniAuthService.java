package com.hefengji.auth;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/** 仅微信绑定使用可选的增量表。普通账号登录在原数据库上即可使用。 */
@Service
public class MiniAuthService {
    private final JdbcTemplate db;
    private final AccountRepository accounts;
    private final AccountSecurityService security;
    private final SessionService sessions;
    private final WechatClient wechat;

    public MiniAuthService(JdbcTemplate db, AccountRepository accounts, AccountSecurityService security,
                           SessionService sessions, WechatClient wechat) {
        this.db = db;
        this.accounts = accounts;
        this.security = security;
        this.sessions = sessions;
        this.wechat = wechat;
    }

    /** 小程序与 Web 共用同一份账号资料；role 仍按已审核农户规则归一化。 */
    public record User(String id, String phone, String nickname, String avatarUrl,
                       String gender, LocalDate birthday, String region, String signature, String email,
                       Instant profileUpdatedAt, String role, String farmerStatus,
                       String farmerName, String farmerContact, String farmerIntro) {
        static User from(AuthDtos.UserView user) {
            if (!"USER".equals(user.role()) && !"FARMER".equals(user.role())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "该账号不支持小程序登录");
            }
            boolean farmer = "FARMER".equals(user.role()) && "APPROVED".equals(user.farmerStatus());
            return new User(user.id().toString(), user.phone(), user.nickname(), user.avatarUrl(),
                    user.gender(), user.birthday(), user.region(), user.signature(), user.email(),
                    user.profileUpdatedAt(), farmer ? "FARMER" : "USER", user.farmerStatus(),
                    user.farmerName(), user.farmerContact(), user.farmerIntro());
        }
    }
    public record Login(String token, User user) {}
    public record WechatStatus(boolean enabled, boolean bound) {}

    private Login issue(Account account) {
        return issue(account, true);
    }

    private Login issue(Account account, boolean remember) {
        var user = User.from(AuthDtos.UserView.of(account));
        return new Login(sessions.createMini(account, remember), user);
    }

    @Transactional
    public Login passwordLogin(Account checked) {
        return passwordLogin(checked, true);
    }

    @Transactional
    public Login passwordLogin(Account checked, boolean remember) {
        Account current = lock(checked.id());
        if (!current.passwordHash.equals(checked.passwordHash) || !current.phone.equals(checked.phone)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "账号信息已更新，请重新登录");
        }
        return issue(current, remember);
    }

    @Transactional
    public Login codeLogin(Account checked, boolean remember) {
        return issue(lock(checked.id()), remember);
    }

    private Account lock(Long id) {
        return accounts.lockProfileById(id).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号已不存在"));
    }

    private String digest(String openid) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(openid.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    @Transactional(readOnly = true)
    public WechatStatus status(AuthDtos.UserView user) {
        if (!wechat.enabled() || user == null) return new WechatStatus(wechat.enabled(), false);
        try {
            Integer count = db.queryForObject("SELECT COUNT(*) FROM mini_wechat_bindings WHERE app_id=? AND user_id=?",
                    Integer.class, wechat.appId(), user.id());
            return new WechatStatus(true, Integer.valueOf(1).equals(count));
        } catch (DataAccessException error) { throw storageUnavailable(); }
    }

    @Transactional
    public Login wechatLogin(String openid) {
        return wechatLogin(openid, true);
    }

    @Transactional
    public Login wechatLogin(String openid, boolean remember) {
        try {
            var ids = db.queryForList("SELECT user_id FROM mini_wechat_bindings WHERE app_id=? AND openid_hash=?",
                    Long.class, wechat.appId(), digest(openid));
            if (ids.isEmpty()) throw unbound();
            var account = lock(ids.get(0));
            // 与绑定、解绑使用同一账号行锁，等待锁期间绑定可能已经变化。
            var current = db.queryForList("SELECT user_id FROM mini_wechat_bindings WHERE app_id=? AND openid_hash=? FOR UPDATE",
                    Long.class, wechat.appId(), digest(openid));
            if (!current.equals(ids)) throw unbound();
            return issue(account, remember);
        } catch (DataAccessException error) { throw storageUnavailable(); }
    }

    @Transactional
    public WechatStatus changeBinding(AuthDtos.UserView user, String password, String openid) {
        if (!wechat.enabled()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "微信快捷登录尚未配置");
        var account = security.verify(user, user.id(), password);
        try {
            if (openid == null) {
                db.update("DELETE FROM mini_wechat_bindings WHERE app_id=? AND user_id=?", wechat.appId(), account.id());
            } else {
                db.update("INSERT INTO mini_wechat_bindings (app_id, openid_hash, user_id) VALUES (?, ?, ?)",
                        wechat.appId(), digest(openid), account.id());
            }
            return new WechatStatus(true, openid != null);
        } catch (DuplicateKeyException conflict) {
            throw new ApiException(HttpStatus.CONFLICT, "该微信或禾风集账号已经绑定，请先解绑");
        } catch (DataAccessException error) { throw storageUnavailable(); }
    }

    private ApiException unbound() {
        return new ApiException(HttpStatus.CONFLICT, "微信尚未绑定，请先用商城账号登录，再到账号设置绑定微信");
    }
    private ApiException storageUnavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "微信绑定服务不可用，请检查绑定表配置");
    }
}
