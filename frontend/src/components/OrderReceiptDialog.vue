<!-- 收货勾选窗口：重新读取订单，仅允许勾选 SHIPPED 明细，服务器再次校验。 -->
<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { orderApi } from '../api/orders.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser } from '../stores/session.js';
import AccountIcon from './AccountIcon.vue';

const props = defineProps({ modelValue: Boolean, order: Object });
const emit = defineEmits(['update:modelValue', 'confirmed']);
const opened = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) });
const snapshot = ref(null), selectedIds = ref([]), loading = ref(false), saving = ref(false), error = ref('');
const items = computed(() => snapshot.value?.items || []);
const eligible = computed(() => items.value.filter(item => item.status === 'SHIPPED'));
const groups = computed(() => snapshot.value?.shipmentGroups?.length ? snapshot.value.shipmentGroups : [{ merchantName: '禾风集商家', items: items.value }]);
const selectAll = computed({
  get: () => eligible.value.length > 0 && eligible.value.every(item => selectedIds.value.includes(item.id)),
  set: value => { selectedIds.value = value ? eligible.value.map(item => item.id) : []; }
});
const indeterminate = computed(() => selectedIds.value.length > 0 && !selectAll.value);
const stateText = item => ({ UNPAID: '待付款', PAID: '待发货', SHIPPED: '已发货 · 待收货', COMPLETED: '已收货', CANCELLED: '已取消', REFUNDED: '已退款' })[item.status] || item.status;
const reason = item => ({ UNPAID: '付款并发货后才可选择', PAID: '未发货，暂不可确认收货', COMPLETED: '已确认收货，无需重复选择', CANCELLED: '订单已取消，无法选择', REFUNDED: '订单已退款，无法选择' })[item.status] || '当前状态不可选择';
const tracking = item => String(item.trackingNumber || '').trim();
let generation = 0, alive = true;
const isCurrent = (task, ownerId, orderId) => alive && task === generation && props.modelValue && ownerId === currentUser.value?.id && orderId === props.order?.id;

async function initialize() {
  const task = ++generation;
  snapshot.value = null; selectedIds.value = []; error.value = ''; saving.value = false; loading.value = false;
  if (!props.modelValue || !props.order || !currentUser.value) return;
  const ownerId = currentUser.value.id, orderId = props.order.id;
  if (props.order.buyerId !== ownerId) { error.value = '账号已变化，请重新打开订单'; return; }
  loading.value = true;
  try {
    // 避免直接使用列表中的过期状态：商家刚发货或其他窗口刚收货时，先取最新数据。
    const response = await orderApi.detail(orderId);
    if (!isCurrent(task, ownerId, orderId)) return;
    if (response.buyerId !== ownerId || response.id !== orderId) throw new Error('订单归属校验失败，请重新登录');
    snapshot.value = response;
  } catch (cause) { if (isCurrent(task, ownerId, orderId)) error.value = authErrorMessage(cause); }
  finally { if (isCurrent(task, ownerId, orderId)) loading.value = false; }
}

async function confirmReceipt() {
  if (saving.value || loading.value || !snapshot.value) return;
  const ids = [...new Set(selectedIds.value)];
  if (!ids.length) { error.value = '请至少勾选一件已收到的商品'; return; }
  if (ids.some(id => !eligible.value.some(item => item.id === id))) { error.value = '只能选择已发货、待收货的商品，请刷新商品状态'; return; }
  const ownerId = currentUser.value?.id, orderId = snapshot.value.id, task = generation;
  if (!isCurrent(task, ownerId, orderId) || snapshot.value.buyerId !== ownerId) return;
  saving.value = true; error.value = '';
  try {
    const updated = await orderApi.receive(orderId, ownerId, ids);
    if (!isCurrent(task, ownerId, orderId)) return;
    if (updated.buyerId !== ownerId || updated.id !== orderId) throw new Error('订单归属校验失败');
    opened.value = false; emit('confirmed', updated, ids);
  } catch (cause) { if (isCurrent(task, ownerId, orderId)) error.value = authErrorMessage(cause); }
  finally { if (isCurrent(task, ownerId, orderId)) saving.value = false; }
}
watch([() => props.modelValue, () => props.order?.id, () => currentUser.value?.id], () => { void initialize(); }, { immediate: true });
onBeforeUnmount(() => { alive = false; generation++; });
</script>

