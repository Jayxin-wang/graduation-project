// 用内存请求验证小禾苗页面，不调用模型、不读写真实购物车。
const assert = require('node:assert/strict');
const { page, shop } = require('./smoke.cjs');
const session = require('../stores/session.ts');
const tap = dataset => ({ currentTarget: { dataset } });
const field = (name, value) => ({ ...tap({ field: name }), detail: { value } });
const apple = { id: 'apple', name: '苹果', category: '水果', price: 23.5, stock: 9, image: '/api/files/apple',
  unit: '/ 500g', origin: '四川', rating: 4.8, reviewCount: 3, hasProvenance: true, ownerId: 17,
  provenance: { villageTown: '果园村', productionDescription: '分批采收' } };
const answer = { message: '为你找到了苹果', configured: true, recommendations: [apple], matchCount: 1,
  filters: ['分类：水果'], recommendationRequested: true };
const chats = [], writes = [];
let destination, toast, rejectWrite = false;
wx.navigateTo = ({ url }) => { destination = url; };
wx.switchTab = ({ url }) => { destination = url; };
wx.showToast = ({ title }) => { toast = title; };
global.getCurrentPages = () => [{ route: 'pages/assistant/index' }];
wx.request = options => {
  const path = options.url.split('/api/')[1];
  if (path === 'ai/mini-chat') {
    chats.push(options);
    return { abort() { options.aborted = true; } };
  }
  const ok = data => options.success({ statusCode: 200, data });
  if (path === 'catalog') return ok({ products: [apple] });
  if (path === 'products/apple/reviews') return ok({ available: false });
  if (path === 'auth/mini-cart') {
    if (options.method === 'GET') return ok({ items: { apple: { quantity: 2, selected: false }, pear: { quantity: 1, selected: true } } });
    writes.push(options.data);
    if (rejectWrite) return options.success({ statusCode: 409, data: { message: '商品已下架' } });
    return ok({ items: Object.fromEntries(options.data.items.map(({ productId, ...item }) => [productId, item])) });
  }
  throw Error('意料之外的请求：' + path);
};
const respond = (data = answer, statusCode = 200) => chats.at(-1).success({ statusCode, data });
const signIn = (id, role) => session.saveSession({ user: { id, role, nickname: '测试' }, token: String(id).repeat(43).slice(0, 43) });

