import { goLogin } from '../../services/auth';
import { getStoredUser } from '../../stores/session';
import { buyerOrderTabs, listOrders, Order } from '../../services/orders';

Page({
  data: {
    role: '', activeTab: '全部', tabs: buyerOrderTabs, tabAnchor: 'tab-0',
    orders: [] as Order[], page: 0, hasMore: false, loading: false, error: ''
  },
  generation: 0,
  onLoad(options: { tab?: string }) {
    const index = Number(options.tab);
    if (buyerOrderTabs[index]) this.setData({ activeTab: buyerOrderTabs[index], tabAnchor: `tab-${index}` });
  },
  onShow() { return this.refresh(); },
  onUnload() { this.generation++; },
  onPullDownRefresh() { return this.refresh().finally(() => wx.stopPullDownRefresh()); },
  onReachBottom() { return this.loadMore(); },
  refresh() { return this.loadOrders(false); },
  loadMore() {
    if (this.data.hasMore && !this.data.loading) return this.loadOrders(true);
  },
  async loadOrders(append: boolean) {
    const task = ++this.generation;
    const user = getStoredUser();
    const page = append ? this.data.page + 1 : 0;
    if (!append || !user) this.setData({ role: user?.role || '', orders: [], page: 0, error: '', hasMore: false, loading: false });
    if (!user) return;
    this.setData({ loading: true, error: '' });
    try {
      const result = await listOrders(this.data.activeTab, page);
      if (task !== this.generation) return;
      const previous = this.data.orders;
      const orders = previous.concat(result.items.filter(item => !previous.some(row => row.id === item.id)));
      this.setData({ orders, page, hasMore: result.items.length > 0 && orders.length < result.total });
    } catch (error) {
      if (task !== this.generation) return;
      if (user.id !== getStoredUser()?.id) this.setData({ role: '', orders: [], hasMore: false });
      else this.setData({ error: error instanceof Error ? error.message : '订单加载失败' });
    } finally {
      if (task === this.generation) this.setData({ loading: false });
    }
  },
  selectTab(event: TapEvent) {
    const activeTab = event.currentTarget.dataset.tab;
    this.setData({ activeTab, tabAnchor: `tab-${buyerOrderTabs.indexOf(activeTab)}` });
    return this.refresh();
  },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); },
  goUser: goLogin,
  openOrder(event: TapEvent) { wx.navigateTo({ url: '/pages/orders/detail?no=' + event.currentTarget.dataset.no }); }
});
