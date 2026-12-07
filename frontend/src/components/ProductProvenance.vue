<!-- 商品详情和管理员审核共用的只读溯源展示。只展示农户提供的资料，不生成虚构认证。 -->
<script setup>
import { computed } from 'vue';
import AccountIcon from './AccountIcon.vue';
import { growingMethodLabel, profileFor, activeDetailFields, detailFieldValue, plantingFacts, emptyProvenance } from '../utils/product-provenance.js';
const props = defineProps({ provenance: { type: Object, default: null }, origin: { type: String, default: '' }, category: { type: String, default: '' }, compact: Boolean });
defineEmits(['details']);
const photos = computed(() => (props.provenance?.photos || []).filter(photo => photo?.url));
const photoUrls = computed(() => photos.value.map(photo => photo.url));
const profile = computed(() => profileFor(props.category, props.provenance));
const normalized = computed(() => emptyProvenance(props.provenance, props.category));
const legacyFacts = computed(() => normalized.value.legacyPlanting ? plantingFacts(normalized.value.legacyPlanting) : []);
const facts = computed(() => {
  const p = props.provenance;
  if (!p) return [];
  const list = [
    { label: '商品产地', value: props.origin },
    { label: '产地村镇', value: p.villageTown },
    { label: profile.value.baseLabel, value: p.baseName }
  ];
  const fields = activeDetailFields(profile.value, p.details);
  if (props.compact) {
    const summary = fields.find(field => field.key === profile.value.summaryKey);
    const value = profile.value.planting ? growingMethodLabel(p.growingMethod)
      : summary ? detailFieldValue(summary, p.details?.[summary.key]) : '';
    return [...list, { label: profile.value.summaryLabel || '溯源类型', value: value || '未说明' }].filter(item => item.value);
  }
  const specific = fields.map(field => ({ label: field.label, value: detailFieldValue(field, p.details?.[field.key]) }));
  return [...list, ...(profile.value.planting ? plantingFacts(p) : []), ...specific].filter(item => item.value);
});
</script>

<template>
  <section class="trace-view" :class="{ 'trace-view--compact': compact }" aria-label="产地溯源信息">
    <template v-if="provenance">
      <header class="trace-heading">
        <div><span class="trace-kicker">FROM THE FIELD</span><h2><AccountIcon name="address" />产地溯源</h2></div>
        <span class="trace-source">农户填报 · 随商品审核</span>
      </header>
      <dl class="trace-facts"><div v-for="fact in facts" :key="fact.label"><dt>{{ fact.label }}</dt><dd :title="compact ? fact.value : undefined">{{ fact.value }}</dd></div></dl>
      <button v-if="compact" type="button" class="trace-details-link" @click="$emit('details')">查看生产过程与实拍图 <span aria-hidden="true">→</span></button>
      <template v-else>
        <p class="trace-profile-note">{{ profile.title }} · 仅展示农户已填写的适用信息</p>
        <details v-if="legacyFacts.length" class="trace-legacy-readonly">
          <summary>旧版通用表单资料</summary><p>以下沿用旧版字段原意展示，不自动推断为当前分类的养殖、捕捞或加工事实。</p>
          <dl class="trace-facts"><div v-for="fact in legacyFacts" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div></dl>
        </details>
        <article v-if="provenance.productionDescription" class="trace-production"><h3>生产过程</h3><p>{{ provenance.productionDescription }}</p></article>
        <div v-if="photos.length" class="trace-photo-section">
          <h3>{{ profile.photoLabel }} <span>{{ photos.length }} 张</span></h3>
          <div class="trace-photo-grid"><figure v-for="(photo, index) in photos" :key="photo.url">
            <el-image :src="photo.url" :alt="photo.caption || '基地实拍图 ' + (index + 1)" fit="cover" loading="lazy" :preview-src-list="photoUrls" :initial-index="index" preview-teleported>
              <template #error><div class="trace-image-error"><AccountIcon name="photo" /><span>图片暂时无法显示</span></div></template>
            </el-image>
            <figcaption>{{ photo.caption || '基地实拍图 ' + (index + 1) }}</figcaption>
          </figure></div>
        </div>
        <p class="trace-disclaimer">以上为农户填写的产地与生产资料，供选购参考；平台审核不等同于第三方检验或认证。未填写的内容不作推断。</p>
      </template>
    </template>
    <div v-else class="trace-empty"><AccountIcon name="address" /><h3>产地故事，待农户补充</h3><p>该商品暂未提供详细溯源资料，商品产地以已发布的信息为准。</p><span v-if="origin">商品产地：{{ origin }}</span></div>
  </section>
