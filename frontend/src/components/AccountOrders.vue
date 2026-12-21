<!-- 个人订单：状态来自数据库；收货后逐件评价，物流与已发布评价可以回看。 -->
<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { RouterLink } from 'vue-router';
import { orderApi } from '../api/orders.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser } from '../stores/session.js';
import { openPayment, orderRevision, announceOrders } from '../stores/checkout.js';
import { loadCatalog } from '../stores/catalog.js';
import AccountIcon from './AccountIcon.vue';
import OrderInterventionRecords from './OrderInterventionRecords.vue';
import OrderReviewDialog from './OrderReviewDialog.vue';
import OrderReceiptDialog from './OrderReceiptDialog.vue';
import '../styles/orders.css';

const props = defineProps({ filter: { type: String, default: 'all' } });
const rows = ref([]), total = ref(0), page = ref(1), loading = ref(false), busy = ref(false), errorText = ref('');
const detailOpen = ref(false), detail = ref(null), detailLoading = ref(false), detailError = ref('');
const addressOpen = ref(false), addressOrder = ref(null), addressForm = ref(null), addressSaving = ref(false);
const address = reactive({ recipient: '', phone: '', address: '' });
const afterSaleOpen = ref(false), afterSale = ref(null), afterSaleLoading = ref(false), afterSaleError = ref('');
// 页面用“待评价 / 退款售后”，后台仍保留准确的完成、取消和退款状态。
const serverStatus = computed(() => ({ unpaid: 'UNPAID', unshipped: 'PAID', unreceived: 'SHIPPED', completed: 'COMPLETED', unreviewed: 'UNREVIEWED', cancelled: 'AFTER_SALE', afterSale: 'AFTER_SALE' })[props.filter] || 'ALL');
// 评价弹窗保留独立的订单快照，列表更新后也能继续评价下一件商品。
const receiptOpen = ref(false), receiptOrder = ref(null);
function showReceipt(order) {
  if (busy.value || order.buyerId !== currentUser.value?.id || !canReceive(order)) return;
  receiptOrder.value = order; receiptOpen.value = true;
}
function receiptConfirmed(updated, itemIds) {
  if (!alive || updated.buyerId !== currentUser.value?.id) return;
  if (detailOpen.value && detail.value?.id === updated.id) detail.value = updated;
  announceOrders(); void loadCatalog(true);
  ElMessage.success('已确认 ' + itemIds.length + ' 件商品收货');
  const next = updated.items.find(item => itemIds.includes(item.id) && item.canReview);
  if (next) showReview(updated, next.id);
}
const reviewOpen = ref(false), reviewOrder = ref(null), reviewItemId = ref(null);
function showReview(order, itemId) {
  if (order.buyerId !== currentUser.value?.id) return;
  reviewOrder.value = order; reviewItemId.value = itemId || order.items.find(item => item.canReview)?.id || order.items.find(item => item.reviewed)?.id;
  reviewOpen.value = true;
}
function reviewed() { announceOrders(); }
const money = value => Number(value || 0).toFixed(2);
const time = value => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—';
const statusText = value => ({ UNPAID: '待付款', PAID: '待发货', PARTIAL_SHIPPED: '部分发货', SHIPPED: '待收货', COMPLETED: '已收货', CANCELLED: '已取消', REFUNDED: '已退款' })[value] || value;
// 商品状态只取这一件订单明细，不继承整单或商家的“部分发货”状态。
const itemState = item => item.status === 'COMPLETED' ? (item.reviewed ? 'REVIEWED' : item.canReview ? 'UNREVIEWED' : 'COMPLETED') : item.status;
const itemStatusText = item => ({ SHIPPED: '已发货 · 待收货', UNREVIEWED: '已收货 · 待评价', REVIEWED: '已评价' })[itemState(item)] || statusText(item.status);
const itemTracking = item => String(item.trackingNumber || '').trim();
const itemTrackingPlaceholder = item => ({ UNPAID: '付款并发货后显示物流单号', PAID: '待发货，暂无物流单号', CANCELLED: '订单已取消', REFUNDED: '暂无物流单号' })[item.status] || '物流单号待商家补充';
const merchantGroups = order => Array.isArray(order.shipmentGroups) ? order.shipmentGroups : [{ farmerId: 'legacy', merchantName: '禾风集商家', status: order.status, items: order.items || [], shipments: [] }];
const shipmentProductSummary = shipment => shipment.items.map(item => `${item.productName} × ${item.quantity}`).join('、');
const canReceive = order => order.items.some(item => item.status === 'SHIPPED');
const beforeShipment = order => order.items.length > 0 && order.items.every(item => ['UNPAID', 'PAID'].includes(item.status));
const isAfterSale = order => ['CANCELLED', 'REFUNDED'].includes(order.status);
const canRemove = order => order.status === 'COMPLETED' || isAfterSale(order);
const emptyText = computed(() => ({ unpaid: '暂无待付款订单', unshipped: '暂无待发货订单', unreceived: '暂无待收货订单', unreviewed: '暂无待评价订单', afterSale: '暂无退款 / 售后订单' })[props.filter] || '这里还没有订单');
const addressRules = {
  recipient: [{ required: true, whitespace: true, message: '请填写收货人', trigger: 'blur' }, { max: 30, message: '收货人最多30字', trigger: 'blur' }],
  phone: [{ required: true, pattern: /^1[0-9]{10}$/, message: '请填写11位手机号码', trigger: 'blur' }],
  address: [{ required: true, whitespace: true, message: '请填写详细收货地址', trigger: 'blur' }, { max: 200, message: '地址最多200字', trigger: 'blur' }]
};
let generation = 0, detailVersion = 0, saleVersion = 0, contextVersion = 0, alive = true;
const messageOf = error => error.isAxiosError ? authErrorMessage(error) : error.message;
const isCurrent = (ownerId, context) => alive && currentUser.value?.id === ownerId && context === contextVersion;

