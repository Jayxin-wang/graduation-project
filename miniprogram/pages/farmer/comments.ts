import { requireFarmer } from '../../services/auth';
import { farmerApi, FarmerComment, productImage } from '../../services/farmer';
import { apiAssetUrl } from '../../services/config';

Page({
  data: { filters: ['全部评价', '待回复', '已回复'], active: '全部评价', comments: [] as (FarmerComment & {imageUrl: string; timeText: string; ratingText: string; buyerInitial: string})[], loading: false, busy: false, error: '', total: 0, hasMore: false },
  requestId: 0, pageNo: 0, rawComments: [] as FarmerComment[],
  onUnload() { this.requestId++; },
  onShow() { if (requireFarmer()) void this.refresh(true); },
  onPullDownRefresh() { void this.refresh(true, true); },
  async refresh(reset = true, stopPullDown = false) {
    if (!requireFarmer()) { if (stopPullDown) wx.stopPullDownRefresh(); return; }
    const requestId = ++this.requestId;
    const page = reset ? 0 : this.pageNo;
    this.setData({ loading: true, error: '' });
    try {
      const result = await farmerApi.comments(page, 50);
      if (requestId !== this.requestId || !requireFarmer()) return;
      this.pageNo = page + 1;
      this.rawComments = reset ? result.items : this.rawComments.concat(result.items);
      this.setData({ total: result.total, hasMore: result.items.length > 0 && this.rawComments.length < result.total });
      this.applyFilter();
    } catch (error) { if (requestId === this.requestId) this.setData({ error: (error as Error).message || '评价加载失败，请重试' }); }
    finally { if (requestId === this.requestId) this.setData({ loading: false }); if (stopPullDown) wx.stopPullDownRefresh(); }
  },
  decorate(row: FarmerComment) { return { ...row, imageUrl: productImage(row.image), reviewImages: (row.images || []).map(apiAssetUrl), timeText: row.createdAt ? row.createdAt.replace('T',' ').slice(0,16) : '', ratingText: row.overallRating == null ? '暂无评分' : Number(row.overallRating).toFixed(1) + ' 分', buyerInitial: (row.buyerNickname || '客').slice(0,1) }; },
  applyFilter() {
    const active = this.data.active;
    const comments = this.rawComments
      .filter(row => active === '全部评价' || Boolean(row.reply) === (active === '已回复'))
      .map(row => this.decorate(row));
    this.setData({ comments });
  },
  selectFilter(event: TapEvent) { this.setData({ active: String(event.currentTarget.dataset.filter) }); this.applyFilter(); },
  loadMore() { if (!this.data.loading && this.data.hasMore) void this.refresh(false); },
  previewReviewImage(event: TapEvent) {
    const id=Number(event.currentTarget.dataset.id), index=Number(event.currentTarget.dataset.index);
    const row=this.rawComments.find(comment=>comment.id===id);
    const urls=(row?.images || []).map(apiAssetUrl).filter(Boolean);
    if (urls.length) wx.previewImage({current:urls[index] || urls[0],urls});
  },
  async reply(event: TapEvent) {
    if (!requireFarmer() || this.data.busy) return;
    const id = Number(event.currentTarget.dataset.id);
    this.setData({ busy: true });
    try {
      const reply = await new Promise<string>(resolve => wx.showModal({
        title: '回复评价', editable: true, placeholderText: '请输入回复内容',
        success: ({ confirm, content }) => resolve(confirm ? (content || '').trim() : ''), fail: () => resolve('')
      }));
      if (!reply || !requireFarmer()) return;
      await farmerApi.replyComment(id, reply);
      wx.showToast({ title: '回复已保存', icon: 'success' });
      await this.refresh(true);
    } catch (error) {
      wx.showModal({ title: '保存失败', content: (error as Error).message || '请稍后重试', showCancel: false });
    } finally { this.setData({ busy: false }); }
  },
  retry() { void this.refresh(true); }
});