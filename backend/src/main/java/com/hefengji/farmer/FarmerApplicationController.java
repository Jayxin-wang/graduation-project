package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import com.hefengji.auth.RequestLimiter;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.time.Duration;

/** 普通用户提交或查看自己的农户入驻申请。 */
@RestController
@RequestMapping("/api/account/farmer-application")
public class FarmerApplicationController {
    private final FarmerService service;
    private final RequestLimiter limiter;
    public FarmerApplicationController(FarmerService service, RequestLimiter limiter) {
        this.service = service;
        this.limiter = limiter;
    }
    @GetMapping FarmerDtos.ApplicationResponse mine(@AuthenticationPrincipal AuthDtos.UserView user) {
        return new FarmerDtos.ApplicationResponse(service.myApplication(user.id()));
    }
    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    FarmerDtos.ImageUploadResponse uploadImage(@AuthenticationPrincipal AuthDtos.UserView user,
                                               @RequestPart("file") MultipartFile file) {
        // 两组材料最多共 16 张，保留原有额度以兼容旧版上传及失败重试。
        limiter.check("farmer-application-images:" + user.id(), 60, Duration.ofMinutes(10));
        return service.uploadApplicationImage(user.id(), file);
    }
    /** 只操作登录账号；客户端不能通过传入其他用户编号放弃他人的身份。 */
    @PostMapping("/withdraw")
    FarmerDtos.IdentityChangeResponse withdraw(@AuthenticationPrincipal AuthDtos.UserView user,
                                               @Valid @RequestBody FarmerDtos.WithdrawIdentityRequest body) {
        return service.withdrawIdentity(user, body);
    }
    @PostMapping FarmerDtos.ApplicationResponse apply(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody FarmerDtos.ApplyRequest body) {
        return new FarmerDtos.ApplicationResponse(service.apply(user.id(), body));
    }
}
