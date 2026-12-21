const test = require('node:test');
const assert = require('node:assert/strict');
const { setImmediate: tick } = require('node:timers/promises');
const { page, shop } = require('./smoke.cjs');
const server = require('./order-server.cjs');
const session = require('../stores/session.ts');
const tap = dataset => ({ currentTarget: { dataset } });
const ok = (req, data) => req.success({ statusCode: 200, data: structuredClone(data) });
const address = id => ({ id, recipient: '小禾', phone: '13800000001', province: '浙江省', city: '杭州市',
  district: '西湖区', detailAddress: '测试路' + id + '号', defaultAddress: id === 1 });
function login(farmer = false) {
  const user = { id: farmer ? '102' : '101', phone: farmer ? '13800000002' : '13800000001', nickname: '小禾', role: farmer ? 'FARMER' : 'USER' };
  session.saveSession({ user, token: (farmer ? 'f' : 'u').repeat(43) });
}
function intercept(t, handle) {
  const original = wx.request;
  t.mock.method(wx, 'request', options => handle(options, options.url.split('/api')[1], () => original(options)));
}
test('目录：冷启动不展示演示商品，断网保留上次结果，空目录清除旧货，重试恢复', async t => {
  assert.deepEqual(shop.catalog(), []);
  let mode = 'online';
  intercept(t, (req, path, next) => {
    if (path !== '/catalog' || mode === 'online') return next();
    if (mode === 'offline') return req.fail({});
    return ok(req, { products: [] });
  });
  const home = page('index/index');
  await tick();
  assert.ok(home.data.products.length > 0);
  mode = 'offline';
  home.onShow(); await tick();
  assert.ok(home.data.products.length > 0);
  assert.equal(home.data.catalogFailed, true);
  mode = 'empty';
  home.onShow(); await tick();
  assert.equal(home.data.catalogFailed, false);
  assert.deepEqual(home.data.products, []);
  assert.deepEqual(shop.catalog(), []);
  const category = page('category/index'); await tick();
  assert.deepEqual(category.data.products, []);
  mode = 'online';
  await category.reloadCatalog();
  assert.ok(category.data.products.length > 0);
});

test('地址：默认切换失败不改勾选，成功后删除自动补选，连点只新增一条', async t => {
  login();
  server.store(101).addresses = [address(1), address(2)];
  let offline = true;
  const writes = [];
  intercept(t, (req, path, next) => {
    if (path.endsWith('/default') && offline) return req.fail({});
    if (req.method !== 'GET') writes.push(req.method + ' ' + path);
    return next();
  });
  const book = page('address/index'); await tick();
  book.select(tap({ id: '2' })); await tick();
  assert.equal(book.data.selectedId, '1');
  offline = false;
  book.select(tap({ id: '2' })); await tick();
  assert.deepEqual(book.data.addresses.filter(a => a.isDefault).map(a => a.id), ['2']);
  book.remove(tap({ id: '2' })); await tick();
  assert.equal(book.data.selectedId, '1');
  book.edit(tap({}));
  book.setData({ form: { ...book.data.addresses[0], id: '', detail: '新地址', isDefault: false } });
  await Promise.all([book.save(), book.save()]);
  assert.deepEqual(writes, ['PUT /auth/mini-addresses/2/default', 'DELETE /auth/mini-addresses/2', 'POST /auth/mini-addresses']);
  assert.equal(book.data.addresses.length, 2);
});

for (const status of [409, 0]) test(`结算：${status || '超时'} 后返回页面不能重复提交旧订单`, async t => {
  login();
  server.store(101).addresses = [address(1)];
  await shop.syncCatalog();
  let submitted = 0;
  intercept(t, (req, path, next) => {
    if (path !== '/orders/buy-now') return next();
    submitted++;
    if (!status) return req.fail({});
    req.success({ statusCode: status, data: { message: '商品价格有变动' } });
  });
  const checkout = page('checkout/index', { id: 'apple' }); await tick();
  await Promise.all([checkout.submitOrder(), checkout.submitOrder()]);
  await checkout.onShow(); await checkout.submitOrder();
  assert.equal(submitted, 1);
  assert.equal(checkout.data.ready, false);
  assert.equal(checkout.data.blocked, status ? 'reselect' : 'review');
});

