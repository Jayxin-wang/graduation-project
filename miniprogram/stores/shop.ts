import type { Product } from '../data/mock-products';
import { getStoredUser } from './session';
import { API_BASE_URL, assetUrls } from '../services/config';
import { request } from '../services/request';

export type Address = {
  id: string; receiver: string; phone: string; detail: string; isDefault: boolean;
  detailAddress?: string; province?: string; city?: string; district?: string; label?: string;
};
export type Line = { id: string; product: Product; quantity: number };
export type Shop = {
  products: Product[]; cart: Record<string, number>; favorites: string[];
  addresses: Address[]; selectedCart: string[];
};

type CatalogProduct = Omit<Product, 'price' | 'ownerId' | 'status'> & {
  price: string | number; published?: boolean; ownerId?: number | null;
};
type CatalogResponse = { products: CatalogProduct[] };
type RemoteAddress = { id: number; recipient: string; phone: string; province: string; city: string;
  district: string; detailAddress: string; label: string; defaultAddress: boolean };
type RemoteAddressList = { ownerId: number; addresses: RemoteAddress[] };
type RemoteFavorites = { ownerId: number; favoriteIds: string[] };
type RemoteCart = { ownerId: number; items: Record<string, { quantity: number; selected: boolean }> };

function normalizeProduct(product: CatalogProduct): Product {
  const images = assetUrls([product.image, ...(Array.isArray(product.images) ? product.images : [])]);
  const sold = product.salesQuantity;
  return {
    id: product.id, name: product.name, category: product.category, origin: product.origin,
    description: product.description, featured: product.featured, images,
    salesQuantity: sold != null && Number.isSafeInteger(sold) && sold >= 0 ? sold : null,
    provenance: product.provenance || null,
    price: Number(product.price).toFixed(2), unit: product.unit,
    badge: product.badge, image: images[0] || '/assets/field.jpg',
    stock: Number(product.stock || 0), status: 'ON_SALE',
    ownerId: product.ownerId == null ? undefined : String(product.ownerId)
  };
}

let catalogTask: Promise<Product[]> | null = null;
function fetchCatalog() {
  if (catalogTask) return catalogTask;
  catalogTask = request<CatalogResponse>({ url: '/catalog', anonymous: true }).then(result => {
    if (!Array.isArray(result.products)) throw new Error('商品目录格式不正确');
    const products = result.products.map(normalizeProduct);
    saveCatalog(products);
    return products;
  }).finally(() => { catalogTask = null; });
  return catalogTask;
}

export function syncCatalog() { return fetchCatalog().then(() => true, () => false); }

export function mapRemoteAddress(address: RemoteAddress): Address {
  // 兼容旧版小程序留下的占位字段，编辑和下单时不把占位文字拼入收货地址。
  const [province, city, district] = [address.province, address.city, address.district]
    .map(value => value && value !== '未填写' ? value : '');
  return {
    id: String(address.id), receiver: address.recipient, phone: address.phone,
    detail: [province, city, district, address.detailAddress].filter(Boolean).join(' '), isDefault: address.defaultAddress,
    province, city, district, detailAddress: address.detailAddress, label: address.label
  };
}

function remoteUserId() {
  const id = Number(getStoredUser()?.id);
  return Number.isSafeInteger(id) && id > 0 ? id : null;
}

function remoteAddressPayload(address: Address, expectedUserId: number) {
  return {
    expectedUserId, recipient: address.receiver, phone: address.phone,
    province: address.province, city: address.city, district: address.district,
    detailAddress: address.detail, label: address.label || '', defaultAddress: address.isDefault
  };
}

let addressRevision = 0;
let addressRead: { userId: number; revision: number; task: Promise<Address[]> } | undefined;
function applyRemoteAddresses(list: RemoteAddressList, userId: number) {
  if (list.ownerId !== userId || remoteUserId() !== userId) throw new Error('登录账号已变化，请重新打开地址页');
  addressRevision++;
  const addresses = list.addresses.map(mapRemoteAddress);
  const shop = readShop();
  shop.addresses = addresses;
  wx.setStorageSync(storageKey(), shop);
  return addresses;
}

