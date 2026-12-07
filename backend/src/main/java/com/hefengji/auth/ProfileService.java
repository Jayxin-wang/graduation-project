package com.hefengji.auth;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import java.time.*;
import java.util.Objects;

/** 普通用户资料业务：使用当前登录身份定位 users 记录，不能修改其他用户的资料。 */
@Service
public class ProfileService {
    private final AccountRepository accounts;
    private final AvatarStorage avatars;

    public ProfileService(AccountRepository accounts, AvatarStorage avatars) {
        this.accounts = accounts;
        this.avatars = avatars;
    }

    @Transactional
    public AuthDtos.UserView update(AuthDtos.UserView user, ProfileDtos.UpdateRequest request) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        if (!user.id().equals(request.expectedUserId())) {
            throw new ApiException(HttpStatus.CONFLICT, "登录账号已变化，请重新打开资料编辑窗口");
        }
        // 使用后端已验证的 user.id，客户端提交的 expectedUserId 不能决定修改哪一行。
        Account account = accounts.lockProfileById(user.id()).orElseThrow(
                () -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
        if (request.importLegacy() && account.profileUpdatedAt != null) return AuthDtos.UserView.of(account);

        String nickname = request.nickname().strip();
        int length = nickname.codePointCount(0, nickname.length());
        if (length < 1 || length > 20) throw new ApiException(HttpStatus.BAD_REQUEST, "昵称需为 1 至 20 个字");
        if (request.birthday() != null && request.birthday().isBefore(LocalDate.of(1900, 1, 1))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "生日不能早于 1900 年");
        }
        String oldAvatar = account.avatarUrl;
        String value = request.avatarUrl() == null ? "" : request.avatarUrl().strip();
        String newAvatar = oldAvatar;
        if (!Objects.equals(value, oldAvatar == null ? "" : oldAvatar)) {
            if (value.isEmpty()) newAvatar = null;
            else if (value.startsWith("data:image/")) newAvatar = avatars.store(value);
            else throw new ApiException(HttpStatus.BAD_REQUEST, "请通过头像选择按钮上传图片");
        }
        // 数据库提交成功后才删除旧图；事务回滚则删除本次新上传的图。
        // 避免数据库写入失败时，页面原本使用的头像被提前删除。
        if (!Objects.equals(oldAvatar, newAvatar)) {
            String savedAvatar = newAvatar;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status == STATUS_COMMITTED) avatars.remove(oldAvatar);
                    else avatars.remove(savedAvatar);
                }
            });
        }
        account.nickname = nickname;
        account.avatarUrl = newAvatar;
        account.gender = request.gender();
        account.birthday = request.birthday();
        account.region = request.region().strip();
        account.signature = request.signature().strip();
        account.profileUpdatedAt = Instant.now();
        accounts.saveAndFlush(account);
        return AuthDtos.UserView.of(account);
    }
}
