<!-- 共用结算与模拟收银台：收货信息 → 待付款订单 → 确认模拟支付。 -->
<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { currentUser } from '../stores/session.js';
import { checkoutOpen, checkoutOrder, checkoutOwnerId, announceOrders } from '../stores/checkout.js';
import { cart, cartEntries, unselected, subtotal, flushCart, loadCart, isOwnProduct } from '../stores/cart.js';
import { orderApi } from '../api/orders.js';
import { addressApi, fullAddress } from '../api/addresses.js';
import { authErrorMessage } from '../api/auth.js';
import { loadCatalog } from '../stores/catalog.js';
import '../styles/orders.css';

const router = useRouter();
const serviceReady = ref(false);
const busy = ref(false), loading = ref(false), errorText = ref(''), addressWarning = ref('');
const formRef = ref(), addresses = ref([]), addressId = ref(null), paymentDone = ref(false);
const form = reactive({ recipient: '', phone: '', address: '' });
const lines = computed(() => cartEntries.value.filter(p => !isOwnProduct(p.id) && unselected.value[p.id] !== false));
const money = value => Number(value || 0).toFixed(2);
const title = computed(() => paymentDone.value ? '模拟支付成功' : checkoutOrder.value ? '模拟收银台' : '确认订单');
const rules = {
  recipient: [{ required: true, whitespace: true, message: '请填写收货人', trigger: 'blur' }, { max: 30, message: '最多 30 个字', trigger: 'blur' }],
  phone: [{ required: true, pattern: /^1[0-9]{10}$/, message: '请填写 11 位收货手机号', trigger: 'blur' }],
  address: [{ required: true, whitespace: true, message: '请填写完整收货地址', trigger: 'blur' }, { max: 200, message: '地址最多 200 个字', trigger: 'blur' }]
};
let generation = 0;
function validOwner(ownerId, task) { return task === generation && checkoutOpen.value && currentUser.value?.id === ownerId && checkoutOwnerId.value === ownerId; }
function chooseAddress(id) {
  const value = addresses.value.find(a => a.id === id);
  if (value) Object.assign(form, { recipient: value.recipient, phone: value.phone, address: fullAddress(value) });
}
watch(checkoutOpen, async open => {
  const task = ++generation;
  errorText.value = ''; addressWarning.value = ''; paymentDone.value = false; addresses.value = []; addressId.value = null;
  loading.value = false;
  serviceReady.value = false;
  if (!open || checkoutOrder.value) return;
  const ownerId = checkoutOwnerId.value;
  Object.assign(form, { recipient: currentUser.value?.nickname?.slice(0, 30) || '', phone: currentUser.value?.phone || '', address: '' });
  loading.value = true;
  try {
    const feature = await orderApi.capabilities();
    if (!validOwner(ownerId, task)) return;
    if (feature.version !== 'mock-orders-v1' || !feature.mockPayment) throw new Error('模拟支付服务尚未启用，请重启新版后端');
    serviceReady.value = true;
    try {
      const response = await addressApi.list();
      if (!validOwner(ownerId, task)) return;
      if (response.ownerId !== ownerId) throw new Error('账号已变化，请重新打开结算');
      addresses.value = response.addresses;
      const preferred = addresses.value.find(a => a.defaultAddress) || addresses.value[0];
      if (preferred) { addressId.value = preferred.id; chooseAddress(preferred.id); }
    } catch (error) { if (validOwner(ownerId, task)) addressWarning.value = '暂时无法读取已存地址，可直接填写本次收货信息。'; }
  } catch (error) {
    if (validOwner(ownerId, task)) errorText.value = error.response?.status === 404 ? '模拟支付服务尚未启用，请重启新版后端' : (error.isAxiosError ? authErrorMessage(error) : error.message);
  } finally { if (task === generation) loading.value = false; }
});