export async function loadRemoteAddresses() {
  const userId = remoteUserId();
  if (!userId) return readShop().addresses;
  const revision = addressRevision;
  // 地址页、结算页和“我的”可能同时打开。共享同一轮读取，已确认的写入优先于旧结果。
  if (addressRead?.userId === userId && addressRead.revision === revision) return addressRead.task;
  const task = request<RemoteAddressList>({ url: '/auth/mini-addresses' }).then(result => {
    if (userId === remoteUserId() && revision !== addressRevision) return readShop().addresses;
    return applyRemoteAddresses(result, userId);
  }).finally(() => { if (addressRead?.task === task) addressRead = undefined; });
  addressRead = { userId, revision, task };
  return task;
}

export async function saveRemoteAddress(address: Address) {
  const userId = remoteUserId();
  if (!userId) throw new Error('请重新登录');
  const id = /^\d+$/.test(address.id) ? address.id : '';
  const result = await request<RemoteAddressList>({
    url: id ? `/auth/mini-addresses/${id}` : '/auth/mini-addresses',
    method: id ? 'PUT' : 'POST', data: remoteAddressPayload(address, userId)
  });
  applyRemoteAddresses(result, userId);
  return true;
}

export async function setRemoteAddressDefault(id: string) {
  const userId = remoteUserId();
  if (!userId || !/^\d+$/.test(id)) throw new Error('地址不可用，请刷新重试');
  const result = await request<RemoteAddressList>({ url: `/auth/mini-addresses/${id}/default`, method: 'PUT', data: { expectedUserId: userId } });
  applyRemoteAddresses(result, userId);
  return true;
}

export async function deleteRemoteAddress(id: string) {
  const userId = remoteUserId();
  if (!userId || !/^\d+$/.test(id)) throw new Error('地址不可用，请刷新重试');
  const result = await request<RemoteAddressList>({ url: `/auth/mini-addresses/${id}`, method: 'DELETE', data: { expectedUserId: userId } });
  applyRemoteAddresses(result, userId);
  return true;
}

let cartQueue: Promise<void> = Promise.resolve();
let favoriteQueue: Promise<void> = Promise.resolve();
let accountTask: { userId: number; cart: Promise<void>; favorites: Promise<void>; task: Promise<boolean> } | undefined;

// 各类数据独立读取，迟到的请求不能覆盖新账号或正在保存的修改。
export function syncAccountData() {
  const userId = remoteUserId();
  if (!userId) return Promise.resolve(false);
  const cart = cartQueue, favorites = favoriteQueue;
  if (accountTask?.userId === userId && accountTask.cart === cart && accountTask.favorites === favorites) return accountTask.task;
  const task = Promise.all([
    loadRemoteAddresses().then(() => true).catch(() => false),
    favorites.then(() => refreshFavorites(userId, favorites)).catch(() => false),
    cart.then(() => refreshCart(userId, cart)).then(ok => {
      if (ok && cart === cartQueue && userId === remoteUserId()) cartFailure = undefined;
      return ok;
    }).catch(() => false)
  ]).then(results => results.every(Boolean)).finally(() => {
    if (accountTask?.task === task) accountTask = undefined;
  });
  accountTask = { userId, cart, favorites, task };
  return task;
}

function initialState(): Shop {
  return { products: [], cart: {}, favorites: [], selectedCart: [], addresses: [] };
}

// 只缓存服务端快照和未确认的界面改动。旧版的演示订单和示例地址不迁入新账号数据。
function storageKey() {
  return `hefengji:shop:v4:${API_BASE_URL}:${getStoredUser()?.id || 'guest'}`;
}
const catalogKey = `hefengji:catalog:v1:${API_BASE_URL}`;
// 小禾苗的商品资料和归属判断只能使用商城同步过的目录，不能回退到演示商品。
export function syncedCatalog(): Product[] {
  const products = wx.getStorageSync(catalogKey);
  return Array.isArray(products) ? products : [];
}
export function readShop(): Shop {
  const cached = wx.getStorageSync(storageKey()) as Shop | undefined;
  const shop = cached || initialState();
  return { ...shop, products: syncedCatalog() };
}
export function catalogCategories() {
  const values = readShop().products.map(product => product.category).filter(Boolean);
  return [...new Set(values)];
}
export function saveCatalog(products: Product[]) {
  wx.setStorageSync(catalogKey, products);
}
function saveShop(shop: Shop) {
  wx.setStorageSync(storageKey(), shop);
}

async function refreshFavorites(userId: number, pending: Promise<void>) {
  if (userId !== remoteUserId() || pending !== favoriteQueue) return false;
  const result = await request<RemoteFavorites>({ url: '/auth/mini-favorites' });
  if (result.ownerId !== userId || userId !== remoteUserId() || pending !== favoriteQueue) return false;
  saveShop({ ...readShop(), favorites: result.favoriteIds });
  return true;
}