/** 先清理旧分类数据；账号切换或快速切换分类时，丢弃过期响应。 */
async function load() {
  const ownerId = currentUser.value?.id, task = ++generation;
  rows.value = []; total.value = 0; errorText.value = ''; loading.value = false;
  if (!ownerId) return;
  loading.value = true;
  try {
    const response = await orderApi.list({ status: serverStatus.value, page: page.value - 1, size: 10 });
    if (!alive || task !== generation || ownerId !== currentUser.value?.id) return;
    if (!response.items.every(order => order.buyerId === ownerId)) throw new Error('订单归属校验失败，请重新登录');
    // 删除当前分页最后一条订单时，退回仍有记录的上一页。
    if (!response.items.length && page.value > 1) { page.value = Math.max(1, Math.ceil(response.total / 10)); return void load(); }
    rows.value = response.items; total.value = response.total;
  } catch (error) { if (alive && task === generation) errorText.value = messageOf(error); }
  finally { if (task === generation) loading.value = false; }
}
async function showDetail(order) {
  const ownerId = currentUser.value?.id, task = ++detailVersion;
  if (order.buyerId !== ownerId) return;
  detail.value = null; detailError.value = ''; detailOpen.value = true; detailLoading.value = true;
  try {
    const response = await orderApi.detail(order.id);
    if (alive && task === detailVersion && currentUser.value?.id === ownerId && detailOpen.value && response.buyerId === ownerId) detail.value = response;
  } catch (error) { if (alive && task === detailVersion) detailError.value = messageOf(error); }
  finally { if (task === detailVersion) detailLoading.value = false; }
}