async function submit() {
  if (busy.value || loading.value || !serviceReady.value || checkoutOrder.value) return;
  const ownerId = checkoutOwnerId.value, task = generation;
  busy.value = true; errorText.value = '';
  try {
    if (!(await formRef.value?.validate().catch(() => false))) return;
    await flushCart();
    if (!validOwner(ownerId, task)) return;
    const selection = lines.value.map(p => ({ productId: p.id, quantity: cart.value[p.id], expectedPrice: p.price }));
    if (!selection.length) throw new Error('请先勾选要结算的商品');
    const order = await orderApi.create({ expectedUserId: ownerId, ...form, items: selection });
    if (!validOwner(ownerId, task)) return;
    if (order.status !== 'UNPAID' || order.buyerId !== ownerId) throw new Error('订单响应异常，请到我的订单核实状态');
    checkoutOrder.value = order;
    announceOrders();
    // 服务端已移除本次选中项，重新读取；不要发送整份旧购物袋覆盖服务器。
    await loadCart(true);
  } catch (error) {
    if (!validOwner(ownerId, task)) return;
    errorText.value = error.isAxiosError ? authErrorMessage(error) : error.message;
    if ([400, 409].includes(error.response?.status)) {
      // 另一端可能已结算或更改商品，不自动重提订单。
      await Promise.all([loadCart(true), loadCatalog()]);
    }
  }
  finally { if (task === generation) busy.value = false; }
}
async function pay() {
  if (busy.value || !checkoutOrder.value) return;
  const ownerId = checkoutOwnerId.value, task = generation, id = checkoutOrder.value.id;
  busy.value = true; errorText.value = '';
  try {
    const result = await orderApi.pay(id, ownerId);
    if (!validOwner(ownerId, task)) return;
    if (result.buyerId !== ownerId || !['PAID', 'PARTIAL_SHIPPED', 'SHIPPED', 'COMPLETED'].includes(result.status)) throw new Error('付款状态异常，请到我的订单核实');
    checkoutOrder.value = result; paymentDone.value = true; announceOrders();
    void loadCatalog(true);
    ElMessage.success('模拟支付成功，未产生真实扣款');
  } catch (error) { if (validOwner(ownerId, task)) errorText.value = error.isAxiosError ? authErrorMessage(error) : error.message; }
  finally { if (task === generation) busy.value = false; }
}
function viewOrders() { checkoutOpen.value = false; router.push({ name: 'account', query: { tab: 'orders' }, hash: '#account-sections' }); }
onBeforeUnmount(() => { generation++; });
// 切换账号时允许清空旧异步任务的界面锁，新账号重新打开不会停留在“提交中”。
watch(() => currentUser.value?.id, () => { generation++; busy.value = false; loading.value = false; });
</script>

<template>
  <el-dialog v-model="checkoutOpen" :title="title" width="680px" class="checkout-dialog" append-to-body destroy-on-close
    :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy">
    <div class="order-demo-note">毕业设计演示 · 不产生真实扣款、真实配送</div>
    <el-alert v-if="errorText" :title="errorText" type="error" :closable="false" show-icon class="order-alert" />
    <div v-if="paymentDone" class="payment-success">
      <span class="payment-success-check">✓</span><h3>这份新鲜，已为你安排</h3>
      <p>订单 #{{ checkoutOrder.id }} · 模拟付款 ¥{{ money(checkoutOrder.totalAmount) }}</p>
      <small>农户商品由对应农户在管理面板发货；平台商品可在订单中模拟发货。</small>
    </div>
    <template v-else-if="checkoutOrder">
      <div class="payment-amount"><span>本次模拟支付金额</span><strong>¥{{ money(checkoutOrder.totalAmount) }}</strong><small>订单 #{{ checkoutOrder.id }}</small></div>
      <div class="payment-method"><span>✓</span><div><strong>模拟支付</strong><small>无需银行卡、付款码或第三方支付账号</small></div><b>DEMO</b></div>
      <p class="order-address-copy">{{ checkoutOrder.recipient }} · {{ checkoutOrder.phone }}<br>{{ checkoutOrder.address }}</p>
      <p class="order-muted">点击下方按钮确认模拟付款。也可以稍后前往“我的订单 → 待付款”继续支付。</p>
    </template>
    <div v-else v-loading="loading">
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" :disabled="busy || loading" @submit.prevent="submit">
        <el-form-item v-if="addresses.length" label="使用已保存的收货地址"><el-select v-model="addressId" style="width:100%" @change="chooseAddress"><el-option v-for="a in addresses" :key="a.id" :value="a.id" :label="a.recipient + ' · ' + fullAddress(a)" /></el-select></el-form-item>
        <p v-if="addressWarning" class="order-muted">{{ addressWarning }}</p>
        <div class="checkout-form-grid"><el-form-item label="收货人" prop="recipient"><el-input v-model="form.recipient" maxlength="30" /></el-form-item><el-form-item label="收货手机号" prop="phone"><el-input v-model="form.phone" maxlength="11" inputmode="tel" /></el-form-item></div>
        <el-form-item label="完整收货地址" prop="address"><el-input v-model="form.address" type="textarea" :rows="2" maxlength="200" placeholder="请填写省市区、街道及门牌号" /></el-form-item>
      </el-form>
      <div class="checkout-lines"><div v-for="p in lines" :key="p.id"><span>{{ p.name }} <small>× {{ cart[p.id] }}</small></span><strong>¥{{ money(p.price * cart[p.id]) }}</strong></div></div>
      <div class="checkout-total"><span>运费 ¥0.00 · 演示订单免运费</span><strong>合计 ¥{{ money(subtotal) }}</strong></div>
      <p class="order-muted">提交后生成待付款订单，未勾选商品继续保留在购物袋中。价格和库存以服务器确认为准。</p>
    </div>
    <template #footer><div class="checkout-actions">
      <el-button :disabled="busy" @click="checkoutOpen = false">{{ paymentDone ? '继续逛逛' : checkoutOrder ? '稍后支付' : '取消' }}</el-button>
      <el-button v-if="paymentDone" type="primary" @click="viewOrders">查看我的订单</el-button>
      <el-button v-else-if="checkoutOrder" type="primary" :loading="busy" @click="pay">确认模拟支付</el-button>
      <el-button v-else type="primary" :loading="busy" :disabled="loading || !lines.length || !serviceReady" @click="submit">提交订单</el-button>
    </div></template>
  </el-dialog>
</template>
