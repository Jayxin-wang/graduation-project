/**
 * 个人订单角标：统计来自服务端，不以当前分页的订单条数推断。
 * 账号变化先清零；请求版本和用户编号共同阻止旧账号响应覆盖新账号。
 */
import { onBeforeUnmount, reactive, ref, watch } from 'vue';
import { currentUser } from '../stores/session.js';
import { orderRevision } from '../stores/checkout.js';
import { orderApi } from '../api/orders.js';
export function useOrderCounts() {
  const empty = () => ({ all: 0, unpaid: 0, unshipped: 0, unreceived: 0, unreviewed: 0, afterSale: 0 });
  const counts = reactive(empty());
  const failed = ref(false);
  let generation = 0, alive = true;
  async function refresh() {
    const ownerId = currentUser.value?.id, task = ++generation;
    if (!ownerId) return;
    try {
      const response = await orderApi.counts();
      if (!alive || task !== generation || ownerId !== currentUser.value?.id) return;
      if (response.buyerId !== ownerId) throw new Error('订单统计归属校验失败');
      Object.keys(empty()).forEach(key => { counts[key] = Math.max(0, Number(response[key]) || 0); });
      failed.value = false;
    } catch { if (alive && task === generation && ownerId === currentUser.value?.id) failed.value = true; }
  }
  watch(() => currentUser.value?.id, () => { Object.assign(counts, empty()); failed.value = false; void refresh(); }, { immediate: true });
  watch(orderRevision, () => { void refresh(); });
  function onStorage(event) { if (event.key === 'he-feng-ji-orders-updated') void refresh(); }
  function onVisible() { if (document.visibilityState === 'visible') void refresh(); }
  // 跨标签页消息、重新回到页面和可见时定时刷新，覆盖管理员/农户在其他窗口发货。
  window.addEventListener('storage', onStorage);
  window.addEventListener('focus', onVisible);
  document.addEventListener('visibilitychange', onVisible);
  const timer = window.setInterval(onVisible, 30000);
  onBeforeUnmount(() => {
    alive = false; generation++; window.clearInterval(timer);
    window.removeEventListener('storage', onStorage); window.removeEventListener('focus', onVisible);
    document.removeEventListener('visibilitychange', onVisible);
  });
  return { counts, failed, refresh };
}
