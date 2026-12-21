package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 农户管理面板接口；Spring Security 已要求当前请求具备 ROLE_FARMER。 */
@RestController
@RequestMapping("/api/farmer")
public class FarmerController {
    private final FarmerService service;
    public FarmerController(FarmerService service) { this.service = service; }

    @GetMapping("/products")
    FarmerDtos.ProductPageView products(@AuthenticationPrincipal AuthDtos.UserView user,
                                                         @RequestParam(defaultValue = "0") int page,
                                                         @RequestParam(defaultValue = "10") int size) { return service.myProducts(user.id(), page, size); }
    /** 每次上传一张，表单最多保存八张；先返回地址，再随商品一次提交。 */
    @PostMapping(value = "/products/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    FarmerDtos.ImageUploadResponse uploadProductImage(@AuthenticationPrincipal AuthDtos.UserView user, @RequestParam("file") MultipartFile file) {
        return service.uploadProductImage(user.id(), file);
    }
    @PostMapping("/products")
    FarmerDtos.ProductView createProduct(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody FarmerDtos.ProductRequest body) { return service.createProduct(user.id(), body); }
    @PutMapping("/products/{id}")
    FarmerDtos.ProductView updateProduct(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable String id, @Valid @RequestBody FarmerDtos.ProductRequest body) { return service.updateProduct(user.id(), id, body); }
    // 小程序使用 wx.request 支持的方法，已有 Web 客户端仍使用 PATCH。
    @RequestMapping(path = "/products/{id}/publication", method = {RequestMethod.PUT, RequestMethod.PATCH})
    FarmerDtos.ProductView publish(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable String id, @Valid @RequestBody FarmerDtos.PublicationRequest body) { return service.publish(user.id(), id, body.published()); }

    @GetMapping("/orders")
    FarmerDtos.PageView<FarmerDtos.OrderView> orders(@AuthenticationPrincipal AuthDtos.UserView user, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) { return service.orders(user.id(), page, size); }
    @GetMapping("/orders/groups")
    FarmerDtos.ShipmentGroupPageView orderGroups(@AuthenticationPrincipal AuthDtos.UserView user, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) { return service.shipmentGroups(user.id(), page, size); }
    @RequestMapping(path = "/orders/{id}/shipment", method = {RequestMethod.POST, RequestMethod.PATCH})
    FarmerDtos.OrderView ship(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody FarmerDtos.ShipmentRequest body) { return service.ship(user.id(), id, body); }
    @RequestMapping(path = "/orders/{id}/shipment-group", method = {RequestMethod.POST, RequestMethod.PATCH})
    FarmerDtos.ShipmentGroupView shipGroup(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody FarmerDtos.ShipmentRequest body) { return service.shipGroup(user.id(), id, body); }

    @GetMapping("/comments")
    FarmerDtos.PageView<FarmerDtos.CommentView> comments(@AuthenticationPrincipal AuthDtos.UserView user, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) { return service.comments(user.id(), page, size); }
    @PutMapping("/comments/{id}/reply")
    FarmerDtos.CommentView reply(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody FarmerDtos.ReplyRequest body) { return service.reply(user.id(), id, body); }

    @GetMapping("/statistics")
    FarmerDtos.Statistics statistics(@AuthenticationPrincipal AuthDtos.UserView user) { return service.statistics(user.id()); }
    @GetMapping("/profile")
    FarmerDtos.FarmerProfileView profile(@AuthenticationPrincipal AuthDtos.UserView user) {
        return service.farmerProfile(user.id());
    }
    @PutMapping("/profile")
    FarmerDtos.FarmerProfileUpdateResponse profile(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody FarmerDtos.FarmerProfileRequest body) {
        return service.updateProfile(user.id(), body);
    }
}