async function test() {
  const ai = page('assistant/index');
  await ai.send('  ');
  await ai.send('a'.repeat(601));
  assert.equal(chats.length, 0);
  let pending = ai.ask(tap({ question: '推荐水果' }));
  await ai.send('重复提交');
  assert.equal(chats.length, 1);
  assert.equal(chats[0].header.Authorization, undefined);
  assert.equal(chats[0].method, 'POST');
  assert.equal(chats[0].timeout, 60000);
  assert.equal(chats[0].data.history.length, 1);
  assert.equal(chats[0].data.filters, null);
  respond(); await pending;
  const card = ai.data.messages.at(-1).cards[0];
  assert.equal(card.price, '23.50');
  assert.equal(card.unit, '500g');
  assert.match(card.image, /^http.*\/api\/files\/apple$/);
  ai.imageError(tap({ id: 'apple', message: 2, card: 0 }));
  assert.equal(ai.data.messages.at(-1).cards[0].image, '');
  ai.openCard(tap({ id: card.id }));
  assert.equal(destination, '/pages/product-detail/index?id=apple');
  await ai.addCard(tap({ id: card.id }));
  assert.equal(destination, '/pages/login/index');
  assert.equal(writes.length, 0);
  pending = ai.send('看看我的收藏');
  respond({ message: '请先登录' }, 401); await pending;
  assert.equal(ai.data.loginNeeded, true);
  getApp().globalData.assistantProduct = { id: 'apple', name: '苹果' };
  ai.onShow();
  pending = ai.send('查看这件商品的产地溯源');
  respond({ configured: false, recommendationRequested: false }); await pending;
  assert.match(ai.data.messages.at(-1).content, /暂时没有同步/, '目录还未同步时不使用同 ID 演示商品的溯源');
  signIn('16', 'USER'); ai.onShow();
  assert.equal(ai.data.messages.length, 1);
  ai.openFilters();
  ai.setCategory(tap({ category: '水果' }));
  ai.filterText(field('minPrice', '20.15'));
  ai.filterText(field('maxPrice', '15'));
  ai.applyFilters();
  assert.equal(ai.data.sheet, true);
  assert.match(toast, /不能高于/);
  ai.filterText(field('maxPrice', '25'));
  ai.filterText(field('origin', ' 四川 '));
  ai.filterChoice(tap({ field: 'rating', index: 3 }));
  ai.filterChoice(tap({ field: 'trace', index: 1 }));
  ai.filterChoice(tap({ field: 'sort', index: 2 }));
  ai.toggleFavorites({ detail: { value: true } });
  pending = ai.applyFilters();
  assert.match(chats.at(-1).header.Authorization, /^Bearer /);
  assert.deepEqual(chats.at(-1).data.filters, { category: '水果', origin: '四川', keyword: '', minPrice: 20.15,
    maxPrice: 25, minRating: 4.5, sort: 'priceDesc', withProvenance: true, favoritesOnly: true });
  respond({ ...answer, configured: false }); await pending;
  assert.equal(ai.data.catalogOnly, true);
  ai.openFilters(); ai.setCategory(tap({ category: '粮油' })); ai.closeFilters();
  assert.equal(ai.data.applied.category, '水果');
  await ai.addCard(tap({ id: 'apple' }));
  assert.equal(writes[0].expectedUserId, 16);
  assert.deepEqual(shop.readShop().cart, { apple: 3, pear: 1 });
  assert.equal(toast, '已加入购物车');
  rejectWrite = true;
  await ai.addCard(tap({ id: 'apple' }));
  assert.equal(toast, '商品已下架');
  assert.deepEqual(shop.readShop().cart, { apple: 3, pear: 1 });
  pending = ai.send('还有别的吗');
  respond({ message: '稍后再试' }, 502); await pending;
  const failed = chats.at(-1).data;
  pending = ai.retry(); assert.deepEqual(chats.at(-1).data, failed);
  respond(); await pending;
  for (let i = 0; i < 4; i++) {
    pending = ai.send('继续'); respond({ ...answer, message: '长'.repeat(2000) }); await pending;
  }
  assert.equal(chats.at(-1).data.history.length, 6);
  assert.ok(chats.at(-1).data.history.every(turn => turn.content.length <= 1800));
  pending = ai.send('旧账号的查询');
  signIn('17', 'FARMER'); ai.onShow();
  assert.ok(chats.at(-1).aborted);
  respond(); await pending;
  assert.equal(ai.data.messages.length, 1);
  assert.equal(ai.data.applied, null);
  await ai.addCard(tap({ id: 'apple' }));
  assert.equal(writes.length, 2, '禁止农户加购自家商品');
  const detail = page('product-detail/index', { id: 'apple' });
  detail.askAssistant();
  assert.equal(destination, '/pages/assistant/index');
  ai.onShow();
  assert.equal(ai.data.product.name, '苹果');
  assert.equal(getApp().globalData.assistantProduct, undefined);
  pending = ai.ask(tap({ question: '查看这件商品的产地溯源' }));
  assert.equal(chats.at(-1).data.productId, 'apple');
  respond({ message: 'DEEPSEEK_API_KEY', configured: false, recommendationRequested: false }); await pending;
  assert.match(ai.data.messages.at(-1).content, /果园村/);
  assert.doesNotMatch(ai.data.messages.at(-1).content, /API_KEY/);
  pending = ai.send('介绍一下'); ai.leaveProduct(); respond(); await pending;
  assert.equal(ai.data.product, null);
  assert.equal(ai.data.messages.length, 1);
  assert.equal(ai.data.loading, false);
  console.log('通过小禾苗提问、筛选、重试、账号隔离、商品咨询、真实接口格式与购物车写入模拟检查');
}
test().catch(error => { console.error(error); process.exitCode = 1; });
