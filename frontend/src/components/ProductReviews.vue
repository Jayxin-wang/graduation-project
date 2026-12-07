<!-- 商品公开评价：只展示服务端的已购评价，不生成演示好评。 -->
<script setup>
import { onBeforeUnmount, ref, watch } from 'vue';
import { reviewApi } from '../api/reviews.js';
import { authErrorMessage } from '../api/auth.js';
const props = defineProps({ productId: { type: String, required: true } });
const emit = defineEmits(['count']);
const data = ref(null), loading = ref(false), error = ref(''), page = ref(1), withImages = ref(false);
let generation = 0, alive = true;
const score = value => value == null ? '—' : Number(value).toFixed(2);
const half = value => Math.round(Number(value || 0) * 2) / 2;
const date = value => new Date(value).toLocaleDateString('zh-CN');
const dimensions = [['productRating', '商品品质'], ['logisticsRating', '物流体验'], ['serviceRating', '商家服务']];
async function load() {
  const task = ++generation, productId = props.productId;
  loading.value = true; error.value = ''; data.value = null;
  try {
    const response = await reviewApi.list(productId, { page: page.value - 1, size: 10, withImages: withImages.value });
    if (!alive || task !== generation || productId !== props.productId) return;
    data.value = response; emit('count', response.available ? response.summary.count : null);
  } catch (cause) { if (alive && task === generation) error.value = authErrorMessage(cause); }
  finally { if (alive && task === generation) loading.value = false; }
}
function filter(value) { if (withImages.value === value) return; withImages.value = value; page.value = 1; void load(); }
watch(() => props.productId, () => { page.value = 1; withImages.value = false; emit('count', null); void load(); }, { immediate: true });
onBeforeUnmount(() => { alive = false; generation++; });
</script>
<template>
  <section class='product-reviews' v-loading='loading' aria-label='买家评价'>
    <div class='reviews-heading'><div><span class='reviews-kicker'>VOICES FROM THE TABLE</span><h2>来自餐桌的真实反馈</h2></div><p>收货后评价 · 每笔订单商品限评一次</p></div>
    <div v-if='error' class='reviews-state' role='alert'><p>{{ error }}</p><el-button @click='load'>重新加载</el-button></div>
    <template v-else-if='data?.available'>
      <div class='reviews-overview'>
        <div class='reviews-total'><span>综合评分</span><strong>{{ score(data.summary.overallRating) }}<small> / 5</small></strong><el-rate :model-value='half(data.summary.overallRating)' disabled allow-half /><p>{{ data.summary.count }} 条已购评价</p></div>
        <div class='reviews-dimensions'><div v-for='[key, label] in dimensions' :key='key'><span>{{ label }}</span><el-rate :model-value='half(data.summary[key])' disabled allow-half /><b>{{ score(data.summary[key]) }}</b></div><p>综合分由商品、物流和商家服务三项等权平均，保留两位小数。</p></div>
      </div>
      <div class='reviews-filters' aria-label='评价筛选'><button :class='{ active: !withImages }' @click='filter(false)'>全部评价（{{ data.summary.count }}）</button><button :class='{ active: withImages }' @click='filter(true)'>有图评价（{{ data.summary.withImagesCount }}）</button></div>
      <article v-for='review in data.items' :key='review.id' class='review-entry'>
        <div class='review-entry-head'><div class='review-author'><span class='review-avatar'>{{ review.author?.slice(0, 1) }}</span><div><strong>{{ review.author }}</strong><small>已购评价</small></div></div><time :datetime='review.createdAt'>{{ date(review.createdAt) }}</time></div>
        <div class='review-entry-score'><el-rate :model-value='half(review.overallRating)' disabled allow-half /><strong>{{ score(review.overallRating) }} 分</strong><span>商品 {{ review.productRating }} / 物流 {{ review.logisticsRating }} / 服务 {{ review.serviceRating }}</span></div>
        <p class='review-text'>{{ review.content }}</p>
        <div v-if='review.images?.length' class='review-photos'><el-image v-for='(image, index) in review.images' :key='image' :src='image' :alt='`买家返图 ${index + 1}`' fit='cover' loading='lazy' :preview-src-list='review.images' :initial-index='index' preview-teleported hide-on-click-modal><template #error><span>图片加载失败</span></template></el-image></div>
        <div v-if='review.reply' class='review-reply'><strong>商家回复</strong><p>{{ review.reply }}</p><small v-if='review.repliedAt'>{{ date(review.repliedAt) }}</small></div>
      </article>
      <div v-if='!data.items.length' class='reviews-state'><span class='reviews-empty-mark'>✧</span><h3>{{ withImages ? '还没有买家晒图' : '这份新鲜，期待你的第一条评价' }}</h3><p>购买并确认收货后，可在个人中心的订单中分享体验。</p></div>
      <el-pagination v-if='data.total > 10' v-model:current-page='page' layout='prev, pager, next' :page-size='10' :total='data.total' @current-change='load' />
    </template>
    <div v-else-if='data && !data.available' class='reviews-state'><h3>评价功能正在准备中</h3><p>数据库升级完成后，这里将展示买家的评分和返图。</p></div>
  </section>
