package com.hefengji.shopping;

import com.hefengji.auth.*;
import com.hefengji.catalog.ProductRepository;
import com.hefengji.catalog.ShopProduct;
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
    private Account lockOwner(AuthDtos.UserView user, Long expectedId) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        if (!user.id().equals(expectedId)) throw new ApiException(HttpStatus.CONFLICT, "登录账号已变化，请刷新后重试");
        return accounts.lockProfileById(user.id()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
    }
    @Transactional(readOnly = true)
    public ShoppingDtos.FavoriteResponse favoriteList(AuthDtos.UserView user) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        return new ShoppingDtos.FavoriteResponse(user.id(), favorites.findByUser_IdOrderByCreatedAtDesc(user.id()).stream().map(item -> item.productId).toList(), Instant.now());
    }
    @Transactional
    public ShoppingDtos.FavoriteResponse replaceFavorites(AuthDtos.UserView user, ShoppingDtos.UpdateRequest request) {
        Account owner = lockOwner(user, request.expectedUserId());
        Set<String> saved = new HashSet<>(favoriteList(user).favoriteIds());
        if (request.expectedFavorites() != null && !saved.equals(new HashSet<>(request.expectedFavorites()))) {
            throw new ApiException(HttpStatus.CONFLICT, "收藏已在其他页面变更，请刷新后重试");
        }
        List<String> ids = request.items().stream().map(ShoppingDtos.ItemRequest::productId).distinct().toList();
        // 旧收藏可保留到商品重新上架，不能因此阻塞其他商品的收藏或取消。
        validateProducts(ids.stream().filter(id -> !saved.contains(id)).toList(), null);
        favorites.deleteByUser_Id(user.id());
        Instant now = Instant.now();
        for (String id : ids) { FavoriteItem item = new FavoriteItem(); item.user = owner; item.productId = id; item.createdAt = now; favorites.save(item); }
        favorites.flush();
        return favoriteList(user);
    }
    @Transactional
    public ShoppingDtos.CartResponse cartList(AuthDtos.UserView user) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
        accounts.lockProfileById(user.id())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录"));
        return cartForLockedOwner(user);
    }
    private ShoppingDtos.CartResponse cartForLockedOwner(AuthDtos.UserView user) {
        Map<String, ShoppingDtos.CartItem> result = new LinkedHashMap<>();
        List<CartItem> stored = cart.findByUser_IdOrderByUpdatedAtDesc(user.id());
        Map<String, ShopProduct> byId = new HashMap<>();
        products.findAllById(stored.stream().map(CartItem::productId).toList()).forEach(p -> byId.put(p.id(), p));
        for (CartItem item : stored) {
            ShopProduct product = byId.get(item.productId);
            if (product != null && user.id().equals(product.ownerId())) {
                cart.delete(item);
                continue;
            }
            // 公开目录不会列出下架/待审商品，不能让不可见的勾选项阻塞整袋结算。
            // 保留数量，重新上架后由买家主动勾选。与下单共用账号行锁和持久化勾选状态。
            if (product == null || !onSale(product)) item.selected = false;
            result.put(item.productId, new ShoppingDtos.CartItem(item.quantity, item.selected));
        }
        return new ShoppingDtos.CartResponse(user.id(), result, Instant.now());
    }
    @Transactional
    public ShoppingDtos.CartResponse replaceCart(AuthDtos.UserView user, ShoppingDtos.UpdateRequest request) {
        // 与下单共用用户行锁，避免下单时另一请求把已结算商品重新写回购物袋。
        Account owner = lockOwner(user, request.expectedUserId());
        Map<String, ShoppingDtos.CartItem> current = cartForLockedOwner(user).items();
        if (request.expectedCart() != null && !current.equals(request.expectedCart())) {
            throw new ApiException(HttpStatus.CONFLICT, "购物车已在其他页面变更，请刷新后重试");
        }
        Map<String, ShoppingDtos.ItemRequest> unique = new LinkedHashMap<>();
        for (ShoppingDtos.ItemRequest item : request.items()) unique.put(item.productId(), item);
        // 仅放行数据库中原样保留的未勾选行，新增、改量或重新勾选仍须校验可售状态。
        validateProducts(unique.values().stream().filter(input -> {
            var previous = current.get(input.productId());
            return previous == null || previous.selected() || !Boolean.FALSE.equals(input.selected())
                    || !Objects.equals(previous.quantity(), input.quantity());
        }).map(ShoppingDtos.ItemRequest::productId).toList(), user.id());
        cart.deleteByUser_Id(user.id());
        Instant now = Instant.now();
        for (ShoppingDtos.ItemRequest input : unique.values()) {
            if (input.quantity() == null || input.quantity() < 1) continue;
            CartItem item = new CartItem(); item.user = owner; item.productId = input.productId(); item.quantity = input.quantity(); item.selected = input.selected() == null || input.selected(); item.updatedAt = now; cart.save(item);
        }
        cart.flush();
        return cartForLockedOwner(user);
    }
    private static boolean onSale(ShopProduct product) {
        return product.published() && "APPROVED".equals(product.approvalStatus());
    }
    private void validateProducts(Collection<String> ids, Long buyerId) {
        for (String id : ids) {
            if (id == null || id.length() > 48) throw new ApiException(HttpStatus.BAD_REQUEST, "商品不存在或已下架");
            var product = products.findById(id)
                    .filter(ShoppingService::onSale)
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "商品不存在或已下架"));
            if (buyerId != null && buyerId.equals(product.ownerId())) {
                throw new ApiException(HttpStatus.CONFLICT, "农户不能购买自己的商品");
            }
        }
    }
    @Transactional
    public void deleteForUser(Long userId) { favorites.deleteByUser_Id(userId); cart.deleteByUser_Id(userId); favorites.flush(); cart.flush(); }
}
