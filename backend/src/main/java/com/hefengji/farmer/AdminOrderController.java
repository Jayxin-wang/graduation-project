package com.hefengji.farmer;

import jakarta.validation.Valid;
import com.hefengji.admin.AdminDtos;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** /api/admin/** 由 Spring Security 强制校验管理员身份；买家不能执行发货。 */
@RestController
@RequestMapping("/api/admin/orders")
public class AdminOrderController {
    private final ShopOrderService service;
    public AdminOrderController(ShopOrderService service) { this.service = service; }
    @GetMapping
    OrderDtos.PageView list(@RequestParam(defaultValue = "OFFICIAL") String source,
                           @RequestParam(defaultValue = "ALL") String status,
                           @RequestParam(defaultValue = "0") int page,
                           @RequestParam(defaultValue = "10") int size) { return service.platformOrders(source, status, page, size); }
    @PostMapping("/{id}/intervention")
    OrderDtos.InterventionView intervene(@AuthenticationPrincipal AdminDtos.AdminView admin, @PathVariable Long id,
                                         @Valid @RequestBody OrderDtos.InterventionRequest body) { return service.intervene(admin, id, body); }
    @PostMapping("/{id}/shipment")
    OrderDtos.OrderView ship(@PathVariable Long id, @Valid @RequestBody OrderDtos.ShipmentRequest body) { return service.shipPlatformOrder(id, body); }
    @PatchMapping("/items/{itemId}/shipment")
    OrderDtos.OrderView shipItem(@PathVariable Long itemId, @Valid @RequestBody OrderDtos.ShipmentRequest body) { return service.shipPlatformItem(itemId, body); }
}
