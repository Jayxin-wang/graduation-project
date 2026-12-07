<!-- 平台订单：按官方/农户归属筛选；管理员仅发货官方商品，农户订单提供有原因的售后介入。 -->
<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import { adminApi } from '../api/admin.js';
import { authErrorMessage } from '../api/auth.js';
import { currentAdmin } from '../stores/admin.js';
import { announceOrders } from '../stores/checkout.js';
import AccountIcon from './AccountIcon.vue';
import OrderInterventionRecords from './OrderInterventionRecords.vue';
import '../styles/orders.css';
const rows = ref([]), total = ref(0), page = ref(1), source = ref('OFFICIAL'), status = ref('PAID');
const loading = ref(false), busy = ref(false), errorText = ref(''), interventionAvailable = ref(true);
// 官方商品可逐件发货；合并发货要求所有剩余待发货商品使用相同单号。
const trackingDrafts = reactive({});
function clearTrackingDrafts() { Object.keys(trackingDrafts).forEach(key => delete trackingDrafts[key]); }
function trackingDraft(item) { return trackingDrafts[item.id] || ''; }
function setTrackingDraft(item, value) { trackingDrafts[item.id] = value; }
// 单件发货后刷新列表时，保留其他官方待发货商品的输入内容。
function pruneTrackingDrafts() {
  const waitingIds = new Set(rows.value.flatMap(row => row.items.filter(item => item.farmerId == null && item.status === 'PAID').map(item => String(item.id))));
  Object.keys(trackingDrafts).forEach(key => { if (!waitingIds.has(key)) delete trackingDrafts[key]; });
}
const sources = [{ value: 'OFFICIAL', label: '官方订单' }, { value: 'FARMER', label: '农户订单' }];
const sourceLabel = computed(() => sources.find(item => item.value === source.value)?.label || '官方订单');
const filters = [{ value: 'ALL', label: '全部状态' }, { value: 'UNPAID', label: '待付款' }, { value: 'PAID', label: '待发货' }, { value: 'SHIPPED', label: '待收货' }, { value: 'COMPLETED', label: '已完成' }, { value: 'CANCELLED', label: '已取消' }, { value: 'REFUNDED', label: '已退款' }];
const statusText = value => value === 'PARTIAL_SHIPPED' ? '部分发货' : filters.find(item => item.value === value)?.label || value;
const money = value => Number(value || 0).toFixed(2);
const time = value => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—';
const shipmentRows = order => (order.shipmentGroups || []).flatMap(group => group.shipments || []);
const interventionOpen = ref(false), interventionOrder = ref(null), interventionSaving = ref(false), interventionForm = ref(null);
const form = reactive({ reason: '' });
const rules = { reason: [{ required: true, whitespace: true, message: '请填写介入售后的原因', trigger: 'blur' }, { max: 500, message: '介入原因最多500字', trigger: 'blur' }] };
const hasIntervention = order => Boolean(order.interventions?.length);
const canIntervene = order => order.items.some(item => ['PAID', 'SHIPPED', 'COMPLETED'].includes(item.status));
let generation = 0, contextVersion = 0, alive = true;
const isCurrent = (adminId, context) => alive && currentAdmin.value?.id === adminId && context === contextVersion;
async function load() {
  const task = ++generation, adminId = currentAdmin.value?.id;
  rows.value = []; total.value = 0; errorText.value = ''; loading.value = false;
  if (!adminId) return;
  loading.value = true;
  try {
    const response = await adminApi.orders({ source: source.value, status: status.value, page: page.value - 1, size: 10 });
    if (!alive || task !== generation || currentAdmin.value?.id !== adminId) return;
    if (!response.items.length && page.value > 1) { page.value = Math.max(1, Math.ceil(response.total / 10)); return void load(); }
    rows.value = response.items; total.value = response.total; interventionAvailable.value = response.interventionAvailable !== false; pruneTrackingDrafts();
  } catch (error) { if (alive && task === generation) errorText.value = authErrorMessage(error); }
  finally { if (task === generation) loading.value = false; }
}
async function submitShipment(request, successMessage) {
  const adminId = currentAdmin.value?.id, context = contextVersion;
  if (!adminId) return;
  busy.value = true;
  try {
    await request();
    if (!isCurrent(adminId, context)) return;
    announceOrders();
    await load();
    if (isCurrent(adminId, context)) ElMessage.success(successMessage);
  } catch (error) {
    if (isCurrent(adminId, context) && error !== 'cancel' && error !== 'close') ElMessage.error(authErrorMessage(error));
  } finally {
    if (isCurrent(adminId, context)) busy.value = false;
  }
}
async function shipItem(item) {
  if (busy.value || loading.value || source.value !== 'OFFICIAL' || item.farmerId != null || item.status !== 'PAID') return;
  const number = trackingDraft(item).trim();
  if (!number) return void ElMessage.warning('请填写该商品的物流单号');
  if (!/^[A-Za-z0-9-]{4,50}$/.test(number)) return void ElMessage.warning('物流单号需为4至50位字母、数字或连字符');
  // 农户商品不在管理员发货范围内；此处只提交当前官方商品。
  await submitShipment(() => adminApi.shipItem(item.id, number), '该官方商品已发货');
}
async function ship(order) {
  if (busy.value || loading.value || source.value !== 'OFFICIAL') return;
  const waiting = order.items.filter(item => item.farmerId == null && item.status === 'PAID');
  if (!waiting.length) return;
  const numbers = waiting.map(item => trackingDraft(item).trim());
  if (numbers.some(value => !value)) return void ElMessage.warning('请为每个待发货商品填写物流单号');
  if (numbers.some(value => !/^[A-Za-z0-9-]{4,50}$/.test(value))) return void ElMessage.warning('物流单号需为4至50位字母、数字或连字符');
  if (new Set(numbers).size !== 1) return void ElMessage.warning('合并发货要求所有待发货商品的物流单号一致；不同单号请点击各商品旁的“发货”');
  await submitShipment(() => adminApi.shipOrder(order.id, numbers[0]), '官方商品已合并发货');
}
function openIntervention(order) {
  if (busy.value || source.value !== 'FARMER') return;
  interventionOrder.value = order; form.reason = ''; interventionOpen.value = true;
}
async function saveIntervention() {
  if (interventionSaving.value || busy.value || !interventionOrder.value) return;
  const adminId = currentAdmin.value?.id, context = contextVersion, order = interventionOrder.value;
  if (!adminId || !await interventionForm.value?.validate().catch(() => false)) return;
  if (!isCurrent(adminId, context)) return;
  interventionSaving.value = true; busy.value = true;
  try {
    await adminApi.interveneOrder(order.id, adminId, form.reason.trim());
    if (!isCurrent(adminId, context)) return;
    interventionOpen.value = false; announceOrders(); void load();
    ElMessage.success('已登记售后介入，买家和相关农户可查看原因');
  } catch (error) { if (isCurrent(adminId, context)) ElMessage.error(authErrorMessage(error)); }
  finally { if (isCurrent(adminId, context)) { interventionSaving.value = false; busy.value = false; } }
}
watch([source, status, () => currentAdmin.value?.id], () => {
  contextVersion++; page.value = 1; busy.value = false; interventionSaving.value = false; clearTrackingDrafts();
  interventionOpen.value = false; interventionOrder.value = null; void load();
}, { immediate: true });
onBeforeUnmount(() => { alive = false; generation++; contextVersion++; });
</script>

