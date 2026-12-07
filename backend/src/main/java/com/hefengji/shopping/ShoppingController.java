package com.hefengji.shopping;

import com.hefengji.auth.AuthDtos;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** 收藏和购物袋接口：只允许普通用户，写入统一经过 CSRF。 */
@RestController
@RequestMapping("/api/shopping")
public class ShoppingController {
    private final ShoppingService service;
    public ShoppingController(ShoppingService service) { this.service = service; }
    @GetMapping("/favorites")
    ShoppingDtos.FavoriteResponse favorites(@AuthenticationPrincipal AuthDtos.UserView user) { return service.favoriteList(user); }
    @PutMapping("/favorites")
    ShoppingDtos.FavoriteResponse saveFavorites(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody ShoppingDtos.UpdateRequest body) { return service.replaceFavorites(user, body); }
    @GetMapping("/cart")
    ShoppingDtos.CartResponse cart(@AuthenticationPrincipal AuthDtos.UserView user) { return service.cartList(user); }
    @PutMapping("/cart")
    ShoppingDtos.CartResponse saveCart(@AuthenticationPrincipal AuthDtos.UserView user, @Valid @RequestBody ShoppingDtos.UpdateRequest body) { return service.replaceCart(user, body); }
}
