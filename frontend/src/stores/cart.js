/**
 * 购物袋共享状态。
 *
 * 商品数量和勾选状态保存在 user_cart_items 表中，主键是 user_id + product_id。
 * selectionState 中只记录取消勾选的商品，未记录的商品默认 selected=true，兼容原有组件写法。
 */
import { computed, ref, watch } from 'vue';
import { products } from './catalog.js';
import { currentUser } from './session.js';
import { shoppingApi } from '../api/shopping.js';
import { authErrorMessage } from '../api/auth.js';

const knownId = id => typeof id === 'string' && id.length > 0 && id.length <= 48;
const cartState = ref({});
const selectionState = ref({});

export const cartLoading = ref(false);
export const cartError = ref('');
// 已成功重新读取的冲突只提示复核，不再禁用整个购物袋。
export const cartNotice = ref('');
export const cart = computed(() => currentUser.value ? cartState.value : {});
export function isOwnProduct(id) {
  const product = products.find(value => value.id === id);
  return product?.ownerId != null && currentUser.value?.id != null &&
    String(product.ownerId) === String(currentUser.value.id);
}
export const unselected = computed(() => {
  if (!currentUser.value) return {};
  const state = { ...selectionState.value };
  for (const product of products) if (cartState.value[product.id] && isOwnProduct(product.id)) state[product.id] = false;
  return state;
});
export const cartEntries = computed(() => products.filter(product => cart.value[product.id] > 0));
const purchasableEntries = computed(() => cartEntries.value.filter(product => !isOwnProduct(product.id)));
export const cartCount = computed(() => purchasableEntries.value.reduce((sum, product) => sum + cart.value[product.id], 0));
export const selectedCount = computed(() => purchasableEntries.value.reduce((sum, product) =>
  sum + (unselected.value[product.id] === false ? 0 : cart.value[product.id]), 0));
export const subtotal = computed(() => purchasableEntries.value.reduce((sum, product) =>
  sum + (unselected.value[product.id] === false ? 0 : product.price * cart.value[product.id]), 0));
export const allSelected = computed(() => purchasableEntries.value.length > 0 && purchasableEntries.value.every(product => unselected.value[product.id] !== false));
export const partiallySelected = computed(() => selectedCount.value > 0 && !allSelected.value);

let loadedOwnerId = null;
let loadGeneration = 0;
let writeGeneration = 0;
let writeChain = Promise.resolve();
let lastServerCart = { items: {}, selected: {} };

function clearLegacyStorage() {
  // 旧购物袋是公共浏览器数据，没有可靠的账号归属，因此不自动导入新账号。
  try {
    localStorage.removeItem('he-feng-ji-cart');
    localStorage.removeItem('he-feng-ji-cart-selected');
  } catch { /* 浏览器禁用存储时忽略。 */ }
}

function normalizedCart(items) {
  const nextCart = {};
  const nextSelection = {};
  if (!items || typeof items !== 'object' || Array.isArray(items)) return { cart: nextCart, selection: nextSelection };
  for (const [id, value] of Object.entries(items)) {
    const quantity = Number(value?.quantity);
    if (!knownId(id) || !Number.isSafeInteger(quantity) || quantity < 1 || quantity > 999) continue;
    nextCart[id] = quantity;
    if (value.selected === false || isOwnProduct(id)) nextSelection[id] = false;
  }
  return { cart: nextCart, selection: nextSelection };
}

function updateFromServer(ownerId, items) {
  if (currentUser.value?.id !== ownerId) return false;
  const next = normalizedCart(items);
  cartState.value = next.cart;
  selectionState.value = next.selection;
  lastServerCart = { items: { ...next.cart }, selected: { ...next.selection } };
  loadedOwnerId = ownerId;
  return true;
}

