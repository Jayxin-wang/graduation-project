import { goLogin, requireBuyer, requireFarmer, requireLogin, restoreSession } from '../../services/auth';
import { getStoredUser, getToken, SessionUser } from '../../stores/session';
import { cartLines, readShop, syncAccountData, syncCatalog } from '../../stores/shop';
import { buyerOrderTabs, getOrderCounts, OrderCounts } from '../../services/orders';

function ageFromBirthday(birthday?: string | null) {
  if (!birthday) return '年龄未设置';
  const date = new Date(birthday);
  if (Number.isNaN(date.getTime())) return '年龄未设置';
  const now = new Date();
  let age = now.getFullYear() - date.getFullYear();
  const month = now.getMonth() - date.getMonth();
  if (month < 0 || (month === 0 && now.getDate() < date.getDate())) age--;
  return age > 0 && age < 130 ? `${age}岁` : '年龄未设置';
}

Page({
  data: {
    user: null as SessionUser | null, checking: false, retry: false,
    genderLabel: '性别保密', ageLabel: '年龄未设置',
    orderStatuses: [] as { key: string; label: string; filter: string; icon: string; count: number; active: boolean }[],
    shortcuts: [] as { key: string; label: string; description: string; icon: string; count: number }[]
  },
  onShow() { return this.refresh(); },
  onPullDownRefresh() { return this.refresh().finally(() => wx.stopPullDownRefresh()); },
  generation: 0,
  async refresh() {
    const generation = ++this.generation;
    const token = getToken();
    const user = getStoredUser();
    this.setData({ user, checking: !!token, retry: false });
    this.refreshPanels(user);
    if (!token) return;
    try {
      const user = await restoreSession();
      if (generation !== this.generation || (getToken() && getToken() !== token)) return;
      this.setData({ user, checking: false });
      this.refreshPanels(user);
      if (user) {
        const [counts, synced, catalogSynced] = await Promise.all([getOrderCounts().catch(() => null), syncAccountData(), syncCatalog()]);
        if (generation !== this.generation || (getToken() && getToken() !== token)) return;
        this.refreshPanels(getStoredUser(), Number(getStoredUser()?.id) === counts?.buyerId ? counts : null);
        this.setData({ user: getStoredUser(), retry: !!getToken() && (!counts || !synced || !catalogSynced) });
      } else wx.showToast({ title: '登录已过期，请重新登录', icon: 'none' });
    } catch {
      if (generation !== this.generation) return;
      this.setData({ user: getStoredUser(), checking: false, retry: !!getToken() });
      this.refreshPanels(getStoredUser());
    }
  },
  refreshPanels(user: SessionUser | null, counts: OrderCounts | null = null) {
    const genderLabel = user?.gender === 'male' ? '♂ 男' : user?.gender === 'female' ? '♀ 女' : '性别保密';
    const shop = readShop();
    this.setData({
      genderLabel, ageLabel: ageFromBirthday(user?.birthday),
      orderStatuses: [
        { key: 'unpaid', label: '待付款', filter: '待付款', icon: 'unpaid', count: counts?.unpaid || 0, active: false },
        { key: 'unshipped', label: '待发货', filter: '待发货', icon: 'unshipped', count: counts?.unshipped || 0, active: false },
        { key: 'unreceived', label: '待收货', filter: '待收货', icon: 'unreceived', count: counts?.unreceived || 0, active: false },
        { key: 'unreviewed', label: '待评价', filter: '待评价', icon: 'unreviewed', count: counts?.unreviewed || 0, active: false },
        { key: 'afterSale', label: '退款/售后', filter: '退款/售后', icon: 'afterSale', count: counts?.afterSale || 0, active: false }
      ],
      shortcuts: [
        { key: 'favorites', label: '我的收藏', description: '留住喜欢的时令好物', icon: 'heart', count: shop.products.filter(product => shop.favorites.includes(product.id)).length },
        { key: 'cart', label: '购物袋', description: '挑选的好物，都在这里', icon: 'bag', count: cartLines(shop).reduce((sum, line) => sum + line.quantity, 0) },
        { key: 'address', label: '收货地址', description: '为每一份新鲜安排去处', icon: 'address', count: 0 }
      ]
    });
  },
  login: goLogin,
  goPage(event: TapEvent) {
    if (requireLogin()) wx.navigateTo({ url: event.currentTarget.dataset.url });
  },
  goSettings() {
    if (requireLogin()) wx.navigateTo({ url: '/pages/settings/index' });
  },
  goProfileEdit() {
    if (requireLogin()) wx.navigateTo({ url: '/pages/profile-edit/index' });
  },
  goShortcut(event: TapEvent) {
    if (!requireBuyer()) return;
    const key = event.currentTarget.dataset.key;
    if (key === 'cart') { wx.switchTab({ url: '/pages/cart/index' }); return; }
    if (key === 'favorites') { wx.navigateTo({ url: '/pages/favorites/index' }); return; }
    if (key === 'address') wx.navigateTo({ url: '/pages/address/index' });
  },
  goFarmer() {
    if (requireFarmer()) wx.navigateTo({ url: '/pages/farmer/index' });
  },
  goOrders(event: TapEvent) {
    if (!requireBuyer()) return;
    const tab = buyerOrderTabs.indexOf(event.currentTarget.dataset.tab);
    wx.navigateTo({ url: '/pages/orders/index' + (tab > 0 ? `?tab=${tab}` : '') });
  }
});
