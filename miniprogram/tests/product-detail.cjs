// 复用页面模拟器，只模拟商品目录和买家公开评价，不使用真实账号。
const assert = require('node:assert/strict');
const { page, shop } = require('./smoke.cjs');
const { buildTrace } = require('../data/product-provenance.ts');
const { API_BASE_URL: api } = require('../services/config.ts');
const { saveSession } = require('../stores/session.ts');
const tap = dataset => ({ currentTarget: { dataset } });
const tick = () => new Promise(resolve => setImmediate(resolve));
const mushroom = {
  id: 'log', category: '菌菇', name: '测试菌菇', price: 12, ownerId: 42, unit: '／ 500g',
  origin: '云南', stock: 3, salesQuantity: 0, image: '/api/cover.jpg',
  images: [' ', '/api/2.jpg', api + '/cover.jpg', '/api/3.jpg', '/api/4.jpg', '/api/2.jpg'],
  provenance: {
    villageTown: '南洒村', baseName: '测试基地', profileType: 'MUSHROOM',
    details: { cultivationMethod: 'LOG', environment: '林地', unexpected: '不显示' },
    productionDescription: '分批采收', photos: [{ url: '/api/farm.jpg', caption: '现场' }, { url: ' ' }]
  }
};
const single = { ...mushroom, id: 'single', images: [], salesQuantity: null, provenance: null, stock: 0 };
const review = { id: 1, author: '买家', overallRating: 4.5, content: '收到啦', images: ['/api/review.jpg'], reply: '谢谢' };
let preview, scroll, failReviews = false;
wx.previewImage = options => { preview = options; };
wx.pageScrollTo = options => { scroll = options; };
wx.request = options => {
  if (options.url.startsWith(api + '/auth/mini-')) {
    assert.equal(options.header.Authorization, 'Bearer ' + 'f'.repeat(43));
    options.success({ statusCode: 200, data: { ownerId: 42, items: {}, favoriteIds: [], addresses: [] } });
    return;
  }
  assert.equal(options.header.Authorization, undefined);
  if (options.url === api + '/catalog') {
    options.success({ statusCode: 200, data: { products: [mushroom, single] } });
    return;
  }
  assert.match(options.url, /\/products\/(log|single)\/reviews$/);
  if (failReviews) { options.fail(); return; }
  const { page, withImages } = options.data;
  const items = page ? [{ ...review, id: 2, images: [] }] : [review];
  options.success({ statusCode: 200, data: {
    available: true, page, items, total: withImages ? 1 : 2,
    summary: { count: 2, withImagesCount: 1, overallRating: 4.5 }
  }});
};

