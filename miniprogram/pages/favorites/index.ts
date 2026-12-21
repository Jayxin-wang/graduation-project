import { catalog, CardItem, syncAccountData, syncCatalog } from '../../stores/shop';
import { addToCart, favorite } from '../../services/product-actions';
import { requireBuyer } from '../../services/auth';

Page({
  data: { products: [] as CardItem[] },
  onShow() { if (requireBuyer()) { this.refresh(); void Promise.all([syncCatalog(), syncAccountData()]).then(() => this.refresh()); } },
  refresh() { this.setData({ products: catalog().filter(item => item.liked) }); },
  onProductTap(event: TapEvent) { wx.navigateTo({ url: `/pages/product-detail/index?id=${event.currentTarget.dataset.id}` }); },
  onFavorite(event: TapEvent) { return favorite(event.currentTarget.dataset.id, () => this.refresh()); },
  onAdd(event: TapEvent) { addToCart(event.currentTarget.dataset.id); },
  goHome() { wx.switchTab({ url: '/pages/index/index' }); }
});
