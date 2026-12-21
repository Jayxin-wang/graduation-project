import { catalog, CardItem, readShop, syncAccountData, syncCatalog } from '../../stores/shop';
import { getStoredUser } from '../../stores/session';
import { addToCart, favorite, openAllProducts, openProduct } from '../../services/product-actions';
import { requireBuyer } from '../../services/auth';
import { assetUrls } from '../../services/config';
import { buildTrace } from '../../data/product-provenance';
import { productReviews, ProductReviews } from '../../services/product-reviews';

const tabs = [
  { key: 'story', label: '商品详情' }, { key: 'trace', label: '产地溯源' },
  { key: 'params', label: '商品参数' }, { key: 'reviews', label: '商品评价' }, { key: 'notice', label: '购买须知' }
];

function salesText(count?: number | null) {
  if (count == null) return '—';
  if (count >= 10000) return `${Math.floor(count / 1000) / 10}万+`;
  return count ? count + '+' : '0';
}

function relatedProducts(products: CardItem[], current: CardItem) {
  const others = products.filter(item => item.id !== current.id);
  // 与 Web 详情页一致：同类优先，两组内都保持目录顺序。
  return [
    ...others.filter(item => item.category === current.category),
    ...others.filter(item => item.category !== current.category)
  ].slice(0, 4).map(({ id, category, image, origin, name, price, unit }) =>
    ({ id, category, image, origin, name, price, unit }));
}

