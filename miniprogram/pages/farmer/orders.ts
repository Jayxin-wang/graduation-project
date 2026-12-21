import { requireFarmer } from '../../services/auth';
import { farmerApi, FarmerOrderGroup, productImage } from '../../services/farmer';

const statusMap: Record<string, string> = { UNPAID: '待付款', PAID: '待发货', PARTIAL_SHIPPED: '部分发货', SHIPPED: '待收货', COMPLETED: '已完成', CANCELLED: '已取消', REFUNDED: '已退款', AFTER_SALE: '售后处理中' };
function visibleGroups(rows: FarmerOrderGroup[], tab: string) {
  return rows.filter(row => tab === '全部' || (tab === '待发货' && row.canShip && row.status !== 'PARTIAL_SHIPPED') || (tab === '部分发货' && row.status === 'PARTIAL_SHIPPED') || (tab === '待收货' && row.status === 'SHIPPED') || (tab === '已完成' && row.status === 'COMPLETED') || (tab === '已取消' && ['CANCELLED','REFUNDED','AFTER_SALE'].includes(row.status)));
}
Page({
  data: { tabs: ['全部', '待发货', '部分发货', '待收货', '已完成', '已取消'], active: '全部', orders: [] as (FarmerOrderGroup & {statusText: string; createdText: string; items: (FarmerOrderGroup['items'][number] & {imageUrl: string})[]})[], loading: false, busy: false, error: '', total: 0, hasMore: false },
  requestId: 0, pageNo: 0, rawOrders: [] as FarmerOrderGroup[],
  onUnload() { this.requestId++; },
  onShow() { if (requireFarmer()) void this.refresh(true); },
  onPullDownRefresh() { void this.refresh(true, true); },
  async refresh(reset = true, stopPullDown = false) {
    if (!requireFarmer()) { if (stopPullDown) wx.stopPullDownRefresh(); return; }
    const requestId = ++this.requestId;
    const page = reset ? 0 : this.pageNo;
    this.setData({ loading: true, error: '' });
    try {
      const result = await farmerApi.orders(page, 20);
      if (requestId !== this.requestId || !requireFarmer()) return;
      this.pageNo = page + 1;
      this.rawOrders = reset ? result.items : this.rawOrders.concat(result.items);
      this.setData({ total: result.total, hasMore: result.items.length > 0 && this.rawOrders.length < result.total });
      this.showFiltered();
    } catch (error) { if (requestId === this.requestId) this.setData({ error: (error as Error).message || '订单加载失败，请重试' }); }
    finally { if (requestId === this.requestId) this.setData({ loading: false }); if (stopPullDown) wx.stopPullDownRefresh(); }
  },
  showFiltered() {
    const orders = visibleGroups(this.rawOrders, this.data.active as string).map(row => ({
      ...row, statusText: statusMap[row.status] || row.status,
      createdText: row.createdAt ? row.createdAt.replace('T',' ').slice(0,16) : '',
      items: row.items.map(item => ({ ...item, imageUrl: productImage(item.image) }))
    }));
    this.setData({ orders });
  },
  selectTab(event: TapEvent) { this.setData({ active: event.currentTarget.dataset.tab }); this.showFiltered(); },
  loadMore() { if (!this.data.loading && this.data.hasMore) void this.refresh(false); },
  retry() { void this.refresh(true); },
  async askTracking(): Promise<string | null> {
    return new Promise(resolve => wx.showModal({ title: '填写物流单号', content: '', editable: true, placeholderText: '4–50位字母、数字或连字符', confirmText: '确认发货', success: ({ confirm, content }) => {
      if (!confirm) { resolve(null); return; }
      const number = (content || '').trim();
      if (!/^[A-Za-z0-9-]{4,50}$/.test(number)) { wx.showToast({ title: '物流单号格式不正确', icon: 'none' }); resolve(null); return; }
      resolve(number);
    }, fail: () => resolve(null) }));
  },
  shipGroup(event: TapEvent) { return this.submitShipment(Number(event.currentTarget.dataset.id), true); },
  shipItem(event: TapEvent) { return this.submitShipment(Number(event.currentTarget.dataset.id), false); },
  async submitShipment(id: number, group: boolean) {
    if (!requireFarmer() || this.data.busy) return;
    this.setData({ busy: true });
    try {
      const number = await this.askTracking();
      if (!number || !requireFarmer()) return;
      if (group) await farmerApi.shipOrder(id, number);
      else await farmerApi.shipItem(id, number);
      wx.showToast({ title: group ? '已登记发货' : '该商品已发货', icon: 'success' });
      await this.refresh(true);
    } catch (error) {
      wx.showModal({ title: '发货失败', content: (error as Error).message || '请稍后重试', showCancel: false });
    } finally { this.setData({ busy: false }); }
  }
});