/** 登录、切换账号或个人中心直接刷新时读取当前账号的购物袋。 */
export async function loadCart(force = false) {
  const ownerId = currentUser.value?.id;
  if (ownerId == null) {
    clearCart();
    return {};
  }
  if (!force && loadedOwnerId === ownerId) return { ...cartState.value };

  const generation = ++loadGeneration;
  cartState.value = {};
  selectionState.value = {};
  lastServerCart = { items: {}, selected: {} };
  loadedOwnerId = ownerId;
  cartLoading.value = true;
  cartError.value = '';
  cartNotice.value = '';
  try {
    const response = await shoppingApi.cart();
    if (generation !== loadGeneration || currentUser.value?.id !== ownerId) return {};
    if (response.ownerId !== ownerId) throw new Error('账号已切换，请刷新页面后重试');
    updateFromServer(ownerId, response.items);
    return { ...cartState.value };
  } catch (error) {
    if (generation === loadGeneration && currentUser.value?.id === ownerId) {
      cartError.value = authErrorMessage(error);
    }
    return {};
  } finally {
    if (generation === loadGeneration) cartLoading.value = false;
  }
}

function snapshotItems() {
  return Object.entries(cartState.value).filter(([productId]) => !isOwnProduct(productId)).map(([productId, quantity]) => ({
    productId,
    quantity,
    selected: unselected.value[productId] !== false
  }));
}

function persistCart(ownerId, revision) {
  const items = snapshotItems();
  const generation = loadGeneration;
  writeChain = writeChain.catch(() => {}).then(async () => {
    if (currentUser.value?.id !== ownerId || generation !== loadGeneration) return;
    try {
      const expectedCart = Object.fromEntries(Object.entries(lastServerCart.items).map(([id, quantity]) =>
        [id, { quantity, selected: lastServerCart.selected[id] !== false }]));
      const response = await shoppingApi.saveCart({ expectedUserId: ownerId, items, expectedCart });
      if (generation !== loadGeneration || currentUser.value?.id !== ownerId || response.ownerId !== ownerId) return;
      if (revision !== writeGeneration) {
        // 后续写入以这次已确认的快照为基准，但界面保留用户刚作的新选择。
        const next = normalizedCart(response.items);
        lastServerCart = { items: next.cart, selected: next.selection };
        return;
      }
      updateFromServer(ownerId, response.items);
      cartError.value = '';
    } catch (error) {
      if (generation !== loadGeneration || currentUser.value?.id !== ownerId) return;
      if (error.response?.status === 409) {
        await loadCart(true);
        if (currentUser.value?.id === ownerId && loadGeneration === generation + 1 && !cartError.value) {
          cartNotice.value = '购物袋有变化，已重新同步。请核对商品和数量后再操作。';
        }
      } else if (revision === writeGeneration) {
        cartState.value = { ...lastServerCart.items };
        selectionState.value = { ...lastServerCart.selected };
        cartError.value = authErrorMessage(error);
      }
    }
  });
  return writeChain;
}

function saveCurrentCart() {
  if (!currentUser.value) return false;
  cartNotice.value = '';
  const ownerId = currentUser.value.id;
  const revision = ++writeGeneration;
  void persistCart(ownerId, revision);
  return true;
}

/** 保留旧导出名，外部如果调用仍会触发一次完整快照保存。 */
export function saveCart() {
  return saveCurrentCart();
}

/** 新加入或再次加入商品都恢复为勾选状态；详情页可一次添加指定数量，旧入口默认加 1。 */
export function addCartItem(id, amount = 1) {
  if (!currentUser.value || cartLoading.value || loadedOwnerId !== currentUser.value.id || !knownId(id) || isOwnProduct(id)) return false;
  if (!Number.isSafeInteger(amount) || amount < 1 || amount > 999) return false;
  cartState.value = { ...cartState.value, [id]: Math.min(999, (cartState.value[id] || 0) + amount) };
  const nextSelection = { ...selectionState.value };
  delete nextSelection[id];
  selectionState.value = nextSelection;
  saveCurrentCart();
  return true;
}