<template>
  <section class="admin-card admin-list-card admin-platform-orders" v-loading="loading">
    <div class="order-list-toolbar">
      <div><h2>平台订单管理</h2><p>{{ source === 'OFFICIAL' ? '查看官方商品订单，填写物流单号并发货。' : '查看农户商品订单状态，必要时登记售后介入并说明原因。' }}</p></div>
      <div class="order-filter">
        <el-select v-model="status" aria-label="筛选订单状态" :disabled="busy"><el-option v-for="item in filters" :key="item.value" :value="item.value" :label="item.label" /></el-select>
        <el-button :disabled="busy || loading" @click="load">刷新</el-button>
      </div>
    </div>
    <div class="admin-order-source-bar">
      <nav class="admin-order-source-tabs" aria-label="订单来源筛选">
        <button v-for="item in sources" :key="item.value" type="button" :class="{ 'is-active': source === item.value }" :aria-pressed="source === item.value" :disabled="busy" @click="source = item.value">{{ item.label }}</button>
      </nav>
      <span class="admin-order-source-count">{{ sourceLabel }} · 共 {{ total }} 笔</span>
    </div>
    <el-alert v-if="source === 'FARMER' && !interventionAvailable" title="订单可正常查看；售后介入需要先完成数据库升级。请在项目终端运行 scripts/Enable-OrderInterventions.ps1。" type="warning" :closable="false" show-icon class="order-alert" />
    <el-alert v-if="errorText" :title="errorText" type="error" :closable="false" show-icon />
    <!-- 与农户订单使用相同列宽；操作列不固定，避免遮住状态和物流。 -->
    <el-table v-loading="loading" :data="rows" row-key="id" class="admin-orders-table" empty-text="当前分类暂无订单">
      <el-table-column label="订单" width="90"><template #default="{ row }"><strong>#{{ row.id }}</strong><small class="admin-table-sub">{{ time(row.createdAt) }}</small></template></el-table-column>
      <el-table-column label="商品（本店）" width="195"><template #default="{ row }"><div v-for="item in row.items" :key="item.id" class="admin-order-line"><el-image :src="item.image || ''" fit="cover" class="admin-order-image"><template #error><AccountIcon name="photo" /></template></el-image><div><strong>{{ item.productName }}</strong><small class="admin-table-sub">¥{{ money(item.price) }} × {{ item.quantity }} · {{ statusText(item.status) }}</small><small v-if="item.trackingNumber" class="admin-table-sub">物流：{{ item.trackingNumber }}</small></div></div></template></el-table-column>
      <el-table-column label="买家" width="105"><template #default="{ row }"><div>{{ row.recipient }}</div><small class="admin-table-sub">{{ row.phone }}</small></template></el-table-column>
      <el-table-column label="件数 / 金额" width="80"><template #default="{ row }">{{ row.items.reduce((sum, item) => sum + item.quantity, 0) }} 件<small class="admin-table-sub">¥{{ money(row.totalAmount) }}</small></template></el-table-column>
      <el-table-column label="收货信息" min-width="125"><template #default="{ row }"><div>{{ row.recipient }} {{ row.phone }}</div><small class="admin-table-sub">{{ row.address }}</small></template></el-table-column>
      <el-table-column label="物流" min-width="120"><template #default="{ row }"><div v-for="shipment in shipmentRows(row)" :key="shipment.trackingNumber" class="admin-shipment-line">{{ shipment.trackingNumber }}<small class="admin-table-sub">{{ shipment.items.length }} 件 · {{ time(shipment.shippedAt) }}</small></div><small v-if="!shipmentRows(row).length" class="admin-table-sub">尚未填写物流</small></template></el-table-column>
      <el-table-column label="状态" width="70"><template #default="{ row }">{{ statusText(row.status) }}</template></el-table-column>
      <el-table-column label="操作" width="260">
        <template #default="{ row }">
          <div v-if="source === 'OFFICIAL' && row.items.some(item => item.farmerId == null && item.status === 'PAID')" class="admin-shipment-actions">
            <div class="admin-shipment-inputs">
              <div v-for="item in row.items.filter(item => item.farmerId == null && item.status === 'PAID')" :key="item.id" class="admin-shipment-input">
                <el-input :model-value="trackingDraft(item)" size="small" placeholder="填写物流单号"
                  :aria-label="'商品 ' + item.productName + ' 的物流单号'" :disabled="busy || loading"
                  @update:model-value="setTrackingDraft(item, $event)">
                  <template #suffix>
                    <el-button link type="primary" size="small" class="shipment-item-button"
                      :aria-label="'发货商品 ' + item.productName" :disabled="busy || loading" @click="shipItem(item)">发货</el-button>
                  </template>
                </el-input>
              </div>
            </div>
            <el-button link type="primary" :disabled="busy || loading" @click="ship(row)">合并发货</el-button>
          </div>
          <span v-if="source === 'FARMER' && hasIntervention(row)" class="order-intervention-tag">平台已介入</span>
          <el-button v-if="source === 'FARMER' && (hasIntervention(row) || canIntervene(row))" link type="warning"
            :disabled="busy || (!hasIntervention(row) && !interventionAvailable)" @click="openIntervention(row)">{{ hasIntervention(row) ? '介入记录' : '介入售后' }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-empty v-if="!loading && !errorText && !rows.length" :description="'当前分类暂无' + sourceLabel" :image-size="88" />
    <el-pagination v-if="total > 10" v-model:current-page="page" layout="prev, pager, next" :page-size="10" :total="total" @current-change="load" />

    <el-dialog v-model="interventionOpen" :title="hasIntervention(interventionOrder || {}) ? '售后介入记录' : '介入农户订单售后'" width="560px" class="order-address-dialog" append-to-body destroy-on-close :close-on-click-modal="!interventionSaving" :close-on-press-escape="!interventionSaving" :show-close="!interventionSaving">
      <template v-if="interventionOrder">
        <p class="order-intervention-order-id">订单 #{{ interventionOrder.id }}</p>
        <OrderInterventionRecords v-if="hasIntervention(interventionOrder)" :records="interventionOrder.interventions" />
        <template v-else>
          <p class="order-demo-note">请说明买家遇到的问题及介入依据。提交后保留经办管理员和时间，买家与相关农户可查看；订单状态保持当前状态，后续协调处理。</p>
          <el-form ref="interventionForm" :model="form" :rules="rules" label-position="top" :disabled="interventionSaving" @submit.prevent="saveIntervention">
            <el-form-item label="介入原因" prop="reason"><el-input v-model="form.reason" type="textarea" :rows="5" maxlength="500" show-word-limit placeholder="例如：买家反馈商品品质问题，多次联系农户未得到处理，平台介入核实并协调售后。" /></el-form-item>
          </el-form>
        </template>
      </template>
      <template #footer><el-button :disabled="interventionSaving" @click="interventionOpen = false">关闭</el-button><el-button v-if="interventionOrder && !hasIntervention(interventionOrder)" type="primary" :loading="interventionSaving" @click="saveIntervention">确认介入并留痕</el-button></template>
    </el-dialog>
  </section>
</template>