Page({
  data: {
    id: '', loading: true, product: null as CardItem | null, gallery: [] as string[], current: 0,
    relatedProducts: [] as ReturnType<typeof relatedProducts>,
    failedImages: {} as Record<string, boolean>, specification: '', sales: '—',
    quantity: 1, limit: 0, cartSpace: 0, ownProduct: false,
    tabs, activeTab: 'story', facts: [] as { label: string; value: string }[],
    trace: null as ReturnType<typeof buildTrace>,
    reviews: null as ProductReviews, reviewsLoading: false, reviewsError: false, withImages: false
  },
  disposed: false,
  reviewRequest: 0,
  onLoad(options: { id?: string }) {
    this.setData({ id: options.id || '' });
    void this.reload();
  },
  onShow() { this.refresh(); return syncAccountData().then(() => this.refresh()); },
  onUnload() { this.disposed = true; },
  async onPullDownRefresh() {
    try { await Promise.all([this.reload(), this.onShow()]); } finally { wx.stopPullDownRefresh(); }
  },
  async reload() {
    if (!this.data.id) { this.setData({ loading: false }); return; }
    // 先用本地目录绘制，再补齐旧缓存中缺少的图集、销量和溯源。
    this.setData({ loading: true, failedImages: {} });
    const reviews = this.loadReviews();
    await syncCatalog();
    if (this.disposed) return;
    this.refresh();
    this.setData({ loading: false });
    await reviews;
  },
  refresh() {
    if (this.disposed) return;
    const { id, quantity, current } = this.data;
    const products = catalog();
    const product = products.find(item => item.id === id);
    if (!product) { this.setData({ product: null, relatedProducts: [] }); return; }
    const user = getStoredUser();
    const ownProduct = user?.role === 'FARMER' && product.ownerId === user.id;
    const limit = ownProduct ? 0 : Math.min(999, product.stock);
    const cartSpace = Math.max(0, limit - (readShop().cart[id] || 0));
    const gallery = assetUrls([product.image, ...(product.images || [])]);
    const specification = (product.unit || '').replace(/^\s*[/／]\s*/, '').trim();
    const facts = [
      { label: '商品名称', value: product.name }, { label: '商品分类', value: product.category },
      { label: '商品产地', value: product.origin }, { label: '销售规格', value: specification || '以商品说明为准' },
      { label: '商品来源', value: product.ownerId ? '入驻农户' : '平台选品' },
      { label: '当前库存', value: `${product.stock} 份` }
    ];
    this.setData({
      product, gallery, current: gallery[current] ? current : 0, facts, specification,
      relatedProducts: relatedProducts(products, product),
      sales: salesText(product.salesQuantity), trace: buildTrace(product.category, product.origin, product.provenance),
      ownProduct, limit, cartSpace, quantity: Math.min(limit || 1, quantity)
    });
  },
  onProductTap: openProduct,
  goCategory: openAllProducts,
  onSlide(event: WechatMiniprogram.CustomEvent<{ current: number }>) {
    this.setData({ current: event.detail.current });
  },
  selectImage(event: TapEvent) {
    this.setData({ current: Number(event.currentTarget.dataset.index) });
  },
  onImageError(event: WechatMiniprogram.CustomEvent) {
    const src = event.currentTarget.dataset.src;
    if (src) this.setData({ failedImages: { ...this.data.failedImages, [src]: true } });
  },
  preview(event: TapEvent) {
    const { group, index, review } = event.currentTarget.dataset;
    const { gallery, trace, reviews, failedImages } = this.data;
    const urls = group === 'trace' ? trace?.photos.map(photo => photo.url)
      : group === 'review' ? reviews?.items[Number(review)]?.images : gallery;
    const current = urls?.[Number(index)];
    if (!current || !urls) return;
    if (failedImages[current]) {
      const updated = { ...failedImages };
      delete updated[current];
      this.setData({ failedImages: updated });
      return;
    }
    wx.previewImage({ current, urls });
  },
  selectTab(event: TapEvent) {
    this.setData({ activeTab: event.currentTarget.dataset.tab }, () => {
      wx.pageScrollTo({ selector: '#detail-sections', duration: 250 });
    });
  },
  async loadReviews(append = false) {
    const task = ++this.reviewRequest;
    const previous = append ? this.data.reviews : null;
    this.setData({ reviewsLoading: true, reviewsError: false });
    try {
      const result = await productReviews(this.data.id, previous ? previous.page + 1 : 0, this.data.withImages);
      if (this.disposed || task !== this.reviewRequest) return;
      if (previous && result) result.items = previous.items.concat(result.items);
      this.setData({ reviews: result });
    } catch {
      if (!this.disposed && task === this.reviewRequest) this.setData({ reviews: previous, reviewsError: true });
    } finally {
      if (!this.disposed && task === this.reviewRequest) this.setData({ reviewsLoading: false });
    }
  },
  filterReviews(event: TapEvent) {
    const withImages = event.currentTarget.dataset.filter === 'photos';
    if (withImages === this.data.withImages) return;
    this.setData({ withImages, reviews: null });
    void this.loadReviews();
  },
  moreReviews() { if (!this.data.reviewsLoading) void this.loadReviews(!!this.data.reviews); },
  changeQuantity(event: TapEvent) {
    const { limit, quantity } = this.data;
    if (limit) this.setData({ quantity: Math.max(1, Math.min(limit, quantity + Number(event.currentTarget.dataset.step))) });
  },
  toggleFavorite() { return favorite(this.data.id, () => this.refresh()); },
  askAssistant() {
    const { product } = this.data;
    if (!product) return;
    const state = getApp<AppState>().globalData;
    state.assistantProduct = { id: product.id, name: product.name };
    wx.switchTab({ url: '/pages/assistant/index', fail: () => {
      delete state.assistantProduct;
      wx.showToast({ title: '暂时无法打开小禾苗', icon: 'none' });
    } });
  },
  addCart() {
    const { id, quantity, cartSpace } = this.data;
    if (quantity > cartSpace) return;
    return addToCart(id, quantity, () => this.refresh());
  },
  buyNow() {
    const { id, quantity, limit } = this.data;
    if (quantity > limit || !requireBuyer()) return;
    wx.navigateTo({ url: `/pages/checkout/index?id=${encodeURIComponent(id)}&quantity=${quantity}` });
  }
});
