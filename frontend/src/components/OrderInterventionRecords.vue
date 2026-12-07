<!-- 共用审计展示：管理员、买家、相关农户看到同一份介入原因，不提供修改入口。 -->
<script setup>
defineProps({ records: { type: Array, default: () => [] } });
const time = value => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—';
</script>
<template>
  <section v-if="records.length" class="order-intervention-records" aria-label="平台售后介入记录">
    <h3>平台售后介入记录</h3>
    <article v-for="record in records" :key="record.orderId">
      <div class="intervention-record-head"><strong>已登记介入 · 待协调处理</strong><time>{{ time(record.createdAt) }}</time></div>
      <p class="intervention-record-admin">经办管理员：{{ record.adminName }}</p>
      <p class="intervention-record-reason">{{ record.reason }}</p>
    </article>
    <p class="intervention-record-note">介入已留痕。当前记录不代表退款完成，订单状态及物流仍以实际处理结果为准。</p>
  </section>
</template>
