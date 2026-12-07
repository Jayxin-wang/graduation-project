package com.hefengji.shopping;

import com.hefengji.auth.*;
import com.hefengji.catalog.ProductRepository;
import com.hefengji.address.AddressRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

/** 按当前登录用户读写收藏和购物袋；客户端只提交商品编号和数量，价格由商品表管理。 */
@Service
public class ShoppingService {
    private final AccountRepository accounts;
    private final ProductRepository products;
    private final FavoriteItemRepository favorites;
    private final CartItemRepository cart;
    public ShoppingService(AccountRepository accounts, ProductRepository products, FavoriteItemRepository favorites, CartItemRepository cart) {
        this.accounts = accounts; this.products = products; this.favorites = favorites; this.cart = cart;
    }
    private Account owner(AuthDtos.UserView user, Long expectedId) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        if (!user.id().equals(expectedId)) throw new ApiException(HttpStatus.CONFLICT, "登录账号已变化，请刷新后重试");
        return accounts.findById(user.id()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
    }
    @Transactional(readOnly = true)
    public ShoppingDtos.FavoriteResponse favoriteList(AuthDtos.UserView user) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        return new ShoppingDtos.FavoriteResponse(user.id(), favorites.findByUser_IdOrderByCreatedAtDesc(user.id()).stream().map(item -> item.productId).toList(), Instant.now());
    }
    @Transactional
    public ShoppingDtos.FavoriteResponse replaceFavorites(AuthDtos.UserView user, ShoppingDtos.UpdateRequest request) {
        Account owner = owner(user, request.expectedUserId());
        List<String> ids = request.items().stream().map(ShoppingDtos.ItemRequest::productId).distinct().toList();
        validateProducts(ids);
        favorites.deleteByUser_Id(user.id());
        Instant now = Instant.now();
        for (String id : ids) { FavoriteItem item = new FavoriteItem(); item.user = owner; item.productId = id; item.createdAt = now; favorites.save(item); }
        favorites.flush();
        return favoriteList(user);
    }
    @Transactional
    public ShoppingDtos.CartResponse cartList(AuthDtos.UserView user) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        Account owner = accounts.lockProfileById(user.id())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
        Map<String, ShoppingDtos.CartItem> result = new LinkedHashMap<>();
        List<CartItem> stored = cart.findByUser_IdOrderByUpdatedAtDesc(user.id());
        Set<String> ownProductIds = products.findAllById(stored.stream().map(CartItem::productId).toList()).stream()
                .filter(product -> user.id().equals(product.ownerId()))
                .map(product -> product.id())
                .collect(java.util.stream.Collectors.toSet());
        // 兼容限制生效前遗留的自家商品购物袋记录：读取时清掉，避免再次显示或参与结算。
        for (CartItem item : stored) {
            if (ownProductIds.contains(item.productId)) cart.delete(item);
            else result.put(item.productId, new ShoppingDtos.CartItem(item.quantity, item.selected));
        }
        if (!ownProductIds.isEmpty()) cart.flush();
        return new ShoppingDtos.CartResponse(user.id(), result, Instant.now());
    }
    @Transactional
    public ShoppingDtos.CartResponse replaceCart(AuthDtos.UserView user, ShoppingDtos.UpdateRequest request) {
        owner(user, request.expectedUserId());
        // 与下单共用用户行锁，避免下单时另一请求把已结算商品重新写回购物袋。
        Account owner = accounts.lockProfileById(user.id()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "请重新登录"));
        Map<String, ShoppingDtos.ItemRequest> unique = new LinkedHashMap<>();
        for (ShoppingDtos.ItemRequest item : request.items()) unique.put(item.productId(), item);
        validateProducts(unique.keySet(), user.id());
        cart.deleteByUser_Id(user.id());
        Instant now = Instant.now();
        for (ShoppingDtos.ItemRequest input : unique.values()) {
            if (input.quantity() == null || input.quantity() < 1) continue;
            CartItem item = new CartItem(); item.user = owner; item.productId = input.productId(); item.quantity = input.quantity(); item.selected = input.selected() == null || input.selected(); item.updatedAt = now; cart.save(item);
        }
        cart.flush();
        return cartList(user);
    }
    private void validateProducts(Collection<String> ids) {
        validateProducts(ids, null);
    }
    private void validateProducts(Collection<String> ids, Long buyerId) {
        for (String id : ids) {
            if (id == null || id.length() > 48) throw new ApiException(HttpStatus.BAD_REQUEST, "商品不存在或已下架");
            var product = products.findById(id)
                    .filter(value -> value.published() && "APPROVED".equals(value.approvalStatus()))
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "商品不存在或已下架"));
            if (buyerId != null && buyerId.equals(product.ownerId())) {
                throw new ApiException(HttpStatus.CONFLICT, "农户不能购买自己的商品");
            }
        }
    }
    @Transactional
    public void deleteForUser(Long userId) { favorites.deleteByUser_Id(userId); cart.deleteByUser_Id(userId); favorites.flush(); cart.flush(); }
}