async function test() {
  shop.saveCatalog([{ ...single, id: 'log', status: 'ON_SALE', images: ['/api/2.jpg'] }]);
  const detail = page('product-detail/index', { id: 'log' });
  assert.equal(detail.data.gallery[1], api + '/2.jpg', '旧缓存图集也能使用相对地址');
  assert.deepEqual(detail.data.relatedProducts, [], '目录里只有当前商品时不显示推荐区');
  await tick();
  assert.deepEqual(detail.data.relatedProducts.map(item => item.id), ['single'], '同步后更新推荐，不重复凑数');
  const { gallery, trace, facts, sales } = detail.data;
  assert.deepEqual(gallery, ['cover', '2', '3', '4'].map(name => `${api}/${name}.jpg`));
  assert.equal(sales, '0');
  assert.equal(facts.find(f => f.label === '销售规格').value, '500g');
  assert.deepEqual(trace.summary.map(f => f.value), ['云南', '南洒村', '测试基地', '段木培育']);
  assert.equal(trace.facts.at(-1).value, '林地');
  assert.equal(trace.production, '分批采收');
  assert.deepEqual(trace.photos, [{ url: api + '/farm.jpg', caption: '现场' }]);
  detail.onSlide({ detail: { current: 1 } });
  assert.equal(detail.data.current, 1);
  detail.selectImage(tap({ index: '3' }));
  detail.onShow();
  assert.equal(detail.data.current, 3);
  detail.preview(tap({ index: '3' }));
  assert.deepEqual(preview, { current: gallery[3], urls: gallery });
  detail.selectTab(tap({ tab: 'trace' }));
  assert.equal(detail.data.activeTab, 'trace');
  assert.equal(scroll.selector, '#detail-sections');
  detail.preview(tap({ group: 'trace', index: 0 }));
  assert.deepEqual(preview.urls, [api + '/farm.jpg'], '实拍图与商品图独立预览');
  detail.onImageError(tap({ src: gallery[2] }));
  assert.ok(detail.data.failedImages[gallery[2]]);
  detail.preview(tap({ index: 2 }));
  assert.equal(detail.data.failedImages[gallery[2]], undefined, '失败图片可重试');
  assert.equal(detail.data.reviews.items[0].reply, '谢谢');
  assert.equal(detail.data.reviews.summary.score, '4.50');
  detail.preview(tap({ group: 'review', review: 0, index: 0 }));
  assert.deepEqual(preview.urls, [api + '/review.jpg']);
  detail.moreReviews();
  await tick();
  assert.deepEqual(detail.data.reviews.items.map(item => item.id), [1, 2]);
  detail.filterReviews(tap({ filter: 'photos' }));
  await tick();
  assert.equal(detail.data.reviews.total, 1);
  assert.equal(detail.data.reviews.summary.count, 2);
  failReviews = true;
  const other = page('product-detail/index', { id: single.id });
  await tick();
  assert.deepEqual(other.data.relatedProducts.map(item => item.id), ['log'], '新详情页不推荐自身');
  assert.equal(other.data.reviewsError, true);
  assert.equal(other.data.gallery.length, 1);
  assert.equal(other.data.trace, null);
  assert.equal(other.data.sales, '—');
  assert.equal(other.data.limit, 0);
  failReviews = false;
  other.moreReviews();
  await tick();
  assert.equal(other.data.reviewsError, false);
  assert.equal(buildTrace('菌菇', '云南', {}), null);
  const tea = buildTrace('清野芳集', '', { details: { subtype: 'TEA', teaVariety: '绿茶', nectarSource: '蜂蜜' } });
  assert.ok(tea.facts.some(f => f.value === '绿茶') && !tea.facts.some(f => f.value === '蜂蜜'));
  const vegetable = buildTrace('蔬菜', '', { greenhouse: false, farmyardManure: null, growingMethod: 'OPEN_FIELD' });
  assert.deepEqual(vegetable.facts.map(f => f.value), ['露天种植', '否']);
  const aquatic = buildTrace('川海生鲜', '', { greenhouse: false, details: { subtype: 'WILD_CAUGHT', feedDescription: '不适用' } });
  assert.deepEqual(aquatic.legacyFacts, [{ label: '使用大棚', value: '否' }]);
  assert.equal(aquatic.facts.length, 1);

  const [current, similar] = shop.catalog();
  const fruit = { ...current, category: '水果', id: 'apple' };
  shop.saveCatalog([
    fruit, current, { ...current, id: 'hidden', status: 'OFF_SHELF' }, similar,
    { ...fruit, id: 'pear' }, { ...fruit, id: 'peach' }, { ...current, id: 'shiitake' }
  ]);
  detail.onShow();
  assert.deepEqual(detail.data.relatedProducts.map(item => item.id), ['single', 'shiitake', 'apple', 'pear'],
    '在售同类优先，其他商品按目录顺序补充，最多四件');
  assert.equal(detail.data.relatedProducts[1].image, api + '/cover.jpg');
  assert.equal(detail.data.relatedProducts[1].price, '12.00');
  assert.ok(!('provenance' in detail.data.relatedProducts[1]), '推荐卡片不重复传递完整详情');

  let destination;
  global.getCurrentPages = () => [detail];
  wx.navigateTo = ({ url }) => { destination = 'push:' + url; };
  wx.redirectTo = ({ url }) => { destination = 'replace:' + url; };
  wx.switchTab = ({ url }) => { destination = 'tab:' + url; };
  detail.onProductTap({ detail: { id: similar.id } });
  assert.equal(destination, 'push:/pages/product-detail/index?id=single');
  global.getCurrentPages = () => Array(8).fill(detail);
  detail.onProductTap({ detail: { id: fruit.id } });
  assert.equal(destination, 'replace:/pages/product-detail/index?id=apple', '连续浏览时保留结算路径');
  const category = page('category/index');
  category.setData({ selected: '水果', sort: 2, favoritesOnly: true });
  detail.goCategory();
  assert.equal(destination, 'tab:/pages/category/index');
  category.onShow();
  assert.equal(category.data.hasActiveFilter, false, '查看全部清空旧筛选');
  assert.equal(category.data.products.length, 6);
  assert.equal(scroll.scrollTop, 0);
  category.onCategoryTap(tap({ category: '水果' }));
  category.onShow();
  assert.equal(category.data.selected, '水果', '正常返回仍保留用户的筛选');
  await tick();

  saveSession({ token: 'f'.repeat(43), user: { id: '42', role: 'FARMER', nickname: '测试农户' } });
  await detail.onShow();
  assert.equal(detail.data.ownProduct, true);
  assert.equal(detail.data.limit, 0);
  detail.addCart();
  assert.deepEqual(shop.readShop().cart, {});
  console.log('通过商品图集、旧缓存刷新、溯源分类与实拍、参数、评价分页/筛选/重试、推荐排序与跳转、查看全部、缺货与自家商品检查');
}
test().catch(error => { console.error(error); process.exitCode = 1; });