</template>
<style scoped>
.product-reviews{--el-rate-fill-color:#49734d;--el-rate-disabled-void-color:#e4e9e1;--el-rate-void-color:#e4e9e1;min-height:240px;padding:28px 6px;color:#273e2d}.product-reviews :deep(.el-rate){--el-rate-fill-color:#49734d;--el-rate-disabled-void-color:#dce4d5}.reviews-heading{display:flex;justify-content:space-between;align-items:end;gap:16px;margin-bottom:26px}.reviews-heading h2{font-size:24px;margin:8px 0 0;font-weight:600}.reviews-kicker{font-size:10px;letter-spacing:2px;color:#84917c}.reviews-heading p,.reviews-dimensions>p{font-size:12px;color:#7b8577;line-height:1.8}.reviews-overview{display:flex;gap:48px;padding:26px 34px;border:1px solid #e5eadf;border-radius:16px;background:#f8faf4}.reviews-total{min-width:170px;border-right:1px solid #e0e7d8;padding-right:38px}.reviews-total>span{font-size:13px;color:#748169}.reviews-total>strong{display:block;font-size:44px;font-weight:500;line-height:1.6;color:#315e40}.reviews-total small{font-size:14px;color:#8c9787}.reviews-total p{font-size:12px;color:#84917c;margin:6px 0}.reviews-dimensions{flex:1;align-content:center}.reviews-dimensions>div{display:flex;gap:20px;align-items:center;margin:5px 0}.reviews-dimensions>div>span{font-size:13px}.reviews-dimensions b{font-size:13px;font-weight:500}.reviews-filters{display:flex;gap:12px;margin:28px 0 2px;flex-wrap:wrap}.reviews-filters button{border:1px solid #e2e8dc;border-radius:24px;padding:9px 17px;background:#fff;color:#77816f;cursor:pointer}.reviews-filters button.active{border-color:#315e40;background:#315e40;color:#fff}.review-entry{padding:27px 0;border-bottom:1px solid #edf0e8}.review-entry-head{display:flex;justify-content:space-between;align-items:center}.review-author{display:flex;align-items:center;gap:12px}.review-avatar{width:40px;height:40px;border-radius:50%;background:#edf2e6;color:#607656;display:grid;place-items:center}.review-author strong{font-size:14px;font-weight:500}.review-author small{display:block;font-size:10px;color:#769269;margin-top:4px}.review-entry-head time{font-size:12px;color:#9ba193}.review-entry-score{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin:13px 0 0}.review-entry-score strong{font-size:13px;font-weight:500}.review-entry-score>span{font-size:11px;color:#929b8a}.review-text,.review-reply p{font-size:14px;line-height:1.9;white-space:pre-wrap;overflow-wrap:anywhere}.review-photos{display:flex;gap:10px;flex-wrap:wrap;margin:14px 0}.review-photos .el-image{width:96px;height:96px;border-radius:10px;background:#f2f4ec;cursor:zoom-in}.review-photos :deep(.el-image__error){font-size:11px}.review-reply{padding:16px 20px;background:#f6f8f1;border-radius:10px;margin-top:18px}.review-reply>strong{font-size:12px;color:#648454}.review-reply p{margin:7px 0}.review-reply small{font-size:11px;color:#9ba193}.reviews-state{text-align:center;padding:48px 15px;color:#8a9681}.reviews-state h3{font-size:16px;font-weight:500;color:#58714c}.reviews-state p{font-size:13px;line-height:1.8}.reviews-empty-mark{font-size:35px;color:#b6c4a4}.product-reviews>.el-pagination{justify-content:center;margin-top:26px}@media(max-width:650px){.product-reviews{padding:14px 0}.reviews-heading{display:block}.reviews-heading h2{font-size:20px}.reviews-overview{gap:18px;padding:20px 16px;flex-direction:column}.reviews-total{border-right:0;border-bottom:1px solid #e0e7d8;padding:0 0 15px;display:flex;align-items:center;gap:12px;flex-wrap:wrap}.reviews-total>strong{font-size:32px}.reviews-dimensions>div{gap:14px}.review-photos .el-image{width:82px;height:82px}.review-entry-score{gap:8px}.review-entry-score>span{width:100%}}
</style>