<!--
  管理员和农户共用数据看板，各自使用受权限保护的只读接口。
  身份、日期范围改变时清空旧值，使用请求序号避免旧请求覆盖新结果。
-->
<script setup>
import { computed, ref, watch, onBeforeUnmount } from 'vue';
import { adminApi } from '../api/admin.js';
import { farmerApi } from '../api/farmer.js';
import { authErrorMessage } from '../api/auth.js';
import { orderRevision } from '../stores/checkout.js';
import { chartMoney, chartNumber } from '../utils/analytics-chart.js';
import OverviewSalesChart from './OverviewSalesChart.vue';
import OverviewBarChart from './OverviewBarChart.vue';
import '../styles/overview-analytics.css';
const props = defineProps({ scope: { type: String, required: true }, identityId: [Number, String] });
const emit = defineEmits(['refresh', 'auth-error']);
const days = ref(7), data = ref(null), loading = ref(false), error = ref('');
let requestVersion = 0, alive = true;
const palette = { UNPAID: '#c1c8b3', PAID: '#b89a60', PARTIAL_SHIPPED: '#a1ae6c', SHIPPED: '#6f947d', COMPLETED: '#315e40', CANCELLED: '#d3d5cd', REFUNDED: '#b58a76', AFTER_SALE: '#a29b91' };
const circumference = 2 * Math.PI * 65;
const orderCount = computed(() => data.value?.totals?.orderCount || 0);
const segments = computed(() => {
  let offset = 0;
  return (data.value?.orderStatuses || []).map(item => {
    const length = orderCount.value ? item.count / orderCount.value * circumference : 0;
    const result = { ...item, length, offset, color: palette[item.code] || '#8fa77a' };
    offset += length; return result;
  });
});
const categoryItems = computed(() => (data.value?.categories || []).map(item => ({ id: item.code, label: item.label, value: item.count })));
const categoryCount = computed(() => categoryItems.value.reduce((sum, item) => sum + item.value, 0));
const rankingItems = computed(() => (data.value?.topProducts || []).map(item => ({ id: item.id, label: item.name, value: item.quantity, amount: item.amount })));
const updatedTime = computed(() => data.value?.generatedAt ? new Date(data.value.generatedAt).toLocaleString('zh-CN', { hour12: false, timeZone: 'Asia/Shanghai' }) : '');
async function load() {
  const version = ++requestVersion, owner = props.identityId, scope = props.scope, range = days.value;
  data.value = null; error.value = '';
  if (!owner) { loading.value = false; return; }
  loading.value = true;
  try {
    const result = await (scope === 'admin' ? adminApi : farmerApi).analytics(range);
    if (!alive || version !== requestVersion || owner !== props.identityId || scope !== props.scope) return;
    data.value = result;
  } catch (failure) {
    if (!alive || version !== requestVersion) return;
    error.value = authErrorMessage(failure);
    if ([401, 403].includes(failure.response?.status)) emit('auth-error', failure);
  } finally { if (alive && version === requestVersion) loading.value = false; }
}
function refresh() { load(); emit('refresh'); }
function onStorage(event) { if (event.key === 'he-feng-ji-orders-updated') refresh(); }
watch([() => props.scope, () => props.identityId, days], load, { immediate: true });
watch(orderRevision, refresh);
window.addEventListener('storage', onStorage);
onBeforeUnmount(() => { alive = false; requestVersion++; window.removeEventListener('storage', onStorage); });
</script>
<template>
  <section class="overview-analytics" :aria-busy="loading" aria-label="经营数据可视化">
    <header class="analytics-section-head">
      <div><h2>数据看板 <span>{{ scope === 'admin' ? '全平台' : '我的经营' }}</span></h2><p>{{ scope === 'admin' ? '看见平台的销售变化与商品表现' : '了解自家商品的销售与订单情况' }}</p></div>
      <div class="analytics-controls">
        <div class="analytics-range" aria-label="销售趋势统计范围"><button v-for="range in [7, 30]" :key="range" type="button" :aria-pressed="days === range" :disabled="!identityId" @click="days = range">近 {{ range }} 天</button></div>
        <button type="button" class="analytics-refresh" :disabled="loading" @click="refresh"><svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M20 7v5h-5M4 17v-5h5M6 7a7 7 0 0 1 11-1l3 3M4 15l3 3a7 7 0 0 0 11-1" /></svg><span>刷新</span></button>
      </div>
    </header>
    <div v-if="error" class="analytics-error" role="alert"><div><strong>统计数据暂时无法加载</strong><p>{{ error }}</p></div><button type="button" @click="load">重新加载</button></div>
    <div v-else-if="loading || !data" class="analytics-loading" role="status"><span class="analytics-loading-dot"></span>正在读取经营数据…</div>
    <template v-else>
      <div class="analytics-grid">
        <article class="analytics-card analytics-sales-card">
          <div class="analytics-card-head"><div><h3>销售趋势</h3><p>近 {{ data.days }} 天 · 按下单日期汇总</p></div><span class="analytics-unit">模拟交易</span></div>
          <div class="analytics-period"><div><span>有效销售额</span><strong>¥{{ chartMoney(data.period.salesAmount) }}</strong></div><p><b>{{ chartNumber(data.period.paidOrderCount) }}</b> 个有效订单 <i></i> 售出 <b>{{ chartNumber(data.period.salesQuantity) }}</b> 件</p></div>
          <OverviewSalesChart :points="data.trend" />
          <p class="analytics-chart-footnote">鼠标悬停、轻触或使用方向键，查看单日数据</p>
        </article>
        <article class="analytics-card analytics-orders-card">
          <div class="analytics-card-head"><div><h3>订单状态分布</h3><p>{{ scope === 'admin' ? '全平台主订单去重统计' : '仅统计属于我的订单部分' }}</p></div><span class="analytics-unit">累计 / 单</span></div>
          <div class="analytics-status-body">
            <svg class="analytics-donut" viewBox="0 0 200 200" role="img" :aria-label="'累计' + orderCount + '个订单，各状态详情见旁边图例'">
              <circle cx="100" cy="100" r="65" fill="none" stroke="#edf1e5" stroke-width="19" />
              <circle v-for="item in segments.filter(segment => segment.count > 0)" :key="item.code" cx="100" cy="100" r="65" fill="none" :stroke="item.color" stroke-width="19" :stroke-dasharray="item.length + ' ' + (circumference - item.length)" :stroke-dashoffset="-item.offset" transform="rotate(-90 100 100)"><title>{{ item.label }}：{{ item.count }} 单（{{ (item.count / orderCount * 100).toFixed(1) }}%）</title></circle>
              <text x="100" y="99" text-anchor="middle" class="analytics-donut-total">{{ chartNumber(orderCount) }}</text><text x="100" y="122" text-anchor="middle" class="analytics-axis-label">累计订单</text>
            </svg>
            <ul class="analytics-status-legend"><li v-for="item in segments" :key="item.code" :class="{ 'is-zero': !item.count }"><span><i :style="{ background: item.color }"></i>{{ item.label }}</span><b>{{ chartNumber(item.count) }}</b></li></ul>
          </div>
          <p class="analytics-chart-footnote">{{ orderCount ? '部分发货单独计数，每笔订单只归入一种状态' : '还没有订单，后续订单状态将在这里展示' }}</p>
        </article>
        <article class="analytics-card analytics-categories-card">
          <div class="analytics-card-head"><div><h3>商品分类分布</h3><p>共 {{ chartNumber(categoryCount) }} 件商品档案，含在售、下架及审核中商品</p></div><span class="analytics-unit">累计 / 件</span></div>
          <OverviewBarChart v-if="categoryCount" :items="categoryItems" label="各分类商品数量，横轴从零开始" />
          <div v-else class="analytics-chart-empty"><strong>还没有商品档案</strong><span>添加商品后，这里会展示分类分布</span></div>
        </article>
        <article class="analytics-card analytics-ranking-card">
          <div class="analytics-card-head"><div><h3>热销商品 <span>TOP 5</span></h3><p>按累计有效销量排序，名称取下单商品快照</p></div><span class="analytics-unit">累计 / 件</span></div>
          <OverviewBarChart v-if="rankingItems.length" :items="rankingItems" ranking label="销量前五名，悬停或聚焦柱形可查看销售额" />
          <div v-else class="analytics-chart-empty"><strong>等待第一笔有效销售</strong><span>产生已付款订单后，这里会显示热销商品</span></div>
        </article>
      </div>
      <footer class="analytics-method"><p>统计口径：销售额与销量仅计入待发货、已发货、已完成的商品明细，不含未付款、已取消、已退款。日期采用北京时间，交易为模拟支付。</p><span>更新于 {{ updatedTime }}</span></footer>
    </template>
  </section>
</template>
