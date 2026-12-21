package com.hefengji.auth;

import com.hefengji.farmer.FarmerDtos;
import com.hefengji.farmer.FarmerService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 小程序使用 Bearer 会话提交和查询农户入驻申请；字段与网页版共用。 */
@RestController
@RequestMapping("/api/auth/mini-farmer-application")
class MiniFarmerApplicationController {
    private final FarmerService farmers;

    MiniFarmerApplicationController(FarmerService farmers) { this.farmers = farmers; }

    @GetMapping
    FarmerDtos.ApplicationResponse mine(@AuthenticationPrincipal AuthDtos.UserView user) {
        return new FarmerDtos.ApplicationResponse(farmers.myApplication(user.id()));
    }

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    FarmerDtos.ImageUploadResponse uploadImage(@AuthenticationPrincipal AuthDtos.UserView user,
                                               @RequestPart("file") MultipartFile file) {
        return farmers.uploadApplicationImage(user.id(), file);
    }

    @PostMapping
    FarmerDtos.ApplicationResponse apply(@AuthenticationPrincipal AuthDtos.UserView user,
                                         @Valid @RequestBody FarmerDtos.ApplyRequest body) {
        return new FarmerDtos.ApplicationResponse(farmers.apply(user.id(), body));
    }
}
