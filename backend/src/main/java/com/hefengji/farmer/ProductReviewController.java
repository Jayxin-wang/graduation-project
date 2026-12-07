package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.concurrent.TimeUnit;

@RestController
public class ProductReviewController {
    private final ProductReviewService service;
    public ProductReviewController(ProductReviewService service) { this.service = service; }
    @GetMapping("/api/products/{productId}/reviews")
    ReviewDtos.Page list(@PathVariable String productId, @RequestParam(defaultValue = "false") boolean withImages,
                         @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return service.publicPage(productId, withImages, page, size);
    }
    @GetMapping("/api/orders/{orderId}/reviews")
    ReviewDtos.OwnList own(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long orderId) { return service.own(user, orderId); }
    @PostMapping("/api/orders/{orderId}/items/{itemId}/review")
    ResponseEntity<ReviewDtos.Created> submit(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long orderId,
                                             @PathVariable Long itemId, @Valid @RequestBody ReviewDtos.Input input) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.submit(user, orderId, itemId, input));
    }
    @PostMapping("/api/orders/{orderId}/items/{itemId}/review-images")
    ReviewDtos.Uploaded upload(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long orderId, @PathVariable Long itemId,
                               @RequestParam Long expectedUserId, @RequestParam MultipartFile file) {
        return service.upload(user, orderId, itemId, expectedUserId, file);
    }
    @DeleteMapping("/api/orders/{orderId}/items/{itemId}/review-images")
    ResponseEntity<Void> removeImage(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long orderId, @PathVariable Long itemId,
                                     @RequestParam Long expectedUserId, @RequestParam String url) {
        service.removePendingImage(user, orderId, itemId, expectedUserId, url); return ResponseEntity.noContent().build();
    }
    @GetMapping("/api/review-images/{filename}")
    ResponseEntity<byte[]> image(@PathVariable String filename) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
                .header("X-Content-Type-Options", "nosniff").body(service.publicImage(filename));
    }
}