async function refreshCart(userId: number, pending: Promise<void>) {
  if (userId !== remoteUserId() || pending !== cartQueue) return false;
  const result = await request<RemoteCart>({ url: '/auth/mini-cart' });
  if (result.ownerId !== userId || userId !== remoteUserId() || pending !== cartQueue) return false;
  const shop = readShop();
  applyCart(shop, result.items);
  saveShop(shop);
  return true;
}

function snapshot(shop: Shop): RemoteCart['items'] {
  const items: RemoteCart['items'] = {};
  for (const [id, quantity] of Object.entries(shop.cart)) items[id] = { quantity, selected: shop.selectedCart.includes(id) };
  return items;
}

let cartFailure: { userId: number; message: string } | undefined;
function saveCart(shop: Shop, expectedCart: RemoteCart['items']) {
  const userId = remoteUserId();
  if (!userId) return;
  saveShop(shop);
  const items = Object.entries(snapshot(shop)).map(([productId, value]) => ({ productId, ...value }));
  const pending: Promise<void> = cartQueue.then(async () => {
    if (remoteUserId() !== userId) return;
    const saved = await request<RemoteCart>({ url: '/auth/mini-cart', method: 'PUT', data: { expectedUserId: userId, expectedCart, items } });
    if (remoteUserId() !== userId) return;
    if (saved.ownerId !== userId) throw new Error('购物车账号不一致，请重新登录');
    cartFailure = undefined;
    if (pending === cartQueue) {
      const current = readShop();
      applyCart(current, saved.items);
      saveShop(current);
    }
  }).catch(async error => {
    if (remoteUserId() !== userId || pending !== cartQueue) return;
    const message = error instanceof Error ? error.message : '购物车同步失败，请刷新后重试';
    cartFailure = { userId, message };
    await refreshCart(userId, pending).catch(() => false);
    if (userId === remoteUserId()) wx.showToast({ title: message, icon: 'none' });
  });
  cartQueue = pending;
}

export async function flushCart() {
  let pending: Promise<void>;
  do { pending = cartQueue; await pending; } while (pending !== cartQueue);
  if (cartFailure && cartFailure.userId === remoteUserId()) throw new Error(cartFailure.message);
}

// 下单和购物车更新串行执行。订单提交成功后绝不 PUT 旧快照；缓存异常也不能让用户重复下单。
export function checkoutCart<T>(userId: number, lines: Line[], submit: () => Promise<T>) {
  const operation = cartQueue.then(async () => {
    if (userId !== remoteUserId()) throw new Error('登录账号已变化');
    if (cartFailure?.userId === userId) throw new Error(cartFailure.message);
    const result = await submit();
    if (userId === remoteUserId()) {
      try {
        const shop = readShop();
        for (const line of lines) delete shop.cart[line.id];
        shop.selectedCart = shop.selectedCart.filter(id => !!shop.cart[id]);
        saveShop(shop);
      } catch { /* 返回购物车时重新从服务器读取。 */ }
    }
    return result;
  });
  const pending: Promise<void> = operation.then(() => refreshCart(userId, pending)).then(() => undefined).catch(() => undefined);
  cartQueue = pending;
  return operation;
}

function applyCart(shop: Shop, items: RemoteCart['items']) {
  shop.cart = Object.entries(items).reduce<Record<string, number>>((result, [id, value]) => {
    result[id] = value.quantity;
    return result;
  }, {});
  shop.selectedCart = Object.entries(items).filter(([, value]) => value.selected).map(([id]) => id);
}

// 推荐卡可能来自较早的对话。等前序写入完成，重新核对在售商品与共享购物车，确认保存后才更新本机。
export function addRecommendedToCart(id: string) {
  const userId = getStoredUser()?.id;
  if (!userId || !/^\d+$/.test(userId)) return Promise.reject(new Error('请先登录'));
  const operation = cartQueue.then(async () => {
    if (getStoredUser()?.id !== userId) return;
    const [products, cart] = await Promise.all([fetchCatalog(), request<RemoteCart>({ url: '/auth/mini-cart' })]);
    if (getStoredUser()?.id !== userId) return;
    const product = products.find(item => item.id === id);
    if (!product) throw new Error('商品已下架');
    if (product.ownerId === userId) throw new Error('不能购买自家商品');
    const quantity = (cart.items[id]?.quantity || 0) + 1;
    if (quantity > Math.min(999, product.stock)) throw new Error('库存不足或已达购买上限');
    const expectedCart = { ...cart.items };
    cart.items[id] = { quantity, selected: true };
    const saved = await request<RemoteCart>({ url: '/auth/mini-cart', method: 'PUT', data: {
      expectedUserId: Number(userId), expectedCart, items: Object.entries(cart.items).map(([productId, item]) => ({ productId, ...item }))
    } });
    if (getStoredUser()?.id !== userId) return;
    const shop = readShop();
    cartFailure = undefined;
    applyCart(shop, saved.items);
    wx.setStorageSync(storageKey(), shop);
  });
  cartQueue = operation.catch(() => undefined);
  return operation;
}

