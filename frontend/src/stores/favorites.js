/**
 * 收藏共享状态。
 *
 * 收藏现在由 Spring Boot + MySQL 按用户保存，不再把公共 localStorage 当作正式数据源。
 * 这里仍然只保存当前登录用户的内存快照，因此商城和个人中心可以继续共享同一份状态。
 */
import { computed, ref, watch } from 'vue';
import { products } from './catalog.js';
import { currentUser } from './session.js';
import { shoppingApi } from '../api/shopping.js';
import { authErrorMessage } from '../api/auth.js';

const knownId = id => typeof id === 'string' && id.length > 0 && id.length <= 48;
const savedFavorites = ref(new Set());

export const favoritesLoading = ref(false);
export const favoritesError = ref('');
export const favorites = computed(() => currentUser.value ? savedFavorites.value : new Set());
export const favoriteProducts = computed(() => products.filter(product => favorites.value.has(product.id)));
export const favoritesCount = computed(() => favoriteProducts.value.length);

let loadedOwnerId = null;
let loadGeneration = 0;
let writeGeneration = 0;
let writeChain = Promise.resolve();
let lastServerFavorites = new Set();

function clearLegacyStorage() {
  // 旧版本的公共演示数据没有账号归属，不能自动导入任何新账号。
  try { localStorage.removeItem('he-feng-ji-favorites'); } catch { /* 浏览器禁用存储时忽略。 */ }
}

function normalizedIds(ids) {
  return new Set(Array.isArray(ids) ? ids.filter(knownId) : []);
}

function updateFromServer(ownerId, ids) {
  if (currentUser.value?.id !== ownerId) return false;
  const next = normalizedIds(ids);
  savedFavorites.value = next;
  lastServerFavorites = new Set(next);
  loadedOwnerId = ownerId;
  return true;
}

/** 登录、切换账号或个人中心直接刷新时读取当前账号的收藏。 */
export async function loadFavorites(force = false) {
  const ownerId = currentUser.value?.id;
  if (ownerId == null) {
    clearFavorites();
    return [];
  }
  if (!force && loadedOwnerId === ownerId) return [...savedFavorites.value];

  const generation = ++loadGeneration;
  savedFavorites.value = new Set();
  lastServerFavorites = new Set();
  loadedOwnerId = ownerId;
  favoritesLoading.value = true;
  favoritesError.value = '';
  try {
    const response = await shoppingApi.favorites();
    if (generation !== loadGeneration || currentUser.value?.id !== ownerId || response.ownerId !== ownerId) return [];
    updateFromServer(ownerId, response.favoriteIds);
    return [...savedFavorites.value];
  } catch (error) {
    if (generation === loadGeneration && currentUser.value?.id === ownerId) {
      favoritesError.value = authErrorMessage(error);
    }
    return [];
  } finally {
    if (generation === loadGeneration) favoritesLoading.value = false;
  }
}

function persistFavorites(ownerId, revision) {
  const snapshot = [...savedFavorites.value];
  const generation = loadGeneration;
  writeChain = writeChain.catch(() => {}).then(async () => {
    if (currentUser.value?.id !== ownerId || generation !== loadGeneration) return;
    try {
      const response = await shoppingApi.saveFavorites({
        expectedUserId: ownerId,
        expectedFavorites: [...lastServerFavorites],
        items: snapshot.map(productId => ({ productId, quantity: 1, selected: true }))
      });
      if (currentUser.value?.id !== ownerId || response.ownerId !== ownerId || generation !== loadGeneration) return;
      if (revision !== writeGeneration) {
        lastServerFavorites = normalizedIds(response.favoriteIds);
        return;
      }
      updateFromServer(ownerId, response.favoriteIds);
      favoritesError.value = '';
    } catch (error) {
      // 只有最后一次操作失败时才回滚，避免旧请求失败覆盖用户随后已经完成的新操作。
      if (generation !== loadGeneration || currentUser.value?.id !== ownerId) return;
      if (error.response?.status === 409) {
        await loadFavorites(true);
        if (currentUser.value?.id === ownerId) favoritesError.value = authErrorMessage(error);
      } else if (revision === writeGeneration) {
        savedFavorites.value = new Set(lastServerFavorites);
        favoritesError.value = authErrorMessage(error);
      }
    }
  });
  return writeChain;
}

/** 已收藏则取消，否则添加；界面立即响应，服务器失败时恢复最近一次成功快照。 */
export function toggleFavorite(id) {
  if (!currentUser.value || !knownId(id)) return false;
  const ownerId = currentUser.value.id;
  const next = new Set(savedFavorites.value);
  next.has(id) ? next.delete(id) : next.add(id);
  savedFavorites.value = next;
  const revision = ++writeGeneration;
  void persistFavorites(ownerId, revision);
  return true;
}

/** 退出登录或注销成功后只清理当前浏览器内存和旧演示键，不删除服务器数据。 */
export function clearFavorites() {
  loadGeneration += 1;
  writeGeneration += 1;
  savedFavorites.value = new Set();
  lastServerFavorites = new Set();
  loadedOwnerId = null;
  favoritesLoading.value = false;
  favoritesError.value = '';
  clearLegacyStorage();
}

// session 只维护身份，避免循环依赖；收藏 store 自己响应登录状态变化。
watch(currentUser, (user, previous) => {
  const userChanged = user?.id !== previous?.id;
  if (!user) {
    clearFavorites();
  } else if (userChanged) {
    void loadFavorites(true);
  }
}, { immediate: true });

clearLegacyStorage();

let focusRequest = 0;
async function refreshFavoritesOnFocus() {
  const request = ++focusRequest;
  const ownerId = currentUser.value?.id, generation = loadGeneration, revision = writeGeneration;
  if (!ownerId || favoritesLoading.value) return;
  await writeChain;
  const unchanged = () => request === focusRequest && ownerId === currentUser.value?.id && generation === loadGeneration && revision === writeGeneration;
  if (!unchanged()) return;
  try {
    const response = await shoppingApi.favorites();
    if (unchanged() && response.ownerId === ownerId) {
      updateFromServer(ownerId, response.favoriteIds);
      favoritesError.value = '';
    }
  } catch { /* 保留上一次已确认的数据。 */ }
}
window.addEventListener('focus', refreshFavoritesOnFocus);
if (import.meta.hot) import.meta.hot.dispose(() => window.removeEventListener('focus', refreshFavoritesOnFocus));