/** 调整数量；减少到 0 时从购物袋删除，同时清除勾选状态。 */
export function changeQuantity(id, amount) {
  if (!currentUser.value || !cartState.value[id]) return false;
  if (amount > 0 && isOwnProduct(id)) return false;
  const quantity = cartState.value[id] + amount;
  const nextCart = { ...cartState.value };
  const nextSelection = { ...selectionState.value };
  if (quantity <= 0) {
    delete nextCart[id];
    delete nextSelection[id];
  } else {
    nextCart[id] = Math.min(999, quantity);
  }
  cartState.value = nextCart;
  selectionState.value = nextSelection;
  saveCurrentCart();
  return true;
}

/** 显式移除商品及其勾选记录。 */
export function removeFromCart(id) {
  if (!currentUser.value) return false;
  const nextCart = { ...cartState.value };
  const nextSelection = { ...selectionState.value };
  delete nextCart[id];
  delete nextSelection[id];
  cartState.value = nextCart;
  selectionState.value = nextSelection;
  saveCurrentCart();
  return true;
}

/** 取消勾选只改变 selected，不删除购物袋商品。 */
export function selectCartItem(id, selected) {
  if (!currentUser.value || !cartState.value[id]) return false;
  if (selected && isOwnProduct(id)) return false;
  const nextSelection = { ...selectionState.value };
  if (selected) delete nextSelection[id];
  else nextSelection[id] = false;
  selectionState.value = nextSelection;
  saveCurrentCart();
  return true;
}

/** 批量切换当前购物袋中全部商品的勾选状态。 */
export function selectAllCartItems(selected) {
  if (!currentUser.value) return false;
  const nextSelection = { ...selectionState.value };
  for (const product of cartEntries.value) {
    if (isOwnProduct(product.id)) { nextSelection[product.id] = false; continue; }
    if (selected) delete nextSelection[product.id];
    else nextSelection[product.id] = false;
  }
  selectionState.value = nextSelection;
  saveCurrentCart();
  return true;
}

/** 退出登录或注销成功后只清理当前浏览器内存和旧演示键，不删除服务器数据。 */
export function clearCart() {
  loadGeneration += 1;
  writeGeneration += 1;
  cartState.value = {};
  selectionState.value = {};
  lastServerCart = { items: {}, selected: {} };
  loadedOwnerId = null;
  cartLoading.value = false;
  cartError.value = '';
  cartNotice.value = '';
  clearLegacyStorage();
}

// session 只维护身份，避免循环依赖；购物袋 store 自己响应身份变化。
watch(currentUser, (user, previous) => {
  const identityChanged = user?.id !== previous?.id || user?.role !== previous?.role || user?.farmerStatus !== previous?.farmerStatus;
  if (!user) {
    clearCart();
  } else if (identityChanged) {
    void loadCart(true);
  }
}, { immediate: true });

clearLegacyStorage();

// 从小程序切回网页时静默读取；不覆盖读取期间的新操作，也不清空界面。
let focusRequest = 0;
async function refreshCartOnFocus() {
  const request = ++focusRequest;
  const ownerId = currentUser.value?.id, generation = loadGeneration, revision = writeGeneration;
  if (!ownerId || cartLoading.value) return;
  await writeChain;
  const unchanged = () => request === focusRequest && ownerId === currentUser.value?.id && generation === loadGeneration && revision === writeGeneration;
  if (!unchanged()) return;
  try {
    const response = await shoppingApi.cart();
    if (unchanged() && response.ownerId === ownerId) {
      updateFromServer(ownerId, response.items);
      cartError.value = '';
      cartNotice.value = '';
    }
  } catch { /* 保留已显示的数据，后续写操作仍会校验快照。 */ }
}
window.addEventListener('focus', refreshCartOnFocus);
if (import.meta.hot) import.meta.hot.dispose(() => window.removeEventListener('focus', refreshCartOnFocus));

/** 下单前等待购物袋写请求落库，避免刚勾选 / 改数量后立即结算时读到旧数据。 */
export async function flushCart() {
  const generation = loadGeneration;
  let pending;
  do { pending = writeChain; await pending; } while (pending !== writeChain && generation === loadGeneration);
  if (cartError.value) throw new Error(cartError.value);
  if (generation !== loadGeneration || cartLoading.value) throw new Error(cartNotice.value || '购物袋正在更新，请核对后重试');
}
