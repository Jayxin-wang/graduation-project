import { requireFarmer } from '../../services/auth';
import { getStoredUser } from '../../stores/session';
import { farmerApi, FarmerAnalytics, FarmerStatistics } from '../../services/farmer';

Page({
  data: {
    owner: '', loading: false, error: '', days: 7,
    stats: [] as {label: string; value: string; hint: string}[],
    trend: [] as {date: string; label: string; amount: string; height: number}[],
    statuses: [] as {label: string; count: number; percent: number; color: string}[],
    totalStatus: 0, periodAmount: '0.00', periodOrders: 0
  },
  requestId: 0,
  onShow() { if (!requireFarmer()) return; void this.refresh(); },
  onPullDownRefresh() { void this.refresh(true); },
  async refresh(stopPullDown = false) {
    if (!requireFarmer()) { if (stopPullDown) wx.stopPullDownRefresh(); return; }
    const requestId = ++this.requestId;
    this.setData({ loading: true, error: '', owner: getStoredUser()?.farmerName || getStoredUser()?.nickname || '农户' });
    try {
      const days = this.data.days as 7 | 30;
      const [stats, analytics] = await Promise.all([farmerApi.statistics(), farmerApi.analytics(days)]);
      if (requestId !== this.requestId || !requireFarmer()) return;
      this.applyData(stats, analytics);
    } catch (error) {
      if (requestId === this.requestId) this.setData({ error: (error as Error).message || '数据加载失败，请重试' });
    } finally {
      if (requestId === this.requestId) this.setData({ loading: false });
      if (stopPullDown) wx.stopPullDownRefresh();
    }
  },
  applyData(stats: FarmerStatistics, analytics: FarmerAnalytics) {
    const money = (value: number | string) => Number(value || 0).toFixed(2);
    const totalStatus = analytics.orderStatuses.reduce((sum, row) => sum + Number(row.count || 0), 0);
    const statusColors = ['#b8c69c', '#d2a35d', '#83a36c', '#8cae98', '#315f43', '#c8c8bc', '#c78369', '#9b9589'];
    const statuses = analytics.orderStatuses.map((row, index) => ({
      code: row.code, label: row.label, count: row.count,
      percent: totalStatus ? Math.max(4, Math.round(row.count * 100 / totalStatus)) : 0,
      color: statusColors[index % statusColors.length]
    }));
    const maxAmount = Math.max(0.01, ...analytics.trend.map(row => Number(row.amount || 0)));
    const trend = analytics.trend.map(row => ({
      date: row.date, label: row.date.slice(5).replace('-', '/'), amount: money(row.amount),
      height: Math.max(6, Math.round(Number(row.amount || 0) / maxAmount * 112))
    }));
    this.setData({
      totalStatus,
      periodAmount: money(analytics.period.salesAmount),
      periodOrders: analytics.period.paidOrderCount,
      trend, statuses,
      stats: [
        { label: '商品总数', value: String(stats.productCount), hint: '包含审核中与已下架商品' },
        { label: '有效订单', value: String(stats.orderCount), hint: '已付款、发货及完成订单' },
        { label: '累计销量', value: String(stats.salesQuantity), hint: '按有效商品件数统计' },
        { label: '累计销售额', value: '¥' + money(stats.salesAmount), hint: '排除未付款与取消订单' }
      ]
    });
  },
  chooseRange(event: TapEvent) { const days = Number(event.currentTarget.dataset.days); if (days === this.data.days) return; this.setData({ days }); void this.refresh(); },
  retry() { void this.refresh(); },
  goProducts() { wx.navigateTo({ url: '/pages/farmer/products' }); },
  goOrders() { wx.navigateTo({ url: '/pages/farmer/orders' }); },
  goComments() { wx.navigateTo({ url: '/pages/farmer/comments' }); },
  goProfile() { wx.navigateTo({ url: '/pages/farmer/profile' }); }
});
