package com.hefengji.auth;

import com.hefengji.address.AddressRepository;
import com.hefengji.shopping.ShoppingService;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/** 账号安全业务。登录身份决定修改对象；密码复核、验证码用途和唯一约束在后端执行。 */
@Service
public class AccountSecurityService {
    private final AccountRepository accounts;
    private final LoginSessionRepository sessions;
    private final AddressRepository addresses;
    private final PasswordEncoder passwords;
    private final VerificationCodeService codes;
    private final RequestLimiter limiter;
    private final AvatarStorage avatars;
    private final ShoppingService shopping;
    private final com.hefengji.farmer.ShopOrderService orders;

    public AccountSecurityService(AccountRepository accounts, LoginSessionRepository sessions,
            AddressRepository addresses, PasswordEncoder passwords, VerificationCodeService codes,
            RequestLimiter limiter, AvatarStorage avatars, ShoppingService shopping, com.hefengji.farmer.ShopOrderService orders) {
        this.accounts = accounts; this.sessions = sessions; this.addresses = addresses;
        this.passwords = passwords; this.codes = codes; this.limiter = limiter; this.avatars = avatars;
        this.shopping = shopping; this.orders = orders;
    }

    /** 使用与资料编辑相同的用户行锁，串行处理手机号、密码、邮箱和注销，防止覆盖。 */
    private Account verify(AuthDtos.UserView user, Long expectedId, String password) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        if (!user.id().equals(expectedId)) throw new ApiException(HttpStatus.CONFLICT, "登录账号已变化，请重新打开设置页面");
        limiter.check("security-password:" + user.id(), 20, Duration.ofMinutes(10));
        Account account = accounts.lockProfileById(user.id()).orElseThrow(
                () -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, account.passwordHash)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "当前密码不正确");
        }
        return account;
    }

    /** 验证码绑定当前用户、操作和目标地址；另一位用户和其他用途的验证码不能混用。 */
    private String codeKey(Account account, String target) { return "account:" + account.id + ":" + target; }
    private String phone(Account account, String value) {
        if (value == null || !value.matches("^1[0-9]{10}$")) throw new ApiException(HttpStatus.BAD_REQUEST, "请输入正确的新手机号");
        if (account.phone.equals(value)) throw new ApiException(HttpStatus.BAD_REQUEST, "新手机号不能与当前手机号相同");
        if (accounts.existsByPhone(value)) throw new ApiException(HttpStatus.CONFLICT, "该手机号已被其他账号使用");
        return value;
    }
    private String email(Account account, String value) {
        String normalized = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        if (normalized.length() > 254 || !normalized.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请输入有效的邮箱地址");
        }
        if (normalized.equals(account.email)) throw new ApiException(HttpStatus.BAD_REQUEST, "该邮箱已经绑定");
        if (accounts.existsByEmail(normalized)) throw new ApiException(HttpStatus.CONFLICT, "该邮箱已被其他账号绑定");
        return normalized;
    }

    @Transactional
    public AuthDtos.CodeResponse sendCode(AuthDtos.UserView user, AccountSecurityDtos.CodeRequest input) {
        Account account = verify(user, input.expectedUserId(), input.currentPassword());
        String target = switch (input.action()) {
            case CHANGE_PHONE -> phone(account, input.target());
            case BIND_EMAIL -> email(account, input.target());
            case DELETE_ACCOUNT -> account.phone;
            case WITHDRAW_FARMER -> {
                requireActiveFarmer(account);
                yield account.phone; // 只验证登录手机号，不使用申请表联系电话或客户端 target。
            }
        };
        limiter.check("security-send:" + account.id, 5, Duration.ofHours(1));
        return codes.send(codeKey(account, target), AuthDtos.Purpose.valueOf(input.action().name()));
    }

    /**
     * 放弃身份前再次验证密码和专用手机验证码。
     * 与 FarmerService 共用事务和用户行锁，防止验证后被并发修改密码、手机号或身份。
     * 验证失败会直接抛错，后续的角色变更及商品下架不会执行。
     */
    @Transactional
    public void verifyFarmerWithdrawal(AuthDtos.UserView user, Long expectedUserId,
                                      String currentPassword, String code) {
        Account account = verify(user, expectedUserId, currentPassword);
        requireActiveFarmer(account);
        codes.verify(codeKey(account, account.phone), AuthDtos.Purpose.WITHDRAW_FARMER, code);
    }

    private void requireActiveFarmer(Account account) {
        if (!"FARMER".equals(account.role) || !"APPROVED".equals(account.farmerStatus)) {
            throw new ApiException(HttpStatus.CONFLICT, "当前账号已不具备有效农户身份，请刷新页面");
        }
    }

    @Transactional
    public void changePhone(AuthDtos.UserView user, AccountSecurityDtos.PhoneRequest input) {
        Account account = verify(user, input.expectedUserId(), input.currentPassword());
        String next = phone(account, input.newPhone());
        codes.verify(codeKey(account, next), AuthDtos.Purpose.CHANGE_PHONE, input.code());
        account.phone = next;
        accounts.saveAndFlush(account);
        sessions.deleteByAccountId(account.id); // 所有设备需要用新手机号重新登录。
    }

    @Transactional
    public void changePassword(AuthDtos.UserView user, AccountSecurityDtos.PasswordRequest input) {
        Account account = verify(user, input.expectedUserId(), input.currentPassword());
        if (input.newPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "新密码的 UTF-8 长度不能超过 72 字节");
        }
        if (passwords.matches(input.newPassword(), account.passwordHash)) throw new ApiException(HttpStatus.BAD_REQUEST, "新密码不能与当前密码相同");
        account.passwordHash = passwords.encode(input.newPassword());
        accounts.saveAndFlush(account);
        sessions.deleteByAccountId(account.id); // 禁止其他设备继续使用旧登录凭证。
    }

    @Transactional
    public AuthDtos.UserView bindEmail(AuthDtos.UserView user, AccountSecurityDtos.EmailRequest input) {
        Account account = verify(user, input.expectedUserId(), input.currentPassword());
        String next = email(account, input.email());
        codes.verify(codeKey(account, next), AuthDtos.Purpose.BIND_EMAIL, input.code());
        account.email = next;
        return AuthDtos.UserView.of(accounts.saveAndFlush(account));
    }

    /** 先校验密码和手机验证码，再在同一个事务里删除地址、登录凭证和账号。 */
    @Transactional
    public void deleteAccount(AuthDtos.UserView user, AccountSecurityDtos.DeleteRequest input) {
        Account account = verify(user, input.expectedUserId(), input.currentPassword());
        codes.verify(codeKey(account, account.phone), AuthDtos.Purpose.DELETE_ACCOUNT, input.code());
        String oldAvatar = account.avatarUrl;
        orders.deleteForBuyer(account.id);
        shopping.deleteForUser(account.id);
        addresses.deleteByUser_Id(account.id);
        sessions.deleteByAccountId(account.id);
        addresses.flush(); sessions.flush();
        accounts.delete(account); accounts.flush();
        // 只有事务提交成功才删除头像；数据库失败时保留原图。
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { avatars.remove(oldAvatar); }
        });
    }
}
