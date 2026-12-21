import { Address, Line, loadRemoteAddresses, readShop, selectedCartLines, totalPrice } from '../../stores/shop';
import { requireBuyer } from '../../services/auth';
import { createOrder, UnconfirmedOrder } from '../../services/orders';
import { ApiError } from '../../services/request';
import { getStoredUser } from '../../stores/session';

Page({
  data: {
    lines: [] as Line[], fromCart: false, chosenId: '', address: null as Address | null,
    total: '0.00', ready: false, busy: false, error: '', buyerId: 0, blocked: '' as '' | 'review' | 'reselect'
  },
  addressRequest: 0,
  onLoad(options: { id?: string; quantity?: string; fromCart?: string }) {
    if (!requireBuyer()) return;
    const shop = readShop();
    const fromCart = options.fromCart === '1';
    const lines = fromCart ? selectedCartLines(shop) : [];
    const user = getStoredUser()!;
    if (!fromCart) {
      const product = shop.products.find(item => item.id === options.id && item.status === 'ON_SALE');
      const quantity = Number(options.quantity || 1);
      if (product && product.ownerId !== user.id && Number.isInteger(quantity) && quantity > 0 && quantity <= Math.min(product.stock, 999)) {
        lines.push({ id: product.id, product, quantity });
      }
    }
    this.setData({ buyerId: Number(user.id), lines, fromCart, total: totalPrice(lines) });
  },
  onShow() { return this.refreshAddress(); },
  async refreshAddress() {
    if (!this.data.buyerId || this.data.busy || this.data.blocked) return;
    const task = ++this.addressRequest;
    this.setData({ ready: false, error: '', address: null });
    try {
      if (this.data.buyerId !== Number(getStoredUser()?.id)) throw new Error('账号已切换，请返回重新结算');
      const addresses = await loadRemoteAddresses();
      if (task !== this.addressRequest) return;
      const address = addresses.find(item => item.id === this.data.chosenId) || addresses.find(item => item.isDefault) || addresses[0] || null;
      this.setData({ address, ready: true });
    } catch (error) {
      if (task === this.addressRequest) this.setData({ error: error instanceof Error ? error.message : '收货地址读取失败' });
    }
  },
  chooseAddress() {
    if (this.data.busy || this.data.blocked) return;
    wx.navigateTo({ url: '/pages/address/index?select=1', events: {
      selectedAddress: (chosenId: string) => this.setData({ chosenId })
    } });
  },
  recoverCheckout() {
    if (this.data.blocked === 'review') wx.redirectTo({ url: '/pages/orders/index' });
    else wx.navigateBack({ fail: () => wx.switchTab({ url: this.data.fromCart ? '/pages/cart/index' : '/pages/index/index' }) });
  },
  async submitOrder() {
    const { ready, busy, buyerId, lines, address, fromCart } = this.data;
    if (!ready || busy || !requireBuyer() || !lines.length) return;
    if (!address) { this.chooseAddress(); return; }
    this.setData({ busy: true });
    const goOrders = () => wx.redirectTo({ url: '/pages/orders/index' });
    try {
      const id = await createOrder(buyerId, lines, address, fromCart);
      this.setData({ ready: false });
      wx.redirectTo({ url: `/pages/orders/detail?no=${id}`, fail: goOrders });
    } catch (error) {
      const unknown = error instanceof UnconfirmedOrder;
      const blocked = unknown ? 'review' : error instanceof ApiError && error.status === 409 ? 'reselect' : '';
      this.setData({ busy: false, ready: !blocked, blocked });
      wx.showModal({ title: unknown ? '请核对订单' : '提交失败', content: error instanceof Error ? error.message : '请返回重新结算',
        showCancel: false, confirmText: unknown ? '查看订单' : '知道了', success: () => { if (unknown) goOrders(); } });
    }
  }
});
