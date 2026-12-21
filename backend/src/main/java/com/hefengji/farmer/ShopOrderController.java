package com.hefengji.farmer;

import com.hefengji.auth.AuthDtos;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 所有订单接口按当前登录买家隔离；模拟支付不接入真实支付平台。 */
@RestController
@RequestMapping("/api/orders")
public class ShopOrderController {
    private final ShopOrderService service;
    public ShopOrderController(ShopOrderService service) { this.service = service; }
    @GetMapping("/capabilities")
    OrderDtos.Capabilities capabilities() { return new OrderDtos.Capabilities(true, "mock-orders-v1"); }
    @PostMapping
    OrderDtos.OrderView create(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody OrderDtos.CreateRequest body) { return service.create(user, body); }
    @PostMapping("/buy-now")
    OrderDtos.OrderView buyNow(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody OrderDtos.CreateRequest body) { return service.buyNow(user, body); }
    @GetMapping
    OrderDtos.PageView list(@AuthenticationPrincipal AuthDtos.UserView user, @RequestParam(defaultValue = "ALL") String status,
                            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) { return service.list(user, status, page, size); }
    @GetMapping("/counts")
    OrderDtos.CountsView counts(@AuthenticationPrincipal AuthDtos.UserView user) { return service.counts(user); }
    @GetMapping("/{id}")
    OrderDtos.OrderView detail(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id) { return service.detail(user, id); }
    @PostMapping("/{id}/pay")
    OrderDtos.OrderView pay(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody OrderDtos.ActionRequest body) { return service.pay(user, id, body); }
    @PostMapping("/{id}/cancel")
    OrderDtos.OrderView cancel(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody OrderDtos.ActionRequest body) { return service.cancel(user, id, body); }
    @PutMapping("/{id}/address")
    OrderDtos.OrderView updateAddress(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody OrderDtos.AddressRequest body) { return service.updateAddress(user, id, body); }
    @DeleteMapping("/{id}")
    OrderDtos.DeleteResponse remove(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody OrderDtos.ActionRequest body) { return service.remove(user, id, body); }
    @GetMapping("/{id}/after-sale")
    OrderDtos.AfterSaleView afterSale(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id) { return service.afterSale(user, id); }
    @PostMapping("/{id}/receipt")
    OrderDtos.OrderView receive(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id, @Valid @RequestBody OrderDtos.ReceiptRequest body) { return service.receive(user, id, body); }
}
