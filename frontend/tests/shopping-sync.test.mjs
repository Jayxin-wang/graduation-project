// node --test tests/shopping-sync.test.mjs。只用内存数据，不连接实际账号或订单接口。
import test from 'node:test';
import assert from 'node:assert/strict';
import { isDeepStrictEqual } from 'node:util';
import { setImmediate as tick } from 'node:timers/promises';
import { shoppingApi } from '../src/api/shopping.js';
import { fullAddress } from '../src/api/addresses.js';
import { setCurrentUser } from '../src/stores/session.js';

test('两端结算地址不混入旧版占位文字', () => {
  assert.equal(fullAddress({ province: '测试省', city: '未填写', district: '未填写', detailAddress: '测试街一号' }), '测试省 测试街一号');
});

test('网页与小程序同时修改购物袋、收藏，旧快照不能撤销另一端的操作', async t => {
  globalThis.window = new EventTarget();
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: { removeItem() {} } });
  t.after(() => { setCurrentUser(null); delete globalThis.window; delete globalThis.localStorage; });
  const cart = await import('../src/stores/cart.js');
  const favorites = await import('../src/stores/favorites.js');
  const conflict = { response: { status: 409, data: { message: '其他端已更新' } } };
  let items = { apple: { quantity: 1, selected: true } }, ids = ['apple'];
  let writes = 0;
  t.mock.method(shoppingApi, 'cart', async () => ({ ownerId: 1, items: structuredClone(items) }));
  t.mock.method(shoppingApi, 'favorites', async () => ({ ownerId: 1, favoriteIds: [...ids] }));
  t.mock.method(shoppingApi, 'saveCart', async body => {
    assert.equal(body.expectedUserId, 1);
    writes++;
    if (!isDeepStrictEqual(items, body.expectedCart)) throw conflict;
    items = Object.fromEntries(body.items.map(({ productId, ...item }) => [productId, item]));
    return shoppingApi.cart();
  });
  t.mock.method(shoppingApi, 'saveFavorites', async body => {
    assert.equal(body.expectedUserId, 1);
    if (!isDeepStrictEqual(new Set(ids), new Set(body.expectedFavorites))) throw conflict;
    ids = body.items.map(item => item.productId);
    return shoppingApi.favorites();
  });
  setCurrentUser({ id: 1, role: 'USER' });
  await tick();
  cart.changeQuantity('apple', 1);
  cart.selectCartItem('apple', false);
  cart.addCartItem('tomato');
  await cart.flushCart();
  assert.deepEqual(items, { apple: { quantity: 2, selected: false }, tomato: { quantity: 1, selected: true } });
  delete items.tomato; // 小程序结算，只剩未勾选的苹果。
  favorites.toggleFavorite('tomato');
  favorites.toggleFavorite('rice');
  await tick();
  assert.equal(writes, 3);
  assert.deepEqual(ids, ['apple', 'tomato', 'rice']);
  ids = ['eggs'];
  favorites.toggleFavorite('apple');
  cart.changeQuantity('tomato', 1);
  cart.selectCartItem('apple', true);
  await assert.rejects(cart.flushCart(), /重新同步/);
  await tick();
  assert.deepEqual(items, { apple: { quantity: 2, selected: false } });
  assert.deepEqual(cart.cart.value, { apple: 2 });
  assert.equal(cart.unselected.value.apple, false);
  assert.equal(cart.cartError.value, '', '冲突恢复后可以继续使用抽屉');
  assert.deepEqual([...favorites.favorites.value], ['eggs']);
  assert.deepEqual(ids, ['eggs']);
  cart.changeQuantity('apple', 1);
  await cart.flushCart();
  assert.equal(items.apple.quantity, 3);
  items = {};
  ids = ['rice'];
  window.dispatchEvent(new Event('focus'));
  await tick();
  assert.deepEqual(cart.cart.value, {});
  assert.deepEqual([...favorites.favorites.value], ['rice']);

  await t.test('连续切回网页时，先发后到的请求不能覆盖最新购物袋和收藏', async () => {
    const oldCart = Promise.withResolvers(), oldFavorites = Promise.withResolvers();
    shoppingApi.cart.mock.mockImplementationOnce(() => oldCart.promise);
    shoppingApi.favorites.mock.mockImplementationOnce(() => oldFavorites.promise);
    window.dispatchEvent(new Event('focus'));
    await tick();
    items = { pear: { quantity: 2, selected: true } };
    ids = ['pear'];
    window.dispatchEvent(new Event('focus'));
    await tick();
    oldCart.resolve({ ownerId: 1, items: {} });
    oldFavorites.resolve({ ownerId: 1, favoriteIds: ['rice'] });
    await tick();
    assert.deepEqual(cart.cart.value, { pear: 2 });
    assert.deepEqual([...favorites.favorites.value], ['pear']);
  });
});
