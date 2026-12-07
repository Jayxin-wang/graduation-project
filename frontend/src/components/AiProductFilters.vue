<!-- 小禾苗商品筛选器：只提交条件，由后端查询；不在浏览器生成推荐结果。 -->
<script setup>
import { reactive } from 'vue';
const props = defineProps({ busy: Boolean, loggedIn: Boolean });
const emit = defineEmits(['apply', 'reset']);
const initial = () => ({ category: '', origin: '', minPrice: '', maxPrice: '', minRating: '', withProvenance: '', favoritesOnly: false, sort: 'featured', keyword: '' });
const form = reactive(initial());
const categories = ['蔬菜','水果','粮油','菌菇','禽蛋鲜肉','川海生鲜','乳制鲜品','清野芳集','礼盒'];
function submit() {
  emit('apply', { ...form, minPrice: form.minPrice === '' ? null : Number(form.minPrice),
    maxPrice: form.maxPrice === '' ? null : Number(form.maxPrice),
    minRating: form.minRating === '' ? null : Number(form.minRating),
    withProvenance: form.withProvenance === '' ? null : form.withProvenance === 'yes' });
}
function reset() { Object.assign(form, initial()); emit('reset'); }
defineExpose({ reset });
</script>

<template>
  <form class="ai-filters" aria-label="商品推荐筛选" @submit.prevent="submit">
    <div class="ai-filter-grid">
      <label>商品分类<select v-model="form.category"><option value="">全部分类</option><option v-for="item in categories" :key="item" :value="item">{{ item }}</option></select></label>
      <label>商品产地<input v-model="form.origin" maxlength="80" placeholder="例如：四川 / 安吉" /></label>
      <label>最低价格（元）<input v-model="form.minPrice" type="number" min="0" max="99999999.99" step="0.01" placeholder="不限" /></label>
      <label>最高价格（元）<input v-model="form.maxPrice" type="number" min="0" max="99999999.99" step="0.01" placeholder="不限" /></label>
      <label>产地溯源<select v-model="form.withProvenance"><option value="">不限</option><option value="yes">已填写</option><option value="no">未填写</option></select></label>
      <label>综合评分<select v-model="form.minRating"><option value="">不限</option><option value="3">3 星及以上</option><option value="4">4 星及以上</option><option value="4.5">4.5 星及以上</option></select></label>
      <label>商品关键词<input v-model="form.keyword" maxlength="80" placeholder="例如：苹果" /></label>
      <label>推荐排序<select v-model="form.sort"><option value="featured">平台推荐</option><option value="priceAsc">价格从低到高</option><option value="priceDesc">价格从高到低</option><option value="rating">评分优先</option></select></label>
    </div>
    <label class="ai-filter-favorite"><input v-model="form.favoritesOnly" type="checkbox" :disabled="!loggedIn" />仅看我的收藏 <small v-if="!loggedIn">登录后可用</small></label>
    <div class="ai-filter-actions"><button type="button" :disabled="busy" @click="reset">清除条件</button><button type="submit" :disabled="busy">{{ busy ? '查询中…' : '筛选并推荐' }}</button></div>
    <small class="ai-filter-hint">价格按商品销售规格筛选；评分来自真实收货评价。</small>
  </form>
</template>
