package com.hefengji.farmer;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.concurrent.TimeUnit;

/** 商品图供商城访客读取；私有农户身份证明仍使用原 farmer-images 接口及权限。 */
@RestController
public class ProductImageController {
    private final ProductImageStorage images;
    public ProductImageController(ProductImageStorage images) { this.images = images; }

    @GetMapping("/api/product-images/{filename}")
    ResponseEntity<byte[]> image(@PathVariable String filename) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
                .header("X-Content-Type-Options", "nosniff").body(images.read(filename));
    }
}