<template>
  <el-dialog v-model='opened' title='选择确认收货的商品' width='760px' class='order-receipt-dialog' append-to-body :close-on-click-modal='!saving' :close-on-press-escape='!saving' :show-close='!saving' destroy-on-close>
    <div v-loading='loading' class='receipt-dialog-content'>
      <p class='receipt-instructions'>请勾选已经实际收到的商品。未发货商品置灰，无法参与本次收货。</p>
      <el-alert v-if='error' :title='error' type='error' :closable='false' show-icon />
      <div class='receipt-select-bar'>
        <el-checkbox v-model='selectAll' :indeterminate='indeterminate' :disabled='saving || loading || !eligible.length'>全选待收货商品（{{ eligible.length }}）</el-checkbox>
        <button type='button' :disabled='loading || saving' @click='initialize'>刷新商品状态 ↻</button>
      </div>
      <el-checkbox-group v-model='selectedIds' :disabled='saving || loading' class='receipt-products'>
        <section v-for='(group, index) in groups' :key='group.farmerId ?? index' class='receipt-merchant'>
          <h3 v-if='group.items.length'>{{ group.merchantName }}</h3>
          <el-checkbox v-for='item in group.items' :key='item.id' :value='item.id' :disabled='item.status !== `SHIPPED`' class='receipt-product' :class='{ eligible: item.status === `SHIPPED` }' :aria-label='item.productName + `，` + stateText(item)'>
            <div class='receipt-product-line'>
              <el-image :src='item.image' fit='cover'><template #error><AccountIcon name='photo' /></template></el-image>
              <div class='receipt-product-copy'>
                <strong>{{ item.productName }}</strong>
                <small>{{ item.unit || '规格以订单为准' }} · × {{ item.quantity }}</small>
                <p v-if='item.status !== `SHIPPED`' class='receipt-disabled-reason'>{{ reason(item) }}</p>
                <p v-if='tracking(item)' class='receipt-tracking'>物流单号：<span>{{ tracking(item) }}</span></p>
                <p v-else-if='item.status === `SHIPPED`' class='receipt-tracking'>暂无物流单号，请先核实包裹</p>
              </div>
              <span class='order-item-status-tag' :data-status='item.status'>{{ stateText(item) }}</span>
            </div>
          </el-checkbox>
        </section>
      </el-checkbox-group>
      <p v-if='snapshot && !eligible.length' class='receipt-no-eligible'>当前没有可确认收货的商品。已收货、未发货或已取消的商品均无法勾选。</p>
      <p class='receipt-footnote'>本次仅更新勾选商品的收货状态；其余商品保持原状态。</p>
    </div>
    <template #footer>
      <div class='receipt-footer'>
        <span class='receipt-selection-count'>已选 <strong>{{ selectedIds.length }}</strong> 件商品</span>
        <div><el-button :disabled='saving' @click='opened = false'>取消</el-button><el-button type='primary' :loading='saving' :disabled='loading || !selectedIds.length || !snapshot' @click='confirmReceipt'>确认收货（{{ selectedIds.length }}）</el-button></div>
      </div>
    </template>
  </el-dialog>
</template>