/** 取消 / 模拟退款、删除需要确认；收货使用独立商品勾选窗口。 */
async function act(order, action) {
  if (busy.value) return;
  const ownerId = currentUser.value?.id, context = contextVersion;
  if (ownerId !== order.buyerId) return;
  const paidCancel = action === 'cancel' && order.status === 'PAID';
  const title = action === 'remove' ? '删除订单' : paidCancel ? '取消订单并申请退款' : '取消订单';
  const text = action === 'remove' ? '从个人订单中删除这笔记录？删除后将不再显示在个人订单列表中。' : paidCancel ? '取消这笔尚未发货的订单并模拟全额退款？不涉及真实资金，预留库存会恢复。' : '取消这笔待付款订单？预留库存会恢复。';
  busy.value = true;
  try {
    await ElMessageBox.confirm(text, title, { confirmButtonText: '确认', cancelButtonText: '返回', type: 'warning' });
    if (!isCurrent(ownerId, context)) return;
    const updated = await orderApi[action](order.id, ownerId);
    if (!isCurrent(ownerId, context) || updated.buyerId !== ownerId) return;
    if (action === 'remove') { if (detail.value?.id === order.id) detailOpen.value = false; }
    else if (detailOpen.value && detail.value?.id === updated.id) detail.value = updated;
    announceOrders(); void loadCatalog(true);
    ElMessage.success(action === 'remove' ? '订单已删除' : paidCancel ? '订单已取消，模拟退款已完成' : '订单已取消');
  } catch (error) { if (isCurrent(ownerId, context) && error !== 'cancel' && error !== 'close') ElMessage.error(messageOf(error)); }
  finally { if (isCurrent(ownerId, context)) busy.value = false; }
}
function editAddress(order) {
  if (busy.value || order.buyerId !== currentUser.value?.id) return;
  addressOrder.value = order;
  Object.assign(address, { recipient: order.recipient, phone: order.phone, address: order.address });
  addressOpen.value = true;
}
async function saveAddress() {
  if (addressSaving.value || busy.value || !addressOrder.value) return;
  const ownerId = currentUser.value?.id, context = contextVersion, order = addressOrder.value;
  if (ownerId !== order.buyerId || !await addressForm.value?.validate().catch(() => false)) return;
  if (!isCurrent(ownerId, context)) return;
  addressSaving.value = true; busy.value = true;
  try {
    const updated = await orderApi.updateAddress(order.id, ownerId, address);
    if (!isCurrent(ownerId, context) || updated.buyerId !== ownerId) return;
    addressOpen.value = false;
    if (detail.value?.id === updated.id) detail.value = updated;
    announceOrders(); ElMessage.success('收货地址已保存');
  } catch (error) { if (isCurrent(ownerId, context)) ElMessage.error(messageOf(error)); }
  finally { if (isCurrent(ownerId, context)) { addressSaving.value = false; busy.value = false; } }
}
async function showAfterSale(order) {
  const ownerId = currentUser.value?.id, task = ++saleVersion;
  if (ownerId !== order.buyerId) return;
  afterSale.value = null; afterSaleError.value = ''; afterSaleOpen.value = true; afterSaleLoading.value = true;
  try {
    const response = await orderApi.afterSale(order.id);
    if (alive && task === saleVersion && ownerId === currentUser.value?.id && afterSaleOpen.value && response.buyerId === ownerId) afterSale.value = response;
  } catch (error) { if (alive && task === saleVersion) afterSaleError.value = messageOf(error); }
  finally { if (task === saleVersion) afterSaleLoading.value = false; }
}
function onStorage(event) { if (event.key === 'he-feng-ji-orders-updated') void load(); }
function onFocus() {
  if (busy.value || addressOpen.value || reviewOpen.value || receiptOpen.value) return;
  if (!loading.value) void load();
  if (detailOpen.value && detail.value && !detailLoading.value) void showDetail(detail.value);
}
window.addEventListener('focus', onFocus);
onBeforeUnmount(() => window.removeEventListener('focus', onFocus));
window.addEventListener('storage', onStorage);
watch([() => currentUser.value?.id, () => props.filter], () => {
  page.value = 1; contextVersion++; detailVersion++; saleVersion++;
  detailOpen.value = false; addressOpen.value = false; afterSaleOpen.value = false;
  reviewOpen.value = false; reviewOrder.value = null; reviewItemId.value = null;
  receiptOpen.value = false; receiptOrder.value = null;
  detail.value = null; addressOrder.value = null; afterSale.value = null; busy.value = false; addressSaving.value = false;
  void load();
}, { immediate: true });
watch(orderRevision, () => { void load(); });
onBeforeUnmount(() => { alive = false; generation++; contextVersion++; detailVersion++; saleVersion++; window.removeEventListener('storage', onStorage); });
</script>