test('评价管理：筛选可逆，双击回复只保存一次，列表随后更新', async t => {
  login(true);
  const items = [{ id: 1, reply: '' }, { id: 2, reply: '已回复' }];
  const replies = [];
  intercept(t, (req, path) => {
    if (req.method === 'GET') return ok(req, { items, total: items.length });
    replies.push(req.method + ' ' + path);
    items[0].reply = req.data.reply;
    ok(req, items[0]);
  });
  const reviews = page('farmer/comments'); await tick();
  for (const [filter, ids] of [['待回复', [1]], ['已回复', [2]], ['全部评价', [1, 2]]]) {
    reviews.selectFilter(tap({ filter }));
    assert.deepEqual(reviews.data.comments.map(c => c.id), ids);
  }
  await Promise.all([reviews.reply(tap({ id: 1 })), reviews.reply(tap({ id: 1 }))]);
  assert.deepEqual(replies, ['PUT /farmer/comments/1/reply']);
  assert.equal(reviews.data.comments[0].reply, '谢谢反馈');
});

for (const name of ['comments', 'products', 'orders']) test(`农户 ${name}：并发刷新、分页失败重试与旧响应`, async t => {
  login(true);
  const queue = [];
  intercept(t, req => queue.push(req));
  const list = page('farmer/' + name);
  const latest = list.refresh();
  ok(queue[1], { items: [{ id: 'new', items: [] }], total: 2 }); await latest;
  ok(queue[0], { items: [{ id: 'old', items: [] }], total: 1 }); await tick();
  assert.deepEqual(list.data[name].map(row => row.id), ['new']);
  list.loadMore(); queue[2].fail({}); await tick();
  assert.ok(list.data.error);
  list.loadMore();
  assert.match(queue[3].url, /page=1&/);
  ok(queue[3], { items: [{ id: 'next', items: [] }], total: 2 }); await tick();
  assert.deepEqual(list.data[name].map(row => row.id), ['new', 'next']);
  assert.equal(list.data.hasMore, false);
});

test('农户：上下架、物流格式校验、连点单件发货和合并发货使用微信支持的请求', async t => {
  login(true);
  const writes = [];
  let tracking = 'x';
  t.mock.method(wx, 'showModal', options => options.success?.({ confirm: true, content: tracking }));
  intercept(t, (req, path) => {
    if (req.method === 'GET') {
      const items = path.includes('products') ? [{ id: 'p1', approvalStatus: 'APPROVED', published: true }] : [];
      return ok(req, { items, total: items.length });
    }
    writes.push([req.method, path, req.data]); ok(req, {});
  });
  const products = page('farmer/products'), orders = page('farmer/orders'); await tick();
  await products.toggleProduct(tap({ id: 'p1' }));
  await orders.shipGroup(tap({ id: 1 }));
  tracking = 'SF-123456';
  await Promise.all([orders.shipItem(tap({ id: 2 })), orders.shipItem(tap({ id: 2 }))]);
  await orders.shipGroup(tap({ id: 1 }));
  assert.deepEqual(writes, [
    ['PUT', '/farmer/products/p1/publication', { published: false }],
    ['POST', '/farmer/orders/2/shipment', { trackingNumber: tracking }],
    ['POST', '/farmer/orders/1/shipment-group', { trackingNumber: tracking }]
  ]);
});

test('发布商品：选图上传、失败重试、成功返回前防止重复创建', async t => {
  login(true);
  let uploads = 0, writes = 0;
  t.mock.method(wx, 'chooseMedia', options => options.success({ tempFiles: [{ tempFilePath: '/tmp/photo.jpg' }] }));
  wx.uploadFile = options => { uploads++; options.success({ statusCode: 200, data: '{"url":"/api/product-images/abc.jpg"}' }); };
  t.after(() => { delete wx.uploadFile; });
  intercept(t, req => { if (++writes === 1) return req.success({ statusCode: 400, data: { message: '请补充资料' } }); ok(req, {}); });
  const editor = page('farmer/product-edit');
  editor.setData({ form: { ...editor.data.form, name: '白菜', price: '5.00', stock: '5', origin: '杭州', description: '当季白菜' } });
  editor.chooseImages();
  await editor.saveProduct(); await editor.saveProduct(); await editor.saveProduct();
  assert.equal(uploads, 1); assert.equal(writes, 2);
});

const farm = { applicantName: '小禾', contactPhone: '13800000001', villageTown: '禾风镇', baseName: '禾风农场',
  baseAddress: '禾风镇测试路', productTypes: '蔬菜', baseIntro: '当季蔬菜', applicationNote: '申请销售',
  baseImages: ['/api/farmer-images/101-base.jpg'] };
