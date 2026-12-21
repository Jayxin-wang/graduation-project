// 本机冒烟测试：模拟微信页面 API 与小程序专用认证端点，不访问真实账号。
const fs = require('node:fs');
const path = require('node:path');
const ts = require('typescript');
const assert = require('node:assert/strict');
const root = path.join(__dirname, '..');
const categoryMarkup = fs.readFileSync(path.join(root, 'pages/category/index.wxml'), 'utf8');
const categoryStyles = fs.readFileSync(path.join(root, 'pages/category/index.wxss'), 'utf8');
const homeMarkup = fs.readFileSync(path.join(root, 'pages/index/index.wxml'), 'utf8');
const productCardMarkup = fs.readFileSync(path.join(root, 'components/product-card/product-card.wxml'), 'utf8');
const productCardLogic = fs.readFileSync(path.join(root, 'components/product-card/product-card.ts'), 'utf8');
const ordersMarkup = fs.readFileSync(path.join(root, 'pages/orders/index.wxml'), 'utf8');
const farmerApplyMarkup = fs.readFileSync(path.join(root, 'pages/farmer-apply/index.wxml'), 'utf8');
const farmerApplyLogic = fs.readFileSync(path.join(root, 'pages/farmer-apply/index.ts'), 'utf8');
const cartMarkup = fs.readFileSync(path.join(root, 'pages/cart/index.wxml'), 'utf8');
const farmerOrdersMarkup = fs.readFileSync(path.join(root, 'pages/farmer/orders.wxml'), 'utf8');
const addressMarkup = fs.readFileSync(path.join(root, 'pages/address/index.wxml'), 'utf8');
const addressStyles = fs.readFileSync(path.join(root, 'pages/address/index.wxss'), 'utf8');
const settingsStyles = fs.readFileSync(path.join(root, 'pages/settings/index.wxss'), 'utf8');
const userMarkup = fs.readFileSync(path.join(root, 'pages/user/index.wxml'), 'utf8');
const settingsMarkup = fs.readFileSync(path.join(root, 'pages/settings/index.wxml'), 'utf8');
const securityMarkup = fs.readFileSync(path.join(root, 'pages/account-security/index.wxml'), 'utf8');
const securityLogic = fs.readFileSync(path.join(root, 'pages/account-security/index.ts'), 'utf8');
const profileEditMarkup = fs.readFileSync(path.join(root, 'pages/profile-edit/index.wxml'), 'utf8');
const profileEditLogic = fs.readFileSync(path.join(root, 'pages/profile-edit/index.ts'), 'utf8');
assert.match(homeMarkup, /<text class="section-title">好物精选<\/text>/, '首页精选区标题已简化');
assert.doesNotMatch(homeMarkup, /hero-button|逛逛本季好物/, '首页移除海报中的逛逛按钮');
assert.ok(!homeMarkup.includes('PICKED THIS WEEK'), '首页不再显示旧的英文小标题');
assert.ok(!homeMarkup.includes('category-row') && !homeMarkup.includes('home-product-heading'), '首页精选区不再显示分类和收藏工具栏');
for (const asset of ['tomato.jpg', 'apple.jpg', 'rice.jpg', 'mushroom.jpg', 'eggs.jpg', 'milk.jpg', 'field.jpg']) {
  assert.ok(fs.existsSync(path.join(root, 'assets', asset)), 'missing local fallback asset: ' + asset);
}
assert.ok(productCardMarkup.includes('binderror="onImageError"'), '商品图加载失败时显示兜底图');
assert.ok(productCardLogic.includes("'/assets/field.jpg'"), '商品卡片使用本地图片兜底');
assert.ok(!ordersMarkup.includes('<text class="empty-icon">\u79be</text>'), '订单空状态不再显示“禾”字符');
assert.ok(ordersMarkup.includes('orders-empty-icon'), '订单空状态使用订单图标');
assert.ok(ordersMarkup.includes('我的订单') && !ordersMarkup.includes("role === 'FARMER'"), '农户订单页复用买家订单界面');
assert.ok(!cartMarkup.includes('请使用普通用户账号购物'), '农户购物车不再显示身份限制');
assert.ok(!userMarkup.includes("user.role === 'USER'"), '农户个人中心显示买家订单与购物入口');
assert.ok(farmerOrdersMarkup.includes('订单管理') && farmerOrdersMarkup.includes('合并发货'), '农户订单页提供共享订单与合并发货');
assert.ok(fs.readFileSync(path.join(root, 'services/farmer.ts'), 'utf8').includes('/farmer/products') && fs.readFileSync(path.join(root, 'services/farmer.ts'), 'utf8').includes('/farmer/orders/groups'), '农户页面通过共享后端接口读取数据');
assert.ok(fs.readFileSync(path.join(root, 'pages/farmer/index.ts'), 'utf8').includes('farmerApi.analytics'), '经营概览读取后端实时统计');
for (const name of ['index.ts','products.ts','orders.ts','comments.ts','profile.ts','product-edit.ts']) { const source = fs.readFileSync(path.join(root, 'pages/farmer', name), 'utf8'); assert.ok(!source.includes('stores/shop') && !source.includes('readShop') && !source.includes('saveShop') && !source.includes('ordersForCurrentSeller'), '农户页不得继续读写本机演示 store：' + name); }
assert.ok(farmerApplyMarkup.includes('申请成为农户') && farmerApplyMarkup.includes('选择图片'), '小程序提供农户申请资料页面');
assert.ok(!farmerApplyMarkup.includes('图片链接'), '小程序农户申请不提供图片链接输入');
assert.ok(farmerApplyLogic.includes('uploadFarmerApplicationImage'), '农户申请图片上传到后端');
assert.ok(!addressMarkup.includes('address-select'), '地址卡片左上角不再放置选择框');
assert.match(addressMarkup, /class="address-default-control"[\s\S]*?设为默认/, '默认地址勾选项位于卡片底部');
assert.match(addressStyles, /\.address-footer\s*\{[^}]*display:\s*flex/s, '地址卡片底部操作横向排列');
assert.match(settingsStyles, /\.logout-button\s*\{[^}]*display:\s*flex[^}]*align-items:\s*center[^}]*justify-content:\s*center/s, '退出按钮文字垂直、水平居中');
assert.ok(!userMarkup.includes('去逛当季好物') && !userMarkup.includes('bindtap="logout"'), '个人中心卡片不再显示逛商品和退出按钮');
assert.ok(settingsMarkup.includes('bindtap="editProfile"'), '账号设置提供编辑资料入口');
assert.ok(settingsMarkup.includes('bindtap="openSecurity"') && settingsMarkup.includes('账号安全'), '账号设置提供账号安全入口');
for (const label of ['登录手机号', '登录密码', '邮箱绑定', '注销账号']) assert.ok(securityMarkup.includes(label) || securityLogic.includes(label), '账号安全页面缺少功能：' + label);
assert.ok(securityMarkup.includes('bindtap="sendCode"') && securityMarkup.includes('bindtap="submitAction"'), '账号安全表单可发送验证码并提交');
assert.ok(securityLogic.includes('/auth/mini-security') || fs.readFileSync(path.join(root, 'services/account-security.ts'), 'utf8').includes('/auth/mini-security'), '账号安全使用小程序后端安全接口');
assert.match(userMarkup, /class="edit-button" bindtap="goProfileEdit"/, '个人中心昵称旁的铅笔直接绑定资料编辑');
assert.ok(profileEditMarkup.includes('保存资料') && profileEditMarkup.includes('个性签名'), '资料编辑页提供资料表单');
assert.ok(profileEditLogic.includes('/auth/mini-profile') || fs.readFileSync(path.join(root, 'services/auth.ts'), 'utf8').includes('/auth/mini-profile'), '资料编辑保存到共享账号资料接口');
assert.match(categoryMarkup, /class="search-bar category-searchbar"/, '分类页保留长条搜索入口');
assert.match(categoryMarkup, /class="category-tabs-sticky"[\s\S]*?class="category-tabs"/, '分类导航位于吸顶容器中');
assert.match(categoryStyles, /\.category-tabs-sticky\s*\{[^}]*position:\s*sticky[^}]*top:\s*0/s, '分类导航吸顶于可视区域顶部');
assert.match(categoryMarkup, /class="back-to-top" bindtap="scrollToTop"/, '分类页提供回到顶部按钮');
assert.doesNotMatch(categoryMarkup, /wx:if="\{\{showBackToTop\}\}"[^>]*class="back-to-top"/, '分类页回顶按钮不受滚动阈值限制');
assert.match(homeMarkup, /class="back-to-top" bindtap="scrollToTop"/, '首页提供回到顶部按钮');
assert.doesNotMatch(homeMarkup, /wx:if="\{\{showBackToTop\}\}"[^>]*class="back-to-top"/, '首页回顶按钮不受滚动阈值限制');
const sharedStyles = fs.readFileSync(path.join(root, 'styles/common.wxss'), 'utf8');
assert.match(sharedStyles, /\.back-to-top\s*\{[^}]*position:\s*fixed/s, '回顶按钮使用固定悬浮样式');
assert.ok(fs.existsSync(path.join(root, 'assets/icons/arrow-up.svg')), '回顶按钮使用本地图标素材');
for (const removedElement of ['floating-cart', 'top-actions', 'mall-hero', 'catalog-heading']) {
  assert.ok(!categoryMarkup.includes(removedElement), 'unexpected category markup: ' + removedElement);
  assert.ok(!categoryStyles.includes(removedElement), 'unexpected category style: ' + removedElement);
}
assert.equal((categoryStyles.match(/{/g) || []).length, (categoryStyles.match(/}/g) || []).length, '分类页样式括号必须配对');
const app = require('../app.json');
const tabPaths = app.tabBar.list.map(tab => tab.pagePath);
assert.deepEqual(tabPaths, ['pages/index/index', 'pages/category/index', 'pages/assistant/index', 'pages/cart/index', 'pages/user/index']);
assert.ok(app.pages.includes('pages/orders/index'), '我的订单仍是可返回的普通页面');
const storage = new Map();
const server = require('./order-server.cjs');
const tick = () => new Promise(resolve => setImmediate(resolve));
const accounts = {
  '13800000001': { token: 'u'.repeat(43), user: { id: '101', nickname: '体验用户', phone: '13800000001', email: null, role: 'USER' } },
  '13800000002': { token: 'f'.repeat(43), user: { id: '102', nickname: '体验农户', role: 'FARMER' } }
};
let current, instance, events, destination, requests = 0, farmerBusinessCalls = [], failNextNavigate = false, failNextFarmerNavigations = 0, farmerNavigationFailures = 0;
let lastPageScrollTo;
require.extensions['.ts'] = (mod, file) => {
  const { outputText } = ts.transpileModule(fs.readFileSync(file, 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2018 }
  });
  mod._compile(outputText, file);
};
function navigate(options) {
  if (options.url) {
    destination = options.url;
    events = options.events;
    assert.ok(app.pages.includes(destination.slice(1).split('?')[0]), destination);
  }
  if (failNextNavigate && options.url === '/pages/login/index' && options.fail) {
    failNextNavigate = false;
    options.fail({ errMsg: 'navigateTo:fail test' });
  } else if (failNextFarmerNavigations > 0 && options.url === '/pages/farmer-apply/index' && options.fail) {
    failNextFarmerNavigations--;
    farmerNavigationFailures++;
    options.fail({ errMsg: 'navigation:fail test' });
  } else options.success?.({ errMsg: 'ok' });
}
global.wx = {
  getDeviceInfo: () => ({ platform: 'devtools' }),
  getStorageSync: key => structuredClone(storage.get(key)),
  setStorageSync: (key, value) => storage.set(key, structuredClone(value)),
  removeStorageSync: key => storage.delete(key),
  showToast() {}, showModal: options => options.success?.({ confirm: true, content: '谢谢反馈' }),
  pageScrollTo(options) { lastPageScrollTo = options; },
  request(options) {
    requests++;
    const path = options.url.split('/api')[1];
    const token = options.header?.Authorization?.replace(/^Bearer /, '');
    const account = Object.values(accounts).find(item => item.token === token);
    if (path === '/catalog' || path.startsWith('/orders') || /^\/auth\/mini-(cart|favorites|addresses)/.test(path)) return server.respond(options, path, account);
    let statusCode = 200, data = {};
    if (path === '/auth/mini-wechat') data = { enabled: false, bound: false };
    else if (path === '/auth/mini-password') {
      const found = accounts[options.data.phone];
      if (!found || options.data.password !== 'correct-password' || !options.data.agreed) {
        statusCode = 401; data = { message: '账号或密码错误' };
      } else data = { token: found.token, user: found.user };
    } else if (path === '/auth/mini-me') {
      if (!account) { statusCode = 401; data = { message: '登录已过期' }; }
      else data = { user: account.user };
    } else if (path === '/farmer/statistics') {
      farmerBusinessCalls.push({ path, method: options.method, token });
      if (!account || account.user.role !== 'FARMER') { statusCode = 403; data = { message: '需要已认证的农户身份' }; }
      else data = { productCount: 3, orderCount: 2, salesQuantity: 5, salesAmount: 88.5 };
    } else if (path.startsWith('/farmer/products')) {
      farmerBusinessCalls.push({ path, method: options.method, token });
      if (!account || account.user.role !== 'FARMER') { statusCode = 403; data = { message: '需要已认证的农户身份' }; }
      else if (options.method === 'PUT') data = { id: 'p1', published: options.data.published };
      else data = { items: [], total: 0, page: 0, size: 100, maxProductImages: 8, supportsProvenance: true, provenanceVersion: 1 };
    } else if (path === '/auth/mini-logout') data = { message: '已退出登录' };
    else if (path === '/auth/mini-security/codes') data = { message: '本地开发验证码已生成', retryAfterSeconds: 0, expiresInSeconds: 300, developmentCode: '246810' };
    else if (path === '/auth/mini-security/email') {
      if (!account) { statusCode = 401; data = { message: '登录已过期' }; }
      else { account.user.email = options.data.email; data = { user: account.user }; }
    } else if (path === '/auth/mini-security/password') data = { message: '密码已修改，请重新登录' };
    else { statusCode = 404; data = { message: `测试接口不存在：${path}` }; }
    options.success({ statusCode, data });
  },
  showLoading() {}, hideLoading() {},
  chooseMedia(options) { options.success?.({ tempFiles: [{ tempFilePath: '/tmp/cover-test.jpg' }] }); },
  getFileSystemManager: () => ({ saveFile(options) { options.success?.({ savedFilePath: '/userdata/cover-test.jpg', errMsg: 'saveFile:ok' }); } }),
  switchTab(options) { assert.ok(tabPaths.includes(options.url.slice(1)), options.url); navigate(options); },
  navigateTo: navigate, redirectTo: navigate, reLaunch: navigate, navigateBack() {}
};
global.App = value => { instance = value; };
global.getApp = () => instance;
global.Page = global.Component = value => { current = value; };
require('../app.ts');
const definitions = new Map();
for (const file of [...app.pages, 'components/product-card/product-card']) {
  const base = path.join(root, file);
  for (const ext of ['.ts', '.json', '.wxml', '.wxss']) assert.ok(fs.existsSync(base + ext), file + ext);
  const config = JSON.parse(fs.readFileSync(base + '.json', 'utf8'));
  for (const component of Object.values(config.usingComponents || {})) assert.ok(fs.existsSync(path.join(root, component + '.ts')));
  current = null;
  require(base + '.ts');
  assert.ok(current, file);
  const markup = fs.readFileSync(base + '.wxml', 'utf8');
  const bindings = markup.matchAll(/(?:bind|catch):?\w+="(\w+)"/g);
  for (const [, name] of bindings) assert.equal(typeof (current.methods || current)[name], 'function', file + ' ' + name);
  definitions.set(file, current);
}
for (const tab of app.tabBar.list) {
  assert.ok(definitions.has(tab.pagePath));
  for (const icon of [tab.iconPath, tab.selectedIconPath]) assert.ok(fs.existsSync(path.join(root, icon)));
}
function page(name, options = {}) {
  const spec = definitions.get('pages/' + name);
  const channel = events;
  const result = {
    ...spec, data: structuredClone(spec.data),
    setData(values, callback) {
      for (const [key, value] of Object.entries(values)) {
        const keys = key.replace(/\[(\d+)\]/g, '.$1').split('.');
        const prop = keys.pop();
        keys.reduce((obj, k) => obj[k], this.data)[prop] = value;
      }
      callback?.();
    },
    getOpenerEventChannel: () => ({ emit: (name, value) => channel[name](value) })
  };
  result.onLoad?.(options);
  result.onShow?.();
  return result;
}
const shop = require('../stores/shop.ts');
const auth = require('../services/auth.ts');
const session = require('../stores/session.ts');
const tap = dataset => ({ currentTarget: { dataset } });
const input = (field, value) => ({ ...tap({ field }), detail: { value } });
const form = value => ({ detail: { value } });
async function signIn(phone) {
  const login = page('login/index');
  login.onAgreement({ detail: { value: ['agree'] } });
  await login.submitPassword(form({ phone, password: 'correct-password' }));
  assert.equal(destination, '/pages/user/index');
  return login;
}
async function smoke() {
  assert.ok(!('demo' in auth) && !('previewAs' in auth), '正式身份不依赖演示切换');
  const me = page('user/index');
  const home = page('index/index');
  home.scrollToTop();
  assert.deepEqual(lastPageScrollTo, { scrollTop: 0, duration: 300 }, '首页回顶按钮平滑滚到顶部');
  home.onFavorite({ detail: { id: 'apple' } });
  assert.equal(destination, '/pages/login/index');
  assert.deepEqual(shop.readShop().favorites, []);
  failNextNavigate = true;
  me.login();
  assert.equal(destination, '/pages/login/index', '登录页导航失败时自动尝试替代跳转');
  const login = page('login/index');
  const beforeAgreement = requests;
  await login.submitPassword(form({ phone: '13800000001', password: 'correct-password' }));
  assert.equal(requests, beforeAgreement, '未同意协议时不发送认证请求');
  await signIn('13800000001');
  assert.equal(auth.requireBuyer(), true);
  assert.equal(auth.requireFarmer(), false);
  await auth.restoreSession();
  assert.equal(me.data.user, null, '不同页面实例不共享响应式 data');
  await me.onShow();
  assert.equal(me.data.user.id, '101');
  me.goOrders(tap({ tab: '全部' }));
  assert.equal(destination, '/pages/orders/index');
  for (const status of me.data.orderStatuses) {
    me.goOrders(tap({ tab: status.filter }));
    assert.match(destination, /^\/pages\/orders\/index\?tab=\d+$/);
    const orders = page('orders/index', { tab: destination.split('=')[1] });
    assert.equal(orders.data.activeTab, status.filter);
    orders.onShow();
    assert.equal(orders.data.activeTab, status.filter, '详情返回不重置当前筛选');
  }
  me.goProfileEdit();
  assert.equal(destination, '/pages/profile-edit/index', '昵称旁铅笔直达编辑资料页');
  me.goSettings();
  assert.equal(destination, '/pages/settings/index', '账号设置入口仍跳转账号设置页');
  const search = page('search/index');
  search.onHotTap(tap({ value: '苹果' }));
  assert.deepEqual(search.data.results.map(item => item.id), ['apple']);
  const category = page('category/index');
  category.scrollToTop();
  assert.deepEqual(lastPageScrollTo, { scrollTop: 0, duration: 300 }, '分类页回顶按钮平滑滚到顶部');
  category.onCategoryTap(tap({ category: '蔬菜' }));
  category.onSort({ detail: { value: '1' } });
  assert.deepEqual(category.data.products.map(item => item.id), ['pumpkin', 'tomato']);
  const detail = page('product-detail/index', { id: 'tomato' });
  detail.toggleFavorite();
  assert.equal(page('favorites/index').data.products[0].id, 'tomato');
  detail.changeQuantity(tap({ step: '1' }));
  detail.addCart();
  assert.ok(shop.changeCart('apple', 1));
  assert.equal(shop.changeCart('apple', 100), false);
  const cart = page('cart/index');
  assert.equal(cart.data.total, '61.60');
  cart.selectLine(tap({ id: 'apple', selected: '0' }));
  assert.equal(cart.data.total, '33.60');
  await cart.checkout();
  assert.equal(destination, '/pages/checkout/index?fromCart=1');
  const checkout = page('checkout/index', { fromCart: '1' });
  checkout.chooseAddress();
  const address = page('address/index', { select: '1' });
  address.edit(tap({}));
  for (const [field, value] of Object.entries({ receiver: '体验用户', phone: '13800000000', detail: '测试街一号' })) address.input(input(field, value));
  address.input(input('province', '测试省'));
  await address.save();
  assert.equal(server.store(101).addresses.length, 0, '不再用占位文字保存不完整的地址');
  address.input(input('city', '测试市'));
  address.input(input('district', '测试区'));
  await address.save(); await checkout.onShow();
  assert.equal(checkout.data.address.receiver, '体验用户');
  assert.equal(checkout.data.address.detail, '测试省 测试市 测试区 测试街一号');
  assert.equal(shop.readShop().addresses.find(item => item.isDefault).id, checkout.data.chosenId);
  address.edit(tap({ id: checkout.data.chosenId }));
  assert.equal(address.data.form.detail, '测试街一号', '地址编辑不会重复拼接省市区');
  await Promise.all([checkout.submitOrder(), checkout.submitOrder()]);
  const buyer = server.store(101);
  assert.equal(buyer.orders.length, 1, '连点提交只创建一单');
  assert.ok(!('orders' in shop.readShop()), '订单不依赖本机缓存');
  assert.deepEqual(shop.readShop().cart, { apple: 1 });
  assert.deepEqual(buyer.cart, { apple: { quantity: 1, selected: false } });
  const no = buyer.orders[0].id;
  assert.equal(destination, '/pages/orders/detail?no=' + no);
  const order = page('orders/detail', { no });
  await tick();
  assert.equal(order.data.order.status, 'UNPAID');
  assert.equal(order.data.order.total, '33.60');
  assert.equal(order.data.order.lines[0].merchant, '番茄农场');
  await order.act(tap({ action: 'pay' }));
  assert.equal(order.data.order.status, 'PAID');
  await me.onShow();
  assert.equal(me.data.orderStatuses[1].count, 1);
  global.getCurrentPages = () => [{ route: 'pages/cart/index' }, order];
  order.goOrders();
  assert.equal(destination, '/pages/orders/index', '结算后从详情替换到订单页');
  let returned = false;
  wx.navigateBack = () => { returned = true; };
  global.getCurrentPages = () => [{ route: 'pages/orders/index' }, order];
  order.goOrders();
  assert.ok(returned, '从订单列表进入详情时返回原列表');
  const shipped = buyer.orders[0];
  shipped.status = 'SHIPPED';
  Object.assign(shipped.items[0], { status: 'SHIPPED', trackingNumber: 'SF00123' });
  await order.onShow();
  const itemId = shipped.items[0].id;
  assert.equal(order.data.order.lines[0].trackingNumber, 'SF00123');
  await order.act(tap({ action: 'receipt', id: itemId }));
  const pendingReviews = page('orders/index', { tab: '4' });
  await tick();
  assert.equal(pendingReviews.data.orders.length, 1);
  order.toggleReview(tap({ id: itemId }));
  order.rate(tap({ dimension: 1, value: 4 }));
  order.onReviewInput(form('包装很好'));
  await order.submitReview();
  assert.equal(buyer.reviews[0].logisticsRating, 4);
  assert.equal(order.data.order.lines[0].reviewed, true);
  await pendingReviews.onShow();
  assert.equal(pendingReviews.data.orders.length, 0);
  const direct = page('checkout/index', { id: 'apple', quantity: '2' });
  await tick();
  await direct.submitOrder();
  assert.deepEqual(buyer.cart, { apple: { quantity: 1, selected: false } }, '立即购买不得改写购物车');
  const cancel = page('orders/detail', { no: buyer.orders[0].id });
  await tick();
  await cancel.act(tap({ action: 'pay' }));
  await cancel.act(tap({ action: 'cancel' }));
  assert.equal(cancel.data.order.status, 'REFUNDED');
  const writes = buyer.cartWrites;
  buyer.cart = {}; // 另一端刚结算了苹果
  shop.toggleFavorite('apple');
  await tick();
  assert.equal(buyer.cartWrites, writes, '收藏不应写回旧购物车');
  assert.deepEqual(buyer.favorites, ['tomato', 'apple']);
  buyer.favorites.push('eggs');
  await home.onFavorite({ detail: { id: 'rice' } });
  assert.deepEqual(shop.readShop().favorites, ['tomato', 'apple', 'eggs'], '冲突时不覆盖另一端的收藏');
  assert.equal(home.data.products.find(item => item.id === 'rice').liked, false, '冲突后页面撤销未保存的收藏');
  assert.equal(home.data.products.find(item => item.id === 'eggs').liked, true, '冲突后页面显示另一端最新收藏');
  shop.changeCart('apple', 1);
  await assert.rejects(shop.flushCart(), /购物车已变化/);
  assert.deepEqual(buyer.cart, {});
  assert.deepEqual(shop.readShop().cart, {});
  await shop.syncAccountData();
  buyer.favorites = ['apple'];
  buyer.cart = { tomato: { quantity: 1, selected: true } };
  await detail.onShow();
  assert.equal(detail.data.product.liked, false, '返回详情后同步其他端的取消收藏');
  assert.equal(detail.data.cartSpace, detail.data.limit - 1, '返回详情后同步其他端的已购数量');
  buyer.cart = {};
  await detail.addCart();
  assert.equal(detail.data.cartSpace, detail.data.limit, '加购冲突后按服务器数据回滚剩余可加数量');
  await shop.syncAccountData();
  const uncertain = page('checkout/index', { id: 'apple' });
  await tick();
  buyer.timeout = true;
  await uncertain.submitOrder();
  buyer.timeout = false;
  assert.equal(uncertain.data.ready, false);
  assert.equal(destination, '/pages/orders/index', '超时先核对订单，不自动重复购买');
  const buyerShopKey = [...storage.keys()].find(key => key.startsWith('hefengji:shop:') && key.endsWith(':101'));
  assert.ok(buyerShopKey);
  await auth.logout();
  assert.equal(page('orders/detail', { no }).data.order, null);
  assert.equal(shop.catalog().some(item => item.liked), false);
  const farmerLogin = await signIn('13800000002');
  assert.equal(auth.requireFarmer(), true, '农户身份由后端会话恢复');
  assert.equal(auth.requireBuyer(), true, '升级农户保留普通用户的买家购物权限');
  const other = page('orders/detail', { no });
  await tick();
  assert.equal(other.data.order, null, '账号数据按用户隔离');
  assert.equal(shop.changeCart('tomato', 1), false, '农户不能购买自己的商品');
  const farmerData = server.store(102);
  farmerData.addresses.push({ id: 90, recipient: '体验农户', phone: '13800000002', detailAddress: '测试街二号', defaultAddress: true });
  const farmerCart = page('cart/index');
  assert.equal(farmerCart.data.role, 'FARMER');
  assert.ok(shop.changeCart('apple', 1), '农户可将商品加入自己的购物车');
  farmerCart.refresh();
  assert.equal(farmerCart.data.cartCount, 1);
  const farmerCheckout = page('checkout/index', { fromCart: '1' });
  await tick();
  await farmerCheckout.submitOrder();
  assert.equal(farmerData.orders.length, 1, '农户可按普通买家流程提交订单');
  const farmerOrderNo = farmerData.orders[0].id;
  const farmerOrders = page('orders/index');
  await tick();
  assert.equal(farmerOrders.data.orders.length, 1, '农户订单页显示买家订单');
  farmerOrders.openOrder(tap({ no: farmerOrderNo }));
  assert.equal(destination, '/pages/orders/detail?no=' + farmerOrderNo);
  const farmerBuyerDetail = page('orders/detail', { no: farmerOrderNo });
  await tick();
  assert.equal(farmerBuyerDetail.data.order.status, 'UNPAID');
  await farmerBuyerDetail.act(tap({ action: 'pay' }));
  assert.equal(farmerBuyerDetail.data.order.status, 'PAID');
  const farmerSalesMarkup = fs.readFileSync(path.join(root, 'pages/farmer/orders.wxml'), 'utf8');
  assert.ok(farmerSalesMarkup.includes('订单管理') && fs.readFileSync(path.join(root, 'pages/farmer/orders.ts'), 'utf8').includes('farmerApi.orders'), '农户销售订单改为共享后端接口');
  const farmerProfile = page('user/index');
  farmerProfile.refreshPanels(session.getStoredUser());
  assert.equal(farmerProfile.data.shortcuts.length, 3, '农户个人中心显示收藏、购物袋和收货地址入口');
  assert.equal(farmerProfile.data.orderStatuses.length, 5, '农户个人中心显示完整买家订单状态');
  farmerProfile.goOrders(tap({ tab: '待发货' }));
  assert.equal(destination, '/pages/orders/index?tab=2');
  assert.equal(shop.readShop().products.find(item => item.id === 'apple').ownerId, undefined, '自营商品没有农户归属');
  const farmer = page('farmer/index');
  assert.ok(farmer.data.owner === '体验农户' || farmer.data.owner === '', '农户工作台按当前身份加载');
  const farmerApi = require('../services/farmer.ts').farmerApi;
  const farmerStats = await farmerApi.statistics();
  assert.equal(farmerStats.salesAmount, 88.5, '农户经营指标从共享后端读取');
  assert.equal(farmerBusinessCalls.at(-1).path, '/farmer/statistics');
  assert.equal(farmerBusinessCalls.at(-1).token, accounts['13800000002'].token, '农户 API 通过当前登录的 Bearer 凭证访问');
  const farmerFiles = fs.readFileSync(path.join(root, 'pages/farmer/product-edit.ts'), 'utf8');
  assert.ok(farmerFiles.includes('uploadProductImage') && farmerFiles.includes('createProduct'), '商品编辑上传并保存到共享接口');
  const farmerProductsLogic = fs.readFileSync(path.join(root, 'pages/farmer/products.ts'), 'utf8');
  assert.ok(farmerProductsLogic.includes('publishProduct'), '商品上下架通过共享后端接口');
  const farmerCommentsLogic = fs.readFileSync(path.join(root, 'pages/farmer/comments.ts'), 'utf8');
  assert.ok(farmerCommentsLogic.includes('replyComment'), '评论回复通过共享后端接口');
  await auth.logout();
  await signIn('13800000001');
  shop.resetShop();
  const restored = page('orders/index');
  await tick();
  assert.equal(restored.data.orders.length, 2, '退出、换号和清理缓存后可从服务器恢复订单');
  assert.equal(restored.data.orders[1].id, no);
  const settings = page('settings/index');
  settings.openFarmerApply();
  assert.equal(destination, '/pages/farmer-apply/index', '账号设置可进入农户申请资料页');
  failNextFarmerNavigations = 2;
  settings.openFarmerApply();
  assert.equal(destination, '/pages/farmer-apply/index', '常规跳转和替换跳转失败时通过清栈跳转打开申请页');
  assert.equal(farmerNavigationFailures, 2, '农户申请页面执行跳转失败兜底');
  settings.openSecurity();
  assert.equal(destination, '/pages/account-security/index', '账号设置可进入账号安全');
  const security = page('account-security/index');
  assert.deepEqual(security.data.rows.map(row => row.key), ['phone', 'password', 'email', 'delete']);
  security.openAction(tap({ action: 'email' }));
  security.onInput(input('currentPassword', 'correct-password'));
  security.onInput(input('email', 'fresh@example.com'));
  await security.sendCode();
  assert.equal(security.data.developmentCode, '246810');
  security.onInput(input('code', '246810'));
  await security.performAction();
  assert.equal(session.getStoredUser().email, 'fresh@example.com', '邮箱绑定后更新当前共享账号资料');
  security.openAction(tap({ action: 'password' }));
  for (const [field, value] of Object.entries({ currentPassword: 'correct-password', newPassword: 'Changed-password-42', confirmPassword: 'Changed-password-42' })) security.onInput(input(field, value));
  await security.performAction();
  assert.equal(session.getStoredUser(), null, '修改密码后清除已撤销的本机登录会话');
  await new Promise(resolve => setTimeout(resolve, 550));
  assert.equal(destination, '/pages/user/index', '安全凭证变更后回到我的页重新登录');
  assert.ok(buyerShopKey);
  console.log(`通过首页精选区和图片兜底、分类页布局、${app.pages.length} 个页面、登录跳转、后端身份恢复、账号安全操作、账号隔离、共享购物车、订单与评价检查`);
}
if (require.main === module) smoke().catch(error => { console.error(error); process.exitCode = 1; });
module.exports = { page, shop, auth };
