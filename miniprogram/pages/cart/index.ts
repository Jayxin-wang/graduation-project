import { goLogin } from '../../services/auth';
import { getStoredUser } from '../../stores/session';
import { cartLines, changeCart, flushCart, Line, readShop, setAllCartSelection, setCartSelection, syncAccountData, syncCatalog, totalPrice } from '../../stores/shop';

Page({
  data: { role: '', lines: [] as (Line & { selected: boolean })[], selectedCount: 0, cartCount: 0, allSelected: false, total: '0.00' },
  onShow() { this.refresh(); return Promise.all([syncCatalog(), syncAccountData()]).then(() => this.refresh()); },
  async onPullDownRefresh() { try { await this.onShow(); } finally { wx.stopPullDownRefresh(); } },
  refreshAfterEdit() {
    this.refresh();
    void flushCart().then(() => this.refresh(), () => this.refresh());
  },
  refresh() {
    const role = getStoredUser()?.role || '';
    const shop = readShop();
    const lines = role ? cartLines(shop).map(line => ({ ...line, selected: shop.selectedCart.includes(line.id) })) : [];
    const selected = lines.filter(line => line.selected);
    const cartCount = lines.reduce((sum, line) => sum + line.quantity, 0);
    this.setData({ role, lines, selectedCount: selected.length, cartCount, allSelected: !!lines.length && selected.length === lines.length, total: totalPrice(selected) });
  },
  goUser() {
    if (!getStoredUser()) return goLogin();
    wx.switchTab({ url: '/pages/user/index' });
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); },
  onProductTap(event: TapEvent) { wx.navigateTo({ url: `/pages/product-detail/index?id=${event.currentTarget.dataset.id}` }); },
  step(event: TapEvent) {
    const { id, amount } = event.currentTarget.dataset;
    if (!changeCart(id, Number(amount))) wx.showToast({ title: '已下架或超过库存上限', icon: 'none' });
    this.refreshAfterEdit();
  },
  selectLine(event: TapEvent) {
    const { id, selected } = event.currentTarget.dataset;
    setCartSelection(id, Boolean(Number(selected)));
    this.refreshAfterEdit();
  },
  selectAll() { setAllCartSelection(!this.data.allSelected); this.refreshAfterEdit(); },
  async checkout() {
    try { await flushCart(); }
    catch (error) {
      await syncAccountData();
      this.refresh();
      wx.showToast({ title: error instanceof Error ? error.message : '请重新确认购物车', icon: 'none' });
      return;
    }
    this.refresh();
    const selected = this.data.lines.filter(line => line.selected);
    if (!selected.length) { wx.showToast({ title: '请先选择商品', icon: 'none' }); return; }
    if (selected.some(line => line.product.status !== 'ON_SALE' || line.quantity > line.product.stock)) {
      wx.showToast({ title: '请调整缺货商品的数量或取消勾选', icon: 'none' }); return;
    }
    wx.navigateTo({ url: '/pages/checkout/index?fromCart=1' });
  }
});