function imageMocks(t) {
  const downloads = [];
  wx.downloadFile = req => { downloads.push(req); req.success({ statusCode: 200, tempFilePath: '/tmp/' + req.url.split('/').pop() }); };
  wx.uploadFile = req => req.success({ statusCode: 200, data: '{"url":"/api/farmer-images/101-added.jpg"}' });
  t.after(() => { delete wx.downloadFile; delete wx.uploadFile; });
  return downloads;
}

test('农户入驻：退回材料原图、补图、协议校验和重新提交，不向外部链接发送登录信息', async t => {
  login();
  const downloads = imageMocks(t), posts = [];
  intercept(t, req => {
    if (req.method === 'GET') return ok(req, { application: { ...farm, status: 'REJECTED',
      identityImages: ['/api/farmer-images/101-id.jpg'], operationImages: ['https://example.invalid/old.jpg'] } });
    posts.push(req.data); ok(req, { application: { status: 'PENDING' } });
  });
  const form = page('farmer-apply/index'); await tick();
  assert.equal(form.data.status, 'REJECTED');
  assert.deepEqual(form.data.previews.identityImages, ['/tmp/101-id.jpg', '']);
  assert.deepEqual(form.data.previews.baseImages, ['/tmp/101-base.jpg']);
  assert.equal(downloads.length, 2);
  assert.ok(downloads.every(r => r.header.Authorization === 'Bearer ' + session.getToken()));
  form.removeImage(tap({ key: 'identityImages', index: 1 }));
  await form.chooseImages(tap({ key: 'baseImages' })); await tick();
  await form.submit();
  assert.match(form.data.error, /协议/);
  form.onAgree({ detail: { value: ['agree'] } });
  await form.submit(); await form.submit();
  assert.equal(posts.length, 1);
  assert.deepEqual(posts[0].baseImages, [...farm.baseImages, '/api/farmer-images/101-added.jpg']);
  assert.equal(form.data.status, 'PENDING');
});

test('农户资料：从相册返回保留草稿，保存后刷新名称，切换账号后不接收旧结果', async t => {
  login(true); imageMocks(t);
  let pending, delay = false;
  intercept(t, req => {
    if (req.method === 'GET') return ok(req, farm);
    if (delay) { pending = req; return; }
    ok(req, { profile: req.data, user: { ...session.getStoredUser(), farmerName: req.data.baseName } });
  });
  const editor = page('farmer/profile'); await tick();
  editor.onInput({ ...tap({ field: 'baseName' }), detail: { value: '小禾菜园' } });
  editor.chooseImages(); editor.onShow?.(); await tick();
  assert.equal(editor.data.form.baseName, '小禾菜园');
  assert.equal(editor.data.form.baseImages.length, 2);
  await editor.saveProfile();
  assert.equal(session.getStoredUser().farmerName, '小禾菜园');
  delay = true;
  const oldUser = session.getStoredUser(), write = editor.saveProfile();
  let destination;
  t.mock.method(wx, 'switchTab', options => { destination = options.url; });
  session.saveSession({ token: 'b'.repeat(43), user: { ...oldUser, id: '103', farmerName: '另一家农场' } });
  editor.onShow();
  ok(pending, { profile: farm, user: oldUser }); await write;
  assert.equal(session.getStoredUser().id, '103');
  assert.equal(destination, '/pages/user/index');
  assert.equal(editor.data.form.baseName, ''); assert.deepEqual(editor.data.imageUrls, []);
});

test('农户资料：下拉刷新先确认，取消保留草稿，确认才重新读取', async t => {
  login(true); imageMocks(t);
  let reads = 0, confirm = false, stopped = 0;
  intercept(t, req => { reads++; ok(req, farm); });
  wx.stopPullDownRefresh = () => { stopped++; };
  t.after(() => { delete wx.stopPullDownRefresh; });
  t.mock.method(wx, 'showModal', options => options.success({ confirm }));
  const editor = page('farmer/profile'); await tick();
  editor.onInput({ ...tap({ field: 'baseName' }), detail: { value: '未保存的基地名' } });
  await editor.onPullDownRefresh(); await tick();
  assert.equal(reads, 1); assert.equal(editor.data.form.baseName, '未保存的基地名');
  confirm = true;
  await editor.onPullDownRefresh(); await tick();
  assert.equal(reads, 2); assert.equal(editor.data.form.baseName, farm.baseName);
  assert.equal(editor.data.dirty, false); assert.equal(stopped, 2);
});

