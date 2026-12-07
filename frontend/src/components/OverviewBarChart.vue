<!-- 分类和排行共用水平柱状图，横轴从零开始，长度反映实际数量。 -->
<script setup>
import { computed } from 'vue';
import { useChartWidth } from '../composables/useChartWidth.js';
import { chartMaximum, chartMoney, chartNumber, chartTick } from '../utils/analytics-chart.js';
const props = defineProps({ items: { type: Array, default: () => [] }, ranking: Boolean, label: String });
const { element, width } = useChartWidth();
const left = computed(() => Math.min(128, Math.max(82, width.value * .27)));
const right = 61, top = 18, baseline = 270;
const rowHeight = computed(() => (baseline - top) / Math.max(props.items.length, 1));
const maximum = computed(() => Math.max(1, Math.ceil(chartMaximum(Math.max(0, ...props.items.map(item => item.value))))));
const plotWidth = computed(() => Math.max(1, width.value - left.value - right));
const ticks = computed(() => [...new Set([0, Math.ceil(maximum.value / 2), maximum.value])]);
function name(value) {
  const length = Math.max(5, Math.floor((left.value - 12) / 12));
  return value.length > length ? value.slice(0, length - 1) + '…' : value;
}
const description = item => item.label + '，' + item.value + '件' + (props.ranking ? '，销售额' + chartMoney(item.amount) + '元' : '');
</script>
<template>
  <div ref="element" class="analytics-bar-plot">
    <svg :viewBox="'0 0 ' + width + ' 300'" role="img" :aria-label="label">
      <title>{{ label }}</title>
      <g v-for="tick in ticks" :key="tick"><line :x1="left + tick / maximum * plotWidth" :x2="left + tick / maximum * plotWidth" y1="10" :y2="baseline" class="analytics-gridline" /><text :x="left + tick / maximum * plotWidth" y="293" text-anchor="middle" class="analytics-axis-label">{{ chartTick(tick) }}</text></g>
      <g v-for="(item, index) in items" :key="item.id" tabindex="0" role="img" :aria-label="description(item)" class="analytics-bar-row">
        <title>{{ description(item) }}</title>
        <text :x="left - 12" :y="top + (index + .5) * rowHeight + 4" text-anchor="end" class="analytics-bar-name">{{ name(item.label) }}</text>
        <rect :x="left" :y="top + (index + .5) * rowHeight - 7" :width="item.value / maximum * plotWidth" height="14" rx="3" :fill="ranking && index === 0 ? '#315e40' : '#8fa77a'" />
        <text :x="left + item.value / maximum * plotWidth + 8" :y="top + (index + .5) * rowHeight + 4" class="analytics-bar-value">{{ chartNumber(item.value) }}</text>
      </g>
    </svg>
  </div>
</template>