</template>

<style scoped>
.trace-view { --trace-green: #315e40; color: #273b2d; padding: 8px 0; min-width: 0; }
.trace-heading { display: flex; justify-content: space-between; align-items: center; gap: 14px; margin-bottom: 24px; }
.trace-kicker { color: #8a997c; font-size: 10px; letter-spacing: 2px; }
.trace-heading h2 { display: flex; align-items: center; gap: 8px; margin: 8px 0 0; font-size: 22px; font-weight: 500; color: var(--trace-green); }
.trace-heading h2 :deep(svg) { width: 22px; height: 22px; }
.trace-source { color: #6b7d62; font-size: 11px; background: #edf2e8; padding: 7px 10px; border-radius: 4px; }
.trace-facts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 24px; margin: 0; }
.trace-facts > div { display: grid; grid-template-columns: 104px minmax(0, 1fr); padding: 14px 0; border-bottom: 1px solid #e9ede3; gap: 10px; font-size: 13px; line-height: 1.7; }
.trace-facts dt { color: #87907e; }
.trace-facts dd { margin: 0; overflow-wrap: anywhere; white-space: pre-wrap; }
.trace-profile-note { color: #819075; font-size: 11px; margin: 16px 0 0; line-height: 1.8; }
.trace-legacy-readonly { margin-top: 24px; padding: 16px; border: 1px solid #e5e9df; border-radius: 6px; color: #7a8576; font-size: 12px; }
.trace-legacy-readonly summary { cursor: pointer; color: #526d46; }
.trace-legacy-readonly p { line-height: 1.8; }
.trace-production { margin-top: 30px; }
.trace-production h3, .trace-photo-section h3 { font-size: 16px; font-weight: 500; color: var(--trace-green); margin: 0 0 16px; }
.trace-production p { margin: 0; font-size: 14px; line-height: 2; white-space: pre-wrap; overflow-wrap: anywhere; }
.trace-photo-section { margin-top: 30px; }
.trace-photo-section h3 span { color: #8b967e; font-size: 11px; margin-left: 8px; }
.trace-photo-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 22px; }
.trace-photo-grid figure { margin: 0; min-width: 0; }
.trace-photo-grid .el-image { width: 100%; aspect-ratio: 4 / 3; display: block; border-radius: 8px; background: #f0f3ea; cursor: zoom-in; }
.trace-photo-grid figcaption { margin-top: 10px; font-size: 12px; color: #7c8774; line-height: 1.8; overflow-wrap: anywhere; white-space: pre-wrap; }
.trace-image-error, .trace-empty { display: flex; align-items: center; justify-content: center; flex-direction: column; color: #8b967e; }
.trace-image-error { height: 100%; gap: 10px; font-size: 12px; }
.trace-image-error :deep(svg), .trace-empty :deep(svg) { width: 28px; height: 28px; }
.trace-disclaimer { margin: 24px 0 0; font-size: 11px; color: #8b967e; line-height: 1.9; }
.trace-empty { padding: 32px 12px; text-align: center; }
.trace-empty h3 { color: var(--trace-green); font-size: 18px; font-weight: 500; margin: 15px 0 4px; }
.trace-empty p, .trace-empty span { font-size: 12px; line-height: 1.9; }
.trace-view--compact { margin: 28px 0; padding: 24px 28px; border: 1px solid #e1e7d9; border-radius: 12px; background: #f7f9f2; }
.trace-view--compact .trace-heading { margin-bottom: 12px; }
.trace-view--compact .trace-heading h2 { font-size: 18px; }
.trace-view--compact .trace-facts { grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 18px; }
.trace-view--compact .trace-facts > div { display: block; border: 0; padding: 6px 0; }
.trace-view--compact .trace-facts dd { margin-top: 5px; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
.trace-details-link { display: block; margin: 14px 0 0 auto; padding: 4px 0; border: 0; background: none; color: var(--trace-green); font: inherit; font-size: 12px; cursor: pointer; }
.trace-details-link:focus-visible { outline: 2px solid var(--trace-green); outline-offset: 4px; }
@media (max-width: 720px) {
  .trace-facts { grid-template-columns: 1fr; }
  .trace-view--compact { padding: 20px; }
  .trace-view--compact .trace-facts { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px 18px; }
  .trace-heading { align-items: flex-start; flex-wrap: wrap; }
  .trace-source { font-size: 10px; }
}
@media (max-width: 420px) { .trace-photo-grid { grid-template-columns: 1fr; } .trace-facts > div { grid-template-columns: 90px minmax(0, 1fr); } }
</style>
