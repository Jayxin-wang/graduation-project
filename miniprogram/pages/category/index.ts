import { catalog, catalogCategories, CardItem, syncAccountData, syncCatalog } from '../../stores/shop';
import { favorite, openProduct } from '../../services/product-actions';
import { requireBuyer } from '../../services/auth';
import { getStoredUser } from '../../stores/session';

const categoryConfig = [
  { name: '全部', label: '全部好物' },
  { name: '蔬菜', label: '新鲜蔬菜' },
  { name: '水果', label: '时令水果' },
  { name: '粮油', label: '粮油杂粮' },
  { name: '菌菇', label: '山野菌菇' },
  { name: '禽蛋鲜肉', label: '禽蛋鲜肉' },
  { name: '川海生鲜', label: '川海生鲜' },
  { name: '乳制鲜品', label: '乳制鲜品' },
  { name: '清野芳集', label: '清野芳集' },
  { name: '礼盒', label: '产地礼盒' }
];

function categoryOptions() {
  const known = new Set(categoryConfig.map(item => item.name));
  const extra = catalogCategories()
    .filter(name => name && !known.has(name))
    .map(name => ({ name, label: name }));
  return [...categoryConfig, ...extra];
}

Page({
  data: {
    categories: categoryConfig,
    selected: '全部',
    catalogFailed: false, catalogLoading: false, products: [] as CardItem[],
    sorts: ['精选推荐', '价格从低到高', '价格从高到低'],
    sort: 0,
    favoritesOnly: false,
    hasActiveFilter: false
  },

  onShow() {
    const state = getApp<AppState>().globalData;
    if (state.showAllProducts) {
      state.showAllProducts = false;
      this.clearFilters();
      wx.pageScrollTo({ scrollTop: 0, duration: 0 });
    } else {
      this.refresh();
    }
    return this.reloadCatalog();
  },
  onPullDownRefresh() { return this.reloadCatalog().finally(() => wx.stopPullDownRefresh()); },
  async reloadCatalog() {
    this.setData({ catalogLoading: true });
    const [ok] = await Promise.all([syncCatalog(), syncAccountData()]);
    this.setData({ catalogLoading: false, catalogFailed: !ok });
    this.refresh();
  },

  scrollToTop() {
    wx.pageScrollTo({ scrollTop: 0, duration: 300 });
  },

  refresh() {
    const { selected, sort, favoritesOnly } = this.data;
    const products = catalog().filter(item =>
      (selected === '全部' || item.category === selected) && (!favoritesOnly || item.liked)
    );
    if (sort === 1) products.sort((a, b) => Number(a.price) - Number(b.price));
    if (sort === 2) products.sort((a, b) => Number(b.price) - Number(a.price));
    if (sort === 0) products.sort((a, b) => Number(b.featured || 0) - Number(a.featured || 0));

    this.setData({
      categories: categoryOptions(),
      products,
      hasActiveFilter: selected !== '全部' || sort !== 0 || favoritesOnly
    });
  },

  onCategoryTap(event: TapEvent) {
    this.setData({ selected: event.currentTarget.dataset.category });
    this.refresh();
  },

  onSort(event: WechatMiniprogram.CustomEvent<{ value: string }>) {
    this.setData({ sort: Number(event.detail.value) });
    this.refresh();
  },

  toggleFavorites() {
    if (!requireBuyer()) return;
    this.setData({ favoritesOnly: !this.data.favoritesOnly });
    this.refresh();
  },

  clearFilters() {
    this.setData({ selected: '全部', sort: 0, favoritesOnly: false });
    this.refresh();
  },

  onProductTap: openProduct,

  onFavorite(event: ProductEvent) {
    return favorite(event.detail.id, () => this.refresh());
  },

  goSearch() { wx.navigateTo({ url: '/pages/search/index' }); },
  goHome() { this.clearFilters(); },
  goUser() {
    if (!getStoredUser()) return;
    wx.switchTab({ url: '/pages/user/index' });
  }
});
