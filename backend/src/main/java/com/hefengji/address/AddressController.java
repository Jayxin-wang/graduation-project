package com.hefengji.address;

import com.hefengji.auth.AuthDtos;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 收货地址 REST 接口；权限、登录 Cookie、CSRF 沿用商城统一安全过滤链。 */
@RestController
@RequestMapping("/api/addresses")
public class AddressController {
    private final AddressService service;
    public AddressController(AddressService service) { this.service = service; }
    @GetMapping
    AddressDtos.AddressList list(@AuthenticationPrincipal AuthDtos.UserView user) { return service.list(user); }
    @PostMapping
    AddressDtos.AddressList create(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody AddressDtos.SaveRequest body) {
        return service.save(user, null, body);
    }
    @PutMapping("/{id}")
    AddressDtos.AddressList update(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id,
                                 @Valid @RequestBody AddressDtos.SaveRequest body) { return service.save(user, id, body); }
    @PatchMapping("/{id}/default")
    AddressDtos.AddressList makeDefault(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id,
                                      @Valid @RequestBody AddressDtos.OwnerRequest body) { return service.makeDefault(user, id, body); }
    @DeleteMapping("/{id}")
    AddressDtos.AddressList delete(@AuthenticationPrincipal AuthDtos.UserView user, @PathVariable Long id,
                                 @Valid @RequestBody AddressDtos.OwnerRequest body) { return service.delete(user, id, body); }
}
