import { Action, getOrder, Order, reviewItem, updateOrder } from '../../services/orders';
import { getStoredUser } from '../../stores/session';

const prompts = {
  pay: ['模拟支付', '支付后商家可查看并处理订单，不会实际扣款。'],
  cancel: ['取消订单', '确认取消订单并释放预留库存吗？'],
  refund: ['取消并退款', '取消订单后将模拟全额退款，不会产生实际资金变动。'],
  receipt: ['确认收货', '确认已收到这件商品吗？其他商品的状态不会改变。']
};

Page({
  data: {
    id: 0, order: null as Order | null, loading: false, busy: false, error: '',
    reviewId: 0, dimensions: ['商品品质', '物流体验', '商家服务'], stars: [1, 2, 3, 4, 5], ratings: [5, 5, 5], content: ''
  },
  generation: 0,
  onLoad(options: { no?: string }) { this.setData({ id: Number(options.no) || 0 }); },
  onShow() { if (!this.data.busy) return this.refresh(); },
  onUnload() { this.generation++; },
  onPullDownRefresh() {
    if (this.data.busy) { wx.stopPullDownRefresh(); return; }
    return this.refresh().finally(() => wx.stopPullDownRefresh());
  },
  async refresh() {
    const task = ++this.generation;
    if (Number(getStoredUser()?.id) !== this.data.order?.buyerId) this.setData({ order: null, reviewId: 0, content: '' });
    this.setData({ loading: true, error: '' });
    try {
      const order = await getOrder(this.data.id);
      if (task !== this.generation) return;
      const reviewId = order.lines.some(line => line.id === this.data.reviewId && line.canReview) ? this.data.reviewId : 0;
      this.setData({ order, reviewId });
    } catch (error) {
      if (task === this.generation) this.setData({ order: null, error: error instanceof Error ? error.message : '订单读取失败' });
    } finally {
      if (task === this.generation) this.setData({ loading: false });
    }
  },
  copyOrderNo() { wx.setClipboardData({ data: String(this.data.id) }); },
  async act(event: TapEvent) {
    const { order, busy, loading } = this.data;
    if (!order || busy || loading) return;
    const action = event.currentTarget.dataset.action as Action;
    const itemId = Number(event.currentTarget.dataset.id);
    if (action === 'receipt' && !order.lines.some(line => line.id === itemId && line.status === 'SHIPPED')) return;
    const [title, content] = prompts[action === 'cancel' && order.status === 'PAID' ? 'refund' : action];
    this.setData({ busy: true });
    try {
      const confirm = await new Promise<boolean>(resolve => wx.showModal({
        title, content, success: result => resolve(result.confirm), fail: () => resolve(false)
      }));
      if (!confirm) return;
      const updated = await updateOrder(order, action, itemId);
      this.setData({ order: updated });
      wx.showToast({ title: action === 'pay' ? '模拟支付成功' : action === 'receipt' ? '已确认收货' : updated.statusLabel, icon: 'success' });
    } catch (error) {
      wx.showToast({ title: error instanceof Error ? error.message : '操作失败，请核对订单状态', icon: 'none' });
      await this.refresh();
    } finally { this.setData({ busy: false }); }
  },
  toggleReview(event: TapEvent) {
    if (this.data.busy) return;
    const id = Number(event.currentTarget.dataset.id);
    this.setData({ reviewId: this.data.reviewId === id ? 0 : id, ratings: [5, 5, 5], content: '' });
  },
  rate(event: TapEvent) {
    const { dimension, value } = event.currentTarget.dataset;
    this.setData({ [`ratings[${dimension}]`]: Number(value) });
  },
  onReviewInput(event: InputEvent) { this.setData({ content: event.detail.value }); },
  async submitReview() {
    const { order, reviewId, content, ratings, busy, loading } = this.data;
    if (!order || busy || loading || !order.lines.some(line => line.id === reviewId && line.canReview)) return;
    if (!content.trim() || content.trim().length > 500) { wx.showToast({ title: '请填写 1 至 500 字的评价', icon: 'none' }); return; }
    this.setData({ busy: true });
    try {
      await reviewItem(order, reviewId, ratings, content.trim());
      this.setData({ reviewId: 0, content: '' });
      wx.showToast({ title: '评价已发布', icon: 'success' });
    } catch (error) {
      wx.showToast({ title: error instanceof Error ? error.message : '评价失败，请稍后重试', icon: 'none' });
    } finally {
      await this.refresh();
      this.setData({ busy: false });
    }
  },
  goOrders() {
    const stack = getCurrentPages();
    if (stack[stack.length - 2]?.route === 'pages/orders/index') wx.navigateBack();
    else wx.redirectTo({ url: '/pages/orders/index' });
  }
});
