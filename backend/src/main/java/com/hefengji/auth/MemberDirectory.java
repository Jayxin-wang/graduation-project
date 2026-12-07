package com.hefengji.auth;

import com.hefengji.catalog.CatalogDtos;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** 管理员只读用户目录；明确映射安全字段，不把 Account 实体或密码摘要序列化给客户端。 */
@Service
public class MemberDirectory {
    private final AccountRepository accounts;
    private final LoginSessionRepository sessions;
    public MemberDirectory(AccountRepository accounts, LoginSessionRepository sessions) { this.accounts = accounts; this.sessions = sessions; }
    // 只返回列表展示所需的身份字段，密码摘要和登录凭证不进入响应。
    public record Member(Long id, String phone, String nickname, String avatarUrl, Instant createdAt,
                         String role, String farmerStatus) {}
    @Transactional(readOnly = true)
    public CatalogDtos.PageView<Member> list(String keyword, String type, int page, int size) {
        validateQuery(page, size, keyword);
        if (!java.util.Set.of("", "USER", "FARMER").contains(type)) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "请选择有效的用户身份");
        }
        var result = accounts.searchMembers(keyword.trim(), type, PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id"))));
        return new CatalogDtos.PageView<>(result.stream().map(a -> new Member(a.id, a.phone, a.nickname, a.avatarUrl, a.createdAt, a.role(), a.farmerStatus())).toList(), result.getTotalElements(), page, size);
    }
    private void validateQuery(int page, int size, String keyword) {
        com.hefengji.catalog.CatalogService.validatePage(page, size);
        if (keyword.length() > 80) throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "关键词过长");
    }
    public long memberCount() { return accounts.count(); }
    public long activeSessions() { return sessions.countByExpiresAtAfter(Instant.now()); }
}

