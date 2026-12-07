package com.hefengji.admin;

import com.hefengji.auth.*;
import com.hefengji.catalog.*;
import com.hefengji.farmer.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.time.Instant;

/** 后台入口：除 login 外，/api/admin/** 统一由 Spring Security 强制 ROLE_ADMIN。 */
@RestController @RequestMapping("/api/admin")
public class AdminController {
    private final AdminAuthService auth;
    private final AdminSessionService sessions;
    private final CatalogService catalog;
    private final MemberDirectory members;
    private final CookieCsrfTokenRepository csrf;
    private final SessionService memberSessions;
    private final FarmerService farmers;
    private final ProductImageStorage productImages;
    public AdminController(AdminAuthService auth, AdminSessionService sessions, CatalogService catalog, MemberDirectory members, CookieCsrfTokenRepository csrf, SessionService memberSessions, FarmerService farmers, ProductImageStorage productImages) {
        this.auth = auth; this.sessions = sessions; this.catalog = catalog; this.members = members; this.csrf = csrf; this.memberSessions = memberSessions; this.farmers = farmers; this.productImages = productImages;
    }
    @PostMapping("/login")
    public AdminDtos.AdminResponse login(@Valid @RequestBody AdminDtos.LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        AdminAccount account = auth.login(body, request.getRemoteAddr());
        // 管理员登录与普通用户登录互斥：先撤销同一浏览器的用户凭证。
        memberSessions.logout(request, response);
        sessions.create(account, body.remember(), request, response); csrf.saveToken(null, request, response);
        return new AdminDtos.AdminResponse(AdminDtos.AdminView.of(account));
    }
    @GetMapping("/me") public AdminDtos.AdminResponse me(@AuthenticationPrincipal AdminDtos.AdminView admin) { return new AdminDtos.AdminResponse(admin); }
    @PostMapping("/logout") public AuthDtos.MessageResponse logout(HttpServletRequest request, HttpServletResponse response) {
        sessions.logout(request, response);
        // 后台退出也清理可能遗留的普通用户凭证，避免前台继续显示旧账号。
        memberSessions.logout(request, response);
        csrf.saveToken(null, request, response); return new AuthDtos.MessageResponse("已退出后台");
    }
    @GetMapping("/overview") public AdminDtos.Overview overview() {
        return new AdminDtos.Overview(catalog.productCount(), catalog.publishedCount(), members.memberCount(), members.activeSessions(), Instant.now());
    }
    @GetMapping("/products") public CatalogDtos.PageView<CatalogDtos.ProductView> products(
            @RequestParam(defaultValue = "") String keyword, @RequestParam(defaultValue = "") String category,
            @RequestParam(required = false) Boolean published, @RequestParam(defaultValue = "") String source,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return catalog.list(keyword, category, published, source, page, size);
    }
    @PostMapping(value = "/products/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FarmerDtos.ImageUploadResponse uploadProductImage(@AuthenticationPrincipal AdminDtos.AdminView admin, @RequestParam("file") MultipartFile file) {
        return new FarmerDtos.ImageUploadResponse(productImages.storeAdmin(admin.id(), file));
    }
    @PostMapping("/products") public CatalogDtos.ProductView create(@AuthenticationPrincipal AdminDtos.AdminView admin, @Valid @RequestBody CatalogDtos.ProductInput body) { return catalog.save(null, body, admin.id()); }
    @PutMapping("/products/{id}") public CatalogDtos.ProductView update(@PathVariable String id, @AuthenticationPrincipal AdminDtos.AdminView admin, @Valid @RequestBody CatalogDtos.ProductInput body) { return catalog.save(id, body, admin.id()); }
    public record PublishRequest(@NotNull Boolean published) {}
    @PatchMapping("/products/{id}/publication") public CatalogDtos.ProductView publish(@PathVariable String id, @Valid @RequestBody PublishRequest body) { return catalog.publish(id, body.published()); }
    @PatchMapping("/products/{id}/approval") public CatalogDtos.ProductView approveProduct(@PathVariable String id, @Valid @RequestBody CatalogDtos.ProductReviewInput body) { return catalog.approve(id, body.published(), body.note()); }
    @DeleteMapping("/products/{id}") public AuthDtos.MessageResponse delete(@PathVariable String id) { catalog.delete(id); return new AuthDtos.MessageResponse("商品已删除"); }
    @GetMapping("/members") public CatalogDtos.PageView<MemberDirectory.Member> members(
            @RequestParam(defaultValue = "") String keyword, @RequestParam(defaultValue = "") String type,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return members.list(keyword, type, page, size);
    }
    @PatchMapping("/members/{id}/farmer-status")
    public FarmerDtos.IdentityChangeResponse revokeFarmer(@PathVariable Long id,
            @Valid @RequestBody FarmerDtos.RevokeIdentityRequest body, @AuthenticationPrincipal AdminDtos.AdminView admin) {
        return farmers.revokeIdentity(id, admin.id(), body.note());
    }
    @GetMapping("/content") public CatalogDtos.ContentView content() { return catalog.settings(); }
    @PutMapping("/content") public CatalogDtos.ContentView saveContent(@Valid @RequestBody CatalogDtos.ContentInput body) { return catalog.saveSettings(body); }
    @GetMapping("/farmer-applications") public FarmerDtos.PageView<FarmerDtos.ApplicationView> farmerApplications(@RequestParam(defaultValue = "") String status, @RequestParam(defaultValue = "") String keyword, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) { return farmers.applications(status, keyword, page, size); }
    @PatchMapping("/farmer-applications/{id}") public FarmerDtos.ApplicationView reviewFarmer(@PathVariable Long id, @Valid @RequestBody FarmerDtos.ReviewRequest body, @AuthenticationPrincipal AdminDtos.AdminView admin) { return farmers.review(id, admin.id(), body); }
    @GetMapping("/comments") public FarmerDtos.PageView<FarmerDtos.CommentView> comments(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) { return farmers.adminComments(page, size); }
    @PutMapping("/comments/{id}/reply") public FarmerDtos.CommentView replyComment(@PathVariable Long id, @Valid @RequestBody FarmerDtos.ReplyRequest body) { return farmers.adminReply(id, body); }
}