export function resetShop() { wx.removeStorageSync(storageKey()); }

export function catalog() {
  const shop = readShop();
  const buyer = ['USER', 'FARMER'].includes(getStoredUser()?.role || '');
  return shop.products.filter(item => item.status === 'ON_SALE')
    .map(item => ({ ...item, liked: buyer && shop.favorites.includes(item.id) }));
}
export type CardItem = ReturnType<typeof catalog>[number];

export async function toggleFavorite(id: string) {
  const shop = readShop();
  const expectedFavorites = [...shop.favorites];
  const liked = !shop.favorites.includes(id);
  shop.favorites = liked ? [...shop.favorites, id] : shop.favorites.filter(key => key !== id);
  const userId = remoteUserId();
  if (!userId) return;
  saveShop(shop);
  const items = shop.favorites.map(productId => ({ productId }));
  let confirmed = false;
  const pending: Promise<void> = favoriteQueue.then(async () => {
    if (userId !== remoteUserId()) return;
    const result = await request<RemoteFavorites>({ url: '/auth/mini-favorites', method: 'PUT', data: { expectedUserId: userId, expectedFavorites, items } });
    if (pending !== favoriteQueue || userId !== remoteUserId()) return;
    if (result.ownerId !== userId) throw new Error('收藏账号已变化，请重新登录');
    saveShop({ ...readShop(), favorites: result.favoriteIds });
    confirmed = true;
  }).catch(async error => {
    if (userId !== remoteUserId() || pending !== favoriteQueue) return;
    await refreshFavorites(userId, pending).catch(() => false);
    if (userId === remoteUserId()) wx.showToast({ title: error instanceof Error ? error.message : '收藏同步失败，请重试', icon: 'none' });
  });
  favoriteQueue = pending;
  await pending;
  if (confirmed && pending === favoriteQueue && userId === remoteUserId()) return liked;
}

export function cartLines(shop: Shop): Line[] {
  return shop.products.filter(item => shop.cart[item.id] > 0)
    .map(product => ({ id: product.id, product, quantity: shop.cart[product.id] }));
}

export function totalPrice(lines: Line[]) {
  const cents = lines.reduce((sum, { product, quantity }) => sum + Math.round(Number(product.price) * 100) * quantity, 0);
  return (cents / 100).toFixed(2);
}

export function changeCart(id: string, step: number) {
  const shop = readShop();
  const before = snapshot(shop);
  const item = shop.products.find(product => product.id === id);
  const quantity = (shop.cart[id] || 0) + step;
  if (!item || !Number.isInteger(step) || !['USER', 'FARMER'].includes(getStoredUser()?.role || '')) return false;
  if (step > 0 && (item.status !== 'ON_SALE' || item.ownerId === getStoredUser()?.id || quantity > Math.min(999, item.stock))) return false;
  if (quantity <= 0) {
    delete shop.cart[id];
    shop.selectedCart = shop.selectedCart.filter(value => value !== id);
  } else {
    if (!shop.cart[id]) shop.selectedCart.push(id);
    shop.cart[id] = quantity;
  }
  saveCart(shop, before);
  return true;
}

export function setCartSelection(id: string, selected: boolean) {
  const shop = readShop();
  const before = snapshot(shop);
  shop.selectedCart = selected ? [...new Set([...shop.selectedCart, id])] : shop.selectedCart.filter(value => value !== id);
  saveCart(shop, before);
}
export function setAllCartSelection(selected: boolean) {
  const shop = readShop();
  const before = snapshot(shop);
  shop.selectedCart = selected ? cartLines(shop).map(line => line.id) : [];
  saveCart(shop, before);
}
export function selectedCartLines(shop = readShop()) {
  return cartLines(shop).filter(line => shop.selectedCart.includes(line.id));
}
