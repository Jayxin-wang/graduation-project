import { catalog, CardItem, syncAccountData, syncCatalog } from '../../stores/shop';
import { favorite, openProduct } from '../../services/product-actions';

Page({
  data: { keyword: '', query: '', searched: false, results: [] as CardItem[] },
  onShow() { this.refresh(); void Promise.all([syncCatalog(), syncAccountData()]).then(() => this.refresh()); },
  onInput(event: InputEvent) { this.setData({ keyword: event.detail.value }); },
  onHotTap(event: TapEvent) { this.setData({ keyword: event.currentTarget.dataset.value }); this.onSearch(); },
  onSearch() {
    const query = this.data.keyword.trim().toLowerCase();
    this.setData({ query, searched: Boolean(query) });
    this.refresh();
  },
  refresh() {
    const results = catalog().filter(item => [item.name, item.origin, item.category]
      .some(value => value.toLowerCase().includes(this.data.query)));
    this.setData({ results });
  },
  clearKeyword() { this.setData({ keyword: '' }); this.onSearch(); },
  onProductTap: openProduct,
  onFavorite(event: ProductEvent) { return favorite(event.detail.id, () => this.refresh()); }
});
