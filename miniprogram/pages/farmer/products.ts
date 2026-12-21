import { requireFarmer } from '../../services/auth';
import { farmerApi, FarmerProduct, productImage } from '../../services/farmer';

const filterProducts = (items: FarmerProduct[], active: string) => items.filter(item => {
  if (active === '全部') return true;
  if (active === '待审核') return item.approvalStatus === 'PENDING';
  if (active === '审核未通过') return item.approvalStatus === 'REJECTED';
  if (active === '在售') return item.approvalStatus === 'APPROVED' && item.published;
  return item.approvalStatus === 'APPROVED' && !item.published;
});
const statusText = (item: FarmerProduct) => item.approvalStatus === 'PENDING' ? '审核中' : item.approvalStatus === 'REJECTED' ? '审核未通过' : item.published ? '在售' : '已下架';
Page({
  data: { tabs: ['全部', '在售', '待审核', '已下架', '审核未通过'], active: '全部', products: [] as (FarmerProduct & {imageUrl: string; statusText: string})[], loading: false, saving: false, error: '', total: 0, hasMore: false },
  requestId: 0, pageNo: 0, rawProducts: [] as FarmerProduct[],
  onUnload() { this.requestId++; },
  onShow() { if (requireFarmer()) void this.refresh(true); },
  onPullDownRefresh() { void this.refresh(true, true); },
  async refresh(reset = true, stopPullDown = false) {
    if (!requireFarmer()) { if (stopPullDown) wx.stopPullDownRefresh(); return; }
    const requestId = ++this.requestId;
    const page = reset ? 0 : this.pageNo;
    this.setData({ loading: true, error: '' });
    try {
      const result = await farmerApi.products(page, 100);
      if (requestId !== this.requestId || !requireFarmer()) return;
      this.pageNo = page + 1;
      this.rawProducts = reset ? result.items : this.rawProducts.concat(result.items);
      this.setData({ total: result.total, hasMore: result.items.length > 0 && this.rawProducts.length < result.total });
      this.showFiltered();
    } catch (error) { if (requestId === this.requestId) this.setData({ error: (error as Error).message || '商品加载失败' }); }
    finally { if (requestId === this.requestId) this.setData({ loading: false }); if (stopPullDown) wx.stopPullDownRefresh(); }
  },
  showFiltered() {
    const rows = filterProducts(this.rawProducts, this.data.active as string).map(item => ({ ...item, imageUrl: productImage(item.image), statusText: statusText(item) }));
    this.setData({ products: rows });
  },
  onProductImageError(event: WechatMiniprogram.ImageError) {
    const id=String(event.currentTarget.dataset.id || '');
    this.setData({ products:(this.data.products as any[]).map(row => row.id===id ? { ...row, imageUrl:'/assets/field.jpg' } : row) });
  },
  selectTab(event: TapEvent) { this.setData({ active: event.currentTarget.dataset.tab }); this.showFiltered(); if (!this.rawProducts.length) void this.refresh(true); },
  addProduct() { wx.navigateTo({ url: '/pages/farmer/product-edit' }); },
  editProduct(event: TapEvent) { wx.navigateTo({ url: '/pages/farmer/product-edit?id=' + encodeURIComponent(event.currentTarget.dataset.id) }); },
  async toggleProduct(event: TapEvent) {
    if (!requireFarmer() || this.data.saving) return;
    const row = this.rawProducts.find(item => item.id === event.currentTarget.dataset.id);
    if (!row || row.approvalStatus !== 'APPROVED') return;
    this.setData({ saving: true });
    try {
      await farmerApi.publishProduct(row.id, !row.published);
      wx.showToast({ title: row.published ? '已下架' : '已上架', icon: 'success' });
      await this.refresh(true);
    } catch (error) { wx.showModal({ title: '操作失败', content: (error as Error).message || '请稍后重试', showCancel: false }); }
    finally { this.setData({ saving: false }); }
  },
  loadMore() { if (this.data.hasMore && !this.data.loading) void this.refresh(false); },
  retry() { void this.refresh(true); }
});