test('农户概览：7 天/30 天切换，零销售与统计接口失败重试', async t => {
  login(true);
  let offline = false;
  intercept(t, (req, path) => {
    if (offline) return req.fail({});
    if (path === '/farmer/statistics') return ok(req, { productCount: 3, orderCount: 1, salesQuantity: 4, salesAmount: 88.5 });
    const hasSale = path.endsWith('days=30');
    ok(req, { period: { salesAmount: hasSale ? 88.5 : 0, paidOrderCount: hasSale ? 1 : 0 },
      trend: [{ date: '2026-12-01', amount: hasSale ? 88.5 : 0 }], orderStatuses: [{ label: '已完成', count: hasSale ? 1 : 0 }] });
  });
  const dash = page('farmer/index'); await tick();
  assert.equal(dash.data.periodAmount, '0.00'); assert.equal(dash.data.statuses[0].percent, 0);
  offline = true; dash.chooseRange(tap({ days: 30 })); await tick();
  assert.ok(dash.data.error);
  offline = false; dash.retry(); await tick();
  assert.equal(dash.data.periodAmount, '88.50'); assert.equal(dash.data.totalStatus, 1);
});

test('用户注册与找回密码：用途正确、倒计时防重发、协议及表单校验', async t => {
  session.clearSession();
  const calls = [], phone = '13800000001';
  const event = { detail: { value: { phone, password: 'test-password', code: '123456' } } };
  intercept(t, (req, path) => {
    calls.push(req.data.purpose || path);
    if (path.endsWith('register')) return ok(req, { token: 'u'.repeat(43), user: { id: '101', phone, nickname: '小禾', role: 'USER' } });
    return ok(req, { retryAfterSeconds: 60, developmentCode: '123456' });
  });
  const register = page('register/index', { phone });
  t.after(() => register.onUnload());
  await register.sendCode(); await register.sendCode(); await register.submit(event);
  assert.match(register.data.error, /协议/);
  register.onAgreement({ detail: { value: ['agree'] } });
  await register.submit(event); assert.equal(session.getStoredUser().id, '101');
  session.clearSession();
  const reset = page('forgot-password/index', { phone });
  t.after(() => reset.onUnload());
  reset.onPhoneInput({ detail: { value: phone } });
  await reset.sendCode(); await reset.sendCode(); await reset.submit(event);
  assert.deepEqual(calls, ['REGISTER', '/auth/mini-register', 'RESET_PASSWORD', '/auth/mini-reset-password']);
});

test('个人资料：校验空昵称、保存昵称性别生日与签名、刷新本机账号', async t => {
  login(); let update;
  intercept(t, req => { update = req; ok(req, { user: { ...session.getStoredUser(), ...req.data } }); });
  const editor = page('profile-edit/index');
  editor.onInput({ ...tap({ field: 'nickname' }), detail: { value: ' ' } });
  await editor.saveProfile(); assert.equal(update, undefined);
  editor.onInput({ ...tap({ field: 'nickname' }), detail: { value: ' 田野 ' } });
  editor.onGenderChange({ detail: { value: 2 } });
  editor.onBirthdayChange({ detail: { value: '2000-01-01' } });
  editor.onInput({ ...tap({ field: 'signature' }), detail: { value: '顺时而食' } });
  await editor.saveProfile();
  assert.equal(update.method, 'PUT'); assert.equal(update.data.expectedUserId, 101);
  assert.equal(session.getStoredUser().nickname, '田野'); assert.equal(session.getStoredUser().gender, 'female');
  assert.equal(session.getStoredUser().birthday, '2000-01-01'); assert.equal(session.getStoredUser().signature, '顺时而食');
});

test('并发读取地址与写入：合并重复请求，迟到的旧地址不覆盖已确认的默认地址', async t => {
  login(); const reads = [];
  intercept(t, req => {
    if (req.method === 'GET') return reads.push(req);
    ok(req, { ownerId: 101, addresses: [{ ...address(2), defaultAddress: true }] });
  });
  const first = shop.loadRemoteAddresses(), second = shop.loadRemoteAddresses();
  await shop.setRemoteAddressDefault('2');
  reads.forEach(req => ok(req, { ownerId: 101, addresses: [address(1)] }));
  for (const rows of await Promise.all([first, second])) assert.equal(rows[0].id, '2');
  assert.equal(reads.length, 1);
});
