import { requireBuyer } from '../services/auth';
import { changeCart, flushCart, toggleFavorite } from '../stores/shop';
import { getStoredUser } from '../stores/session';

export function openProduct(event: ProductEvent) {
  openProductById(event.detail.id);
}

export function openProductById(id: string) {
  const url = `/pages/product-detail/index?id=${encodeURIComponent(id)}`;
  // 连续浏览推荐时给结算和地址选择保留两层页面。
  if (getCurrentPages().length >= 8) wx.redirectTo({ url });
  else wx.navigateTo({ url });
}

export function openAllProducts() {
  const state = getApp<AppState>().globalData;
  state.showAllProducts = true;
  wx.switchTab({
    url: '/pages/category/index',
    fail: () => {
      state.showAllProducts = false;
      wx.showToast({ title: '暂时无法打开分类页', icon: 'none' });
    }
  });
}

export async function favorite(id: string, refresh: () => void) {
  if (!requireBuyer()) return;
  const saved = toggleFavorite(id);
  refresh();
  const liked = await saved;
  // 冲突时缓存已改回服务器数据，商品卡片也要随之复原。
  refresh();
  if (liked !== undefined) wx.showToast({ title: liked ? '已收藏' : '已取消收藏', icon: 'none' });
}

export async function addToCart(id: string, quantity = 1, refresh?: () => void) {
  if (!requireBuyer()) return;
  const ownerId = getStoredUser()?.id;
  if (!changeCart(id, quantity)) { wx.showToast({ title: '商品已下架或库存不足', icon: 'none' }); return; }
  refresh?.();
  try {
    await flushCart();
    if (ownerId === getStoredUser()?.id) wx.showToast({ title: '已加入购物车', icon: 'none' });
  } catch { /* 保存失败时由购物车提示并重新加载。 */ }
  finally { refresh?.(); }
}
