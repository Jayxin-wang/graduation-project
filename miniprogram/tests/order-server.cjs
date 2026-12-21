// 供页面测试使用的独立服务端状态；清空 wx 缓存不应影响这里的购物车或订单。
const assert = require('node:assert/strict');
const { isDeepStrictEqual } = require('node:util');
const stores = new Map();
let nextId = 1000;
function store(id) {
  if (!stores.has(id)) stores.set(id, { cart: {}, favorites: [], orders: [], addresses: [], cartWrites: 0, reviews: [] });
  return stores.get(id);
}
function respond(options, path, account) {
  const { method, data: body } = options;
  const send = (data, statusCode = 200) => options.success({ statusCode, data: structuredClone(data) });
  const items = require('../data/mock-products.ts').mockProducts.map(p => ({ ...p, ownerId: p.id === 'tomato' ? 102 : null }));
  if (path === '/catalog') return send({ products: items });
  if (!account) return send({ message: '请登录' }, 401);
  const ownerId = Number(account.user.id), state = store(ownerId);
  if (method !== 'GET') assert.equal(body.expectedUserId, ownerId);
  if (path === '/auth/mini-cart') {
    if (method === 'PUT') {
      state.cartWrites++;
      if (!isDeepStrictEqual(state.cart, body.expectedCart)) return send({ message: '购物车已变化' }, 409);
      state.cart = Object.fromEntries(body.items.map(({ productId, ...value }) => [productId, value]));
    }
    return send({ ownerId, items: state.cart });
  }
  if (path === '/auth/mini-favorites') {
    if (method === 'PUT') {
      if (!isDeepStrictEqual(new Set(state.favorites), new Set(body.expectedFavorites))) return send({ message: '收藏已变化' }, 409);
      state.favorites = body.items.map(item => item.productId);
    }
    return send({ ownerId, favoriteIds: state.favorites });
  }
  if (path.startsWith('/auth/mini-addresses')) {
    const id = Number(path.split('/')[3]);
    const index = state.addresses.findIndex(row => row.id === id);
    if (method === 'POST') state.addresses.push({ ...body, id: ++nextId });
    if (method === 'PUT' && !path.endsWith('/default')) Object.assign(state.addresses[index], body);
    if (method === 'DELETE' && index >= 0) state.addresses.splice(index, 1);
    if (method === 'PUT' && path.endsWith('/default') || body?.defaultAddress) {
      const chosen = method === 'POST' ? nextId : id;
      state.addresses.forEach(row => { row.defaultAddress = row.id === chosen; });
    }
    if (state.addresses.length && !state.addresses.some(row => row.defaultAddress)) state.addresses[0].defaultAddress = true;
    return send({ ownerId, addresses: state.addresses });
  }
  const orders = state.orders;
  if (path === '/orders/counts') {
    const count = status => orders.filter(order => order.status === status).length;
    return send({ buyerId: ownerId, all: orders.length, unpaid: count('UNPAID'), unshipped: count('PAID'), unreceived: count('SHIPPED'),
      unreviewed: orders.filter(order => order.items.some(item => item.canReview)).length, afterSale: count('CANCELLED') + count('REFUNDED') });
  }
  if (path === '/orders' && method === 'GET') {
    const filtered = orders.filter(order => body.status === 'ALL' || order.status === body.status ||
      body.status === 'UNREVIEWED' && order.items.some(item => item.canReview) ||
      body.status === 'AFTER_SALE' && ['CANCELLED', 'REFUNDED'].includes(order.status));
    return send({ items: filtered.slice(body.page * body.size, (body.page + 1) * body.size), total: filtered.length });
  }
  if (path === '/orders' || path === '/orders/buy-now') {
    if (state.timeout) return options.fail({ errMsg: 'timeout' });
    const lines = body.items.map(line => {
      const p = items.find(p => p.id === line.productId);
      assert.equal(Number(line.expectedPrice), Number(p.price));
      assert.notEqual(p.ownerId, ownerId);
      if (path === '/orders') assert.deepEqual(state.cart[line.productId], { selected: true, quantity: line.quantity });
      return { id: ++nextId, productId: p.id, productName: p.name, image: p.image, unit: p.unit, price: Number(p.price),
        quantity: line.quantity, status: 'UNPAID', farmerId: p.ownerId, canReview: false, reviewed: false };
    });
    if (path === '/orders') lines.forEach(line => delete state.cart[line.productId]);
    const order = { id: ++nextId, buyerId: ownerId, status: 'UNPAID', totalAmount: lines.reduce((sum, item) => sum + item.quantity * item.price, 0),
      recipient: body.recipient, phone: body.phone, address: body.address, createdAt: new Date().toISOString(), items: lines,
      shipmentGroups: [{ farmerId: 102, merchantName: '番茄农场' }, { farmerId: null, merchantName: '禾风集自营' }] };
    orders.unshift(order);
    return send(order);
  }
  const [, , id, action, itemId, sub] = path.split('/');
  const order = orders.find(row => row.id === Number(id));
  if (!order) return send({ message: '订单不存在' }, 404);
  if (action === 'pay' || action === 'cancel') {
    order.status = action === 'pay' ? 'PAID' : order.status === 'PAID' ? 'REFUNDED' : 'CANCELLED';
    for (const line of order.items) line.status = order.status;
  } else if (action === 'receipt') {
    assert.equal(body.itemIds.length, 1);
    const line = order.items.find(item => item.id === body.itemIds[0]);
    assert.equal(line.status, 'SHIPPED');
    Object.assign(line, { status: 'COMPLETED', canReview: true });
    if (order.items.every(item => item.status === 'COMPLETED')) order.status = 'COMPLETED';
  } else if (action === 'items' && sub === 'review') {
    const line = order.items.find(item => item.id === Number(itemId));
    assert.equal(line.canReview, true);
    Object.assign(line, { canReview: false, reviewed: true });
    state.reviews.push(body);
    return send({ buyerId: ownerId, orderId: order.id, orderItemId: line.id }, 201);
  }
  return send(order);
}
module.exports = { store, respond };
