import { catalog, CardItem, syncAccountData, syncCatalog } from '../../stores/shop';
import { favorite, openAllProducts, openProduct } from '../../services/product-actions';

Page({
  data: { catalogFailed: false, catalogLoading: false, products: [] as CardItem[] },
  onShow() {
    this.refresh();
    return this.reloadCatalog();
  },
  onPullDownRefresh() { return this.reloadCatalog().finally(() => wx.stopPullDownRefresh()); },
  async reloadCatalog() {
    this.setData({ catalogLoading: true });
    const [ok] = await Promise.all([syncCatalog(), syncAccountData()]);
    this.setData({ catalogLoading: false, catalogFailed: !ok });
    this.refresh();
  },
  scrollToTop() { wx.pageScrollTo({ scrollTop: 0, duration: 300 }); },
  refresh() {
    this.setData({ products: catalog() });
  },
  goSearch() { wx.navigateTo({ url: '/pages/search/index' }); },
  goCategory: openAllProducts,
  onProductTap: openProduct,
  onFavorite(event: ProductEvent) { return favorite(event.detail.id, () => this.refresh()); }
});
