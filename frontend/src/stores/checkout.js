/** 全站共用一个结算 / 模拟支付窗口，商城与个人中心使用相同流程。 */
import { ref, shallowRef, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { currentUser } from './session.js';
import { selectedCount } from './cart.js';
export const checkoutOpen = ref(false);
export const checkoutOrder = shallowRef(null);
export const checkoutOwnerId = ref(null);
export const orderRevision = ref(0);
export function openCheckout() {
  if (!currentUser.value) return ElMessage.warning('请先登录后结算');
  if (!selectedCount.value) return ElMessage.warning('请先勾选要结算的商品');
  checkoutOwnerId.value = currentUser.value.id;
  checkoutOrder.value = null;
  checkoutOpen.value = true;
}
export function openPayment(order) {
  if (order.buyerId !== currentUser.value?.id) return;
  checkoutOwnerId.value = order.buyerId;
  checkoutOrder.value = order;
  checkoutOpen.value = true;
}
export function announceOrders() {
  orderRevision.value++;
  // 只广播刷新标识，不把订单、地址或联系方式写入浏览器存储。
  try { localStorage.setItem('he-feng-ji-orders-updated', Date.now() + ':' + Math.random()); } catch {}
}
watch(() => currentUser.value?.id, () => { checkoutOpen.value = false; checkoutOrder.value = null; checkoutOwnerId.value = null; });
