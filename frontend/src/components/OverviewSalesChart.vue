<!-- 销售折线图支持鼠标、触屏及方向键查询每日明细。 -->
<script setup>
import { computed, ref, watch } from 'vue';
import { useChartWidth } from '../composables/useChartWidth.js';
import { chartMoney, chartMaximum, chartTick } from '../utils/analytics-chart.js';
const props = defineProps({ points: { type: Array, default: () => [] } });
const { element, width } = useChartWidth();
const activeIndex = ref(null), focused = ref(false);
const left = 58, right = 20, top = 28, baseline = 190;
const ceiling = computed(() => chartMaximum(Math.max(0, ...props.points.map(point => Number(point.amount)))));
const x = index => left + index * Math.max(1, width.value - left - right) / Math.max(1, props.points.length - 1);
const y = amount => baseline - Number(amount) / ceiling.value * (baseline - top);
const line = computed(() => props.points.map((point, index) => (index ? 'L' : 'M') + x(index) + ',' + y(point.amount)).join(' '));
const area = computed(() => props.points.length ? line.value + ' L' + x(props.points.length - 1) + ',' + baseline + ' L' + left + ',' + baseline + ' Z' : '');
const yTicks = computed(() => Array.from({ length: 5 }, (_, index) => ceiling.value * index / 4));
const xTicks = computed(() => {
  const count = Math.min(props.points.length, Math.max(2, Math.floor((width.value - left) / 65)));
  return [...new Set(Array.from({ length: count }, (_, index) => Math.round(index * (props.points.length - 1) / Math.max(1, count - 1))))];
});
const active = computed(() => activeIndex.value == null ? null : props.points[activeIndex.value]);
const tooltipLeft = computed(() => Math.max(0, Math.min(width.value - 188, x(activeIndex.value || 0) - 88)));
const hasSales = computed(() => props.points.some(point => point.orderCount > 0));
function pointAt(event) {
  const rect = event.currentTarget.getBoundingClientRect();
  const position = (event.clientX - rect.left) * width.value / rect.width;
  activeIndex.value = Math.max(0, Math.min(props.points.length - 1, Math.round((position - left) / (width.value - left - right) * (props.points.length - 1))));
}
function keydown(event) {
  if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return;
  event.preventDefault();
  const index = activeIndex.value ?? props.points.length - 1;
  activeIndex.value = event.key === 'Home' ? 0 : event.key === 'End' ? props.points.length - 1 : Math.max(0, Math.min(props.points.length - 1, index + (event.key === 'ArrowRight' ? 1 : -1)));
}
watch(() => props.points, () => { activeIndex.value = null; });
</script>
<template>
  <div ref="element" class="analytics-sales-plot" tabindex="0" role="group"
    :aria-label="active ? active.date + '，销售额' + chartMoney(active.amount) + '元，有效订单' + active.orderCount + '单，销量' + active.quantity + '件' : '每日销售折线图，可用左右方向键查看数值'"
    @keydown="keydown" @focus="focused = true; activeIndex = points.length - 1" @blur="focused = false; activeIndex = null">
    <svg :viewBox="'0 0 ' + width + ' 225'" role="img" aria-label="每日销售额趋势" @pointermove="pointAt" @pointerdown="pointAt" @pointerleave="!focused && (activeIndex = null)">
      <text :x="left" y="13" class="analytics-axis-label">销售额 / 元</text>
      <g v-for="tick in yTicks" :key="tick">
        <line :x1="left" :x2="width - right" :y1="y(tick)" :y2="y(tick)" class="analytics-gridline" />
        <text :x="left - 10" :y="y(tick) + 4" text-anchor="end" class="analytics-axis-label">{{ chartTick(tick) }}</text>
      </g>
      <path v-if="points.length" :d="area" fill="#315e4010" />
      <path v-if="points.length" :d="line" fill="none" stroke="#315e40" stroke-width="2.5" stroke-linejoin="round" stroke-linecap="round" />
      <circle v-for="(point, index) in points" :key="point.date" :cx="x(index)" :cy="y(point.amount)" :r="points.length > 10 ? 2 : 3" fill="#fffefa" stroke="#315e40" stroke-width="1.5" />
      <g v-for="index in xTicks" :key="index"><text :x="x(index)" y="216" text-anchor="middle" class="analytics-axis-label">{{ points[index]?.date.slice(5).replace('-', '/') }}</text></g>
      <g v-if="active"><line :x1="x(activeIndex)" :x2="x(activeIndex)" :y1="top" :y2="baseline" stroke="#a4b493" stroke-dasharray="4 4" /><circle :cx="x(activeIndex)" :cy="y(active.amount)" r="5" fill="#315e40" stroke="#fffefa" stroke-width="2" /></g>
      <text v-if="!hasSales && !active" :x="(left + width - right) / 2" y="108" text-anchor="middle" class="analytics-empty-text">这段时间还没有有效销售</text>
    </svg>
    <div v-if="active" class="analytics-tooltip" role="tooltip" :style="{ left: tooltipLeft + 'px' }">
      <span>{{ active.date }}</span><strong>¥{{ chartMoney(active.amount) }}</strong><small>{{ active.orderCount }} 个有效订单 · 售出 {{ active.quantity }} 件</small>
    </div>
  </div>
</template>