<style>
.order-receipt-dialog{--el-color-primary:#315e40;--el-color-primary-light-9:#f0f5ed;max-width:calc(100vw - 24px);max-height:88vh;margin-top:6vh;display:flex;flex-direction:column;border-radius:12px}.order-receipt-dialog .el-dialog__title{color:#315e40;font-weight:600}.order-receipt-dialog .el-dialog__body{overflow-y:auto;min-height:0;padding-top:8px;overscroll-behavior:contain}.receipt-dialog-content{min-height:150px}.receipt-instructions{font-size:13px;line-height:1.8;color:#7e8c73;margin:0 0 15px}.receipt-dialog-content .el-alert{margin-bottom:12px}.receipt-select-bar{display:flex;align-items:center;justify-content:space-between;gap:12px;border-bottom:1px solid #e6ebdf;padding:3px 0 12px}.receipt-select-bar .el-checkbox__label{font-size:12px;color:#607653}.receipt-select-bar button{border:0;background:none;color:#779065;font-size:11px;cursor:pointer;white-space:nowrap}.receipt-select-bar button:disabled{color:#a5ad9d;cursor:wait}.receipt-merchant h3{margin:19px 0 11px;font-size:12px;color:#607650;font-weight:600}.receipt-products .receipt-product{display:flex;width:100%;height:auto;min-height:100px;box-sizing:border-box;margin:0 0 10px;padding:14px;border:1px solid #e3e9dc;border-radius:9px;background:#fff;white-space:normal}.receipt-products .receipt-product .el-checkbox__label{display:block;flex:1;min-width:0;padding-left:12px;white-space:normal}.receipt-product-line{display:flex;align-items:center;gap:12px;min-width:0}.receipt-product-line>.el-image{width:62px;height:62px;flex:0 0 62px;border-radius:6px;background:#eef2e7;display:grid;place-items:center}.receipt-product-line>.el-image svg{width:23px;height:23px;color:#9cab8c}.receipt-product-copy{flex:1;min-width:0}.receipt-product-copy>strong{display:block;color:#415b37;font-size:13px;font-weight:500;line-height:1.6;overflow-wrap:anywhere}.receipt-product-copy>small{display:block;color:#8c9980;font-size:11px;margin-top:5px}.receipt-product-copy p{font-size:11px;line-height:1.7;margin:7px 0 0;overflow-wrap:anywhere}.receipt-tracking{color:#8a987f}.receipt-tracking span{color:#517149;font-variant-numeric:tabular-nums}.receipt-disabled-reason{color:#99a28f}.receipt-product-line>.order-item-status-tag{flex:0 0 auto}.receipt-products .receipt-product.is-checked{border-color:#9db88b;background:#f4f8ee}.receipt-products .receipt-product.is-disabled{background:#fafbf8;border-color:#ecf0e6}.receipt-product.is-disabled .el-image{opacity:.6}.receipt-product.is-disabled .receipt-product-copy>strong{color:#929d87}.receipt-product.is-disabled .order-item-status-tag{opacity:.7}.receipt-footnote{margin:18px 0 0;font-size:11px;line-height:1.8;color:#8e9b83}.receipt-no-eligible{padding:14px;background:#f4f7ef;border-radius:8px;font-size:12px;line-height:1.8;color:#7d9070}.receipt-footer{display:flex;align-items:center;justify-content:space-between;gap:14px}.receipt-selection-count{color:#8b987e;font-size:12px}.receipt-selection-count strong{color:#315e40;font-weight:600;margin:0 3px}.receipt-footer>div{display:flex;gap:8px}.receipt-footer .el-button+.el-button{margin-left:0}@media(max-width:560px){.order-receipt-dialog{padding:16px 12px}.receipt-instructions{font-size:12px}.receipt-select-bar{gap:8px;flex-wrap:wrap}.receipt-select-bar .el-checkbox__label{font-size:11px}.receipt-products .receipt-product{padding:11px 9px}.receipt-product-line{display:grid;grid-template-columns:48px minmax(0,1fr);gap:8px 10px;align-items:start}.receipt-product-line>.el-image{grid-column:1;grid-row:1;width:48px;height:48px;flex-basis:48px}.receipt-product-copy{grid-column:2;grid-row:1}.receipt-products .receipt-product .el-checkbox__input{align-self:flex-start;margin-top:16px}.receipt-product-copy>strong{font-size:12px}.receipt-product-copy>small{font-size:10px}.receipt-product-line>.order-item-status-tag{grid-column:2;grid-row:2;margin-left:0;justify-self:start}.receipt-footer{gap:10px;flex-wrap:wrap}.receipt-footer>div{margin-left:auto}.receipt-footer .el-button{padding-left:12px;padding-right:12px}.receipt-tracking{word-break:break-word}}
</style>