<template>
  <div class="account-orders" v-loading="loading">
    <div class="order-list-toolbar">
      <p>演示订单与模拟支付，不产生真实资金交易</p>
      <button type="button" :disabled="loading || busy" @click="announceOrders">刷新订单 ↻</button>
    </div>
    <el-alert v-if="errorText" :title="errorText" type="error" :closable="false" show-icon />
    <article v-for="order in rows" :key="order.id" class="order-card" :data-order="order.id">
      <header class="order-card-head">
        <div><strong>订单 #{{ order.id }}</strong><small>{{ time(order.createdAt) }}</small></div>
        <span class="order-status" :data-status="order.status">{{ statusText(order.status) }}</span>
      </header>
      <section v-for="group in merchantGroups(order)" :key="group.farmerId ?? group.merchantName" class="order-merchant-group">
        <header class="order-merchant-head"><strong>{{ group.merchantName }}</strong><span>{{ statusText(group.status) }}</span></header>
        <!-- 每件商品单独显示状态与物流；合并包裹的商品会显示相同的真实单号。 -->
        <div v-for="item in group.items" :key="item.id" class="order-product">
          <el-image :src="item.image" fit="cover"><template #error><AccountIcon name="photo" /></template></el-image>
          <div class="order-product-copy"><strong>{{ item.productName }}</strong><small>{{ item.unit || '商品规格以订单为准' }}</small>
            <button v-if='item.canReview || item.reviewed' class='order-item-review-button' :disabled='busy' @click='showReview(order, item.id)'>{{ item.reviewed ? '查看评价' : '评价这件商品' }} →</button></div>
          <div class="order-item-fulfillment">
            <span class="order-item-status-tag" :data-status="itemState(item)">{{ itemStatusText(item) }}</span>
            <p v-if="itemTracking(item)" class="order-item-tracking"><span>物流单号</span><strong>{{ itemTracking(item) }}</strong></p>
            <small v-else class="order-item-tracking-placeholder">{{ itemTrackingPlaceholder(item) }}</small>
          </div>
          <div class="order-product-price"><strong>¥{{ money(item.price) }}</strong><small>× {{ item.quantity }}</small></div>
        </div>
      </section>
      <footer class="order-card-foot">
        <div><small>{{ order.status === 'REFUNDED' ? '已退金额' : '实付款 / 应付金额' }}</small><strong>¥{{ money(order.totalAmount) }}</strong></div>
        <div class="order-card-actions">
          <el-button size="small" :disabled="busy" @click="showDetail(order)">订单详情</el-button>
          <el-button v-if="beforeShipment(order)" size="small" :disabled="busy" @click="editAddress(order)">修改地址</el-button>
          <el-button v-if="order.status === 'UNPAID'" size="small" :disabled="busy" @click="act(order, 'cancel')">取消订单</el-button>
          <el-button v-if="order.status === 'UNPAID'" type="primary" size="small" :disabled="busy" @click="openPayment(order)">模拟支付</el-button>
          <el-button v-if="order.status === 'PAID' && beforeShipment(order)" size="small" :disabled="busy" @click="act(order, 'cancel')">取消订单并申请退款</el-button>
          <!-- 以下预留按钮暂不绑定事件，后续接入物流、评价及售后申请。 -->
          <el-button v-if="canReceive(order)" size="small" @click="showDetail(order)">查看物流</el-button>
          <el-button v-if="canReceive(order) || order.status === 'COMPLETED'" size="small" title="功能预留">申请售后</el-button>
          <el-button v-if="canReceive(order)" type="primary" size="small" :disabled="busy" @click="showReceipt(order)">确认收货</el-button>
          <el-button v-if="order.status === 'COMPLETED'" size="small" title="功能预留">再来一单</el-button>
          <el-button v-if='order.items.some(item => item.canReview)' type='primary' size='small' :disabled='busy' @click='showReview(order)'>去评价</el-button>
          <el-button v-else-if='order.items.some(item => item.reviewed)' size='small' :disabled='busy' @click='showReview(order)'>查看评价</el-button>
          <el-button v-if="isAfterSale(order)" size="small" :disabled="busy" @click="showAfterSale(order)">售后详情</el-button>
          <el-button v-if="canRemove(order)" size="small" :disabled="busy" @click="act(order, 'remove')">删除订单</el-button>
        </div>
      </footer>
    </article>
    <!-- 空状态使用本组件专属样式，避免父组件 scoped 样式无法覆盖而放大 SVG。 -->
    <div v-if="!loading && !errorText && !rows.length" class="order-empty-state">
      <span class="order-empty-icon"><AccountIcon name="orders" /></span>
      <h3>{{ emptyText }}</h3><p>去购物袋结算，为一日三餐挑选新鲜好物。</p>
      <RouterLink :to="{ name: 'mall' }" class="order-empty-link">去逛商城 →</RouterLink>
    </div>
    <el-pagination v-if="total > 10" v-model:current-page="page" layout="prev, pager, next" :page-size="10" :total="total" @current-change="load" />

    <OrderReceiptDialog v-model='receiptOpen' :order='receiptOrder' @confirmed='receiptConfirmed' />
    <OrderReviewDialog v-model='reviewOpen' :order='reviewOrder' :initial-item-id='reviewItemId' @submitted='reviewed' />
    <el-dialog v-model="addressOpen" title="修改收货地址" width="520px" class="order-address-dialog" append-to-body :close-on-click-modal="!addressSaving" :close-on-press-escape="!addressSaving" :show-close="!addressSaving" destroy-on-close>
      <p class="order-demo-note">整单发货前可以修改，保存后同步到商家的订单信息。</p>
      <el-form ref="addressForm" :model="address" :rules="addressRules" label-position="top" :disabled="addressSaving" @submit.prevent="saveAddress">
        <el-form-item label="收货人" prop="recipient"><el-input v-model="address.recipient" maxlength="30" placeholder="请输入收货人姓名" /></el-form-item>
        <el-form-item label="联系电话" prop="phone"><el-input v-model="address.phone" maxlength="11" inputmode="tel" placeholder="请输入11位手机号" /></el-form-item>
        <el-form-item label="详细地址" prop="address"><el-input v-model="address.address" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="省 / 市 / 区、街道及门牌号" /></el-form-item>
      </el-form>
      <template #footer><el-button :disabled="addressSaving" @click="addressOpen = false">返回</el-button><el-button type="primary" :loading="addressSaving" @click="saveAddress">保存地址</el-button></template>
    </el-dialog>
    <el-drawer v-model="detailOpen" title="订单详情" size="600px" class="order-detail-drawer" append-to-body @close="detailVersion++">
      <div v-loading="detailLoading">
        <el-alert v-if="detailError" :title="detailError" type="error" :closable="false" />
        <template v-if="detail">
          <div class="order-detail-heading"><strong>订单 #{{ detail.id }}</strong><span>{{ statusText(detail.status) }}</span></div>
          <p class="order-demo-note">模拟交易 · 不产生真实扣款、真实配送</p>
          <dl class="order-detail-meta">
            <dt>下单时间</dt><dd>{{ time(detail.createdAt) }}</dd><dt>收货人</dt><dd>{{ detail.recipient }}</dd>
            <dt>联系电话</dt><dd>{{ detail.phone }}</dd><dt>收货地址</dt><dd>{{ detail.address }}</dd>
            <dt>订单金额</dt><dd>¥{{ money(detail.totalAmount) }}（含运费 ¥0.00）</dd>
          </dl>
          <section v-for="group in merchantGroups(detail)" :key="group.farmerId ?? group.merchantName" class="order-detail-merchant">
            <div class="order-detail-merchant-head"><strong>{{ group.merchantName }}</strong><span>{{ statusText(group.status) }}</span></div>
            <div v-for="shipment in group.shipments" :key="shipment.trackingNumber" class="order-detail-shipment">
              <strong>物流单号：{{ shipment.trackingNumber }}</strong><p>{{ shipment.items.length }} 件商品 · 发货时间：{{ time(shipment.shippedAt) }}</p>
              <small>{{ shipmentProductSummary(shipment) }}</small>
            </div>
            <div v-for="item in group.items" :key="item.id" class="order-detail-line">
              <div class="order-detail-line-head"><strong>{{ item.productName }}</strong><span class="order-item-status-tag" :data-status="itemState(item)">{{ itemStatusText(item) }}</span></div>
              <p>¥{{ money(item.price) }} × {{ item.quantity }}</p>
              <p v-if="itemTracking(item)" class="order-item-tracking"><span>物流单号</span><strong>{{ itemTracking(item) }}</strong></p>
              <small v-else class="order-item-tracking-placeholder">{{ itemTrackingPlaceholder(item) }}</small>
            </div>
          </section>
          <OrderInterventionRecords :records="detail.interventions || []" />
        </template>
      </div>
      <template #footer><el-button @click="detailOpen = false">关闭</el-button></template>
    </el-drawer>
    <el-drawer v-model="afterSaleOpen" title="售后详情" size="520px" class="order-detail-drawer" append-to-body @close="saleVersion++">
      <div v-loading="afterSaleLoading">
        <el-alert v-if="afterSaleError" :title="afterSaleError" type="error" :closable="false" />
        <template v-if="afterSale">
          <div class="order-detail-heading"><strong>订单 #{{ afterSale.orderId }}</strong><span>{{ statusText(afterSale.status) }}</span></div>
          <p class="order-demo-note">模拟售后记录 · 不产生真实资金退款</p>
          <dl class="order-detail-meta"><dt>退款金额</dt><dd>¥{{ money(afterSale.refundAmount) }}</dd><dt>处理时间</dt><dd>{{ time(afterSale.processedAt) }}</dd><dt>处理说明</dt><dd>{{ afterSale.reason }}</dd></dl>
        </template>
      </div>
      <template #footer><el-button @click="afterSaleOpen = false">关闭</el-button></template>
    </el-drawer>
  </div>
</template>
