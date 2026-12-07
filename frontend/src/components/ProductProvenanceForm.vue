<!--
  商品编辑中的溯源分组。商品产地继续使用外层 origin，本分组只补充更细的生产信息。
  本地 File 仅暂存，提交时才上传；已成功的图片立即加入 photos，网络失败重试不会重复上传。
  图片说明随各自 URL/File 保存，删除某张图片不会把其说明错配给下一张。
-->
<script setup>
import { computed, reactive, ref, watch } from 'vue';
import FarmerApplicationImage from './FarmerApplicationImage.vue';
import { farmerApi } from '../api/farmer.js';
import { growingMethods, profileFor, activeDetailFields, detailFieldError, plantingFacts } from '../utils/product-provenance.js';

const props = defineProps({
  modelValue: { type: Object, required: true },
  category: { type: String, default: '' },
  disabled: Boolean,
  uploadImage: { type: Function, default: farmerApi.uploadProductImage }
});
const emit = defineEmits(['update:modelValue', 'checking']);
const profile = computed(() => profileFor(props.category));
const detailFields = computed(() => activeDetailFields(profile.value, props.modelValue.details));
const legacyFacts = computed(() => props.modelValue.legacyPlanting ? plantingFacts(props.modelValue.legacyPlanting) : []);
function fieldRules(field) {
  return [{ validator: (rule, value, done) => {
    const message = detailFieldError(profile.value, props.modelValue.details, field);
    done(message ? new Error(message) : undefined);
  }, trigger: ['change', 'blur'] }];
}
// 每种分类保留独立的临时草稿，切回原分类可恢复；不会把“禽蛋”选项带到“茶蜜”表单。
const categoryDrafts = new Map();
watch(() => profile.value.id, (next, previous) => {
  if (previous) categoryDrafts.set(previous, { ...props.modelValue.details });
  props.modelValue.details = { ...(categoryDrafts.get(next) || {}) };
});
const files = ref([]);
const fileCaptions = reactive(new Map());
const photoUrls = computed({
  get: () => props.modelValue.photos.map(photo => photo.url),
  set: urls => emit('update:modelValue', { ...props.modelValue, photos: urls.map(url => ({
    url, caption: props.modelValue.photos.find(photo => photo.url === url)?.caption || ''
  })) })
});
watch(files, next => { for (const file of fileCaptions.keys()) if (!next.includes(file)) fileCaptions.delete(file); });
watch(() => props.modelValue.growingMethod, method => {
  if (method === 'GREENHOUSE') props.modelValue.greenhouse = true;
});

/** 父页面在上传前后校验账号及编辑版本，切换身份后禁止继续保存。 */
async function uploadPending(assertOwner, showProgress) {
  while (files.value.length) {
    assertOwner();
    const file = files.value[0];
    showProgress('正在上传溯源实拍图（' + (props.modelValue.photos.length + 1) + '）…');
    const result = await props.uploadImage(file);
    assertOwner();
    props.modelValue.photos.push({ url: result.url, caption: fileCaptions.get(file) || '' });
    files.value = files.value.slice(1);
  }
}
defineExpose({ uploadPending });
</script>

<template>
  <div class="trace-form">
    <div class="trace-profile-title" :data-profile="profile.id"><strong>{{ profile.title }}</strong><span>{{ category || '请先选择商品分类' }}</span></div>
    <p class="trace-form-tip">商品产地沿用上方填写的“产地”。请如实补充生产信息；不适用或不确定的选项可留空。</p>
    <div class="farmer-form-grid">
      <el-form-item label="产地村镇" prop="provenance.villageTown"><el-input v-model="modelValue.villageTown" maxlength="80" placeholder="例如：青禾镇丰收村" /></el-form-item>
      <el-form-item :label="profile.baseLabel" prop="provenance.baseName"><el-input v-model="modelValue.baseName" maxlength="80" placeholder="例如：青禾家庭农场" /></el-form-item>
    </div>
    <!-- 只有蔬菜、水果、粮油显示通用种植字段。切换分类不销毁整张表单，实拍图草稿保留。 -->
    <template v-if="profile.planting">
    <el-form-item label="种植方式"><el-select v-model="modelValue.growingMethod" clearable placeholder="请选择；养殖等可选择不适用"><el-option v-for="item in growingMethods" :key="item.value" :label="item.label" :value="item.value" /></el-select></el-form-item>
    <div class="farmer-form-grid">
      <el-form-item label="是否使用农家肥"><el-select :model-value="modelValue.farmyardManure == null ? 'UNKNOWN' : modelValue.farmyardManure" @update:model-value="value => modelValue.farmyardManure = value === 'UNKNOWN' ? null : value"><el-option label="未说明 / 不适用" value="UNKNOWN" /><el-option label="是，使用农家肥" :value="true" /><el-option label="否，未使用农家肥" :value="false" /></el-select></el-form-item>
      <el-form-item label="是否使用大棚"><el-select :model-value="modelValue.greenhouse == null ? 'UNKNOWN' : modelValue.greenhouse" @update:model-value="value => modelValue.greenhouse = value === 'UNKNOWN' ? null : value"><el-option label="未说明 / 不适用" value="UNKNOWN" /><el-option label="是，使用大棚" :value="true" /><el-option label="否，未使用大棚" :value="false" /></el-select></el-form-item>
    </div>
    <el-form-item label="施肥方式补充"><el-input v-model="modelValue.fertilizerNotes" maxlength="200" placeholder="可说明肥料种类、使用方式；不适用可留空" /></el-form-item>
    <div class="farmer-form-grid">
      <el-form-item label="播种时间（选填）"><el-date-picker v-model="modelValue.sowingDate" type="date" value-format="YYYY-MM-DD" placeholder="选择播种日期" /></el-form-item>
      <el-form-item label="预计上市时间（选填）" prop="provenance.expectedMarketDate"><el-date-picker v-model="modelValue.expectedMarketDate" type="date" value-format="YYYY-MM-DD" placeholder="选择预计上市日期" /></el-form-item>
    </div>
    <el-form-item label="采摘周期 / 收获说明"><el-input v-model="modelValue.harvestCycle" maxlength="120" placeholder="例如：成熟后 1—2 天内采摘；养殖产品可填写出栏说明" /></el-form-item>
    </template>
    <div class="trace-category-fields">
      <el-form-item
        v-for="field in detailFields"
        :key="profile.id + '-' + field.key"
        :label="field.label"
        :prop="'provenance.details.' + field.key"
        :rules="fieldRules(field)"
        :required="Boolean(field.required)"
        :data-field="field.key"
      >
        <el-select v-if="field.type === 'select'" v-model="modelValue.details[field.key]" clearable :placeholder="'请选择' + field.label">
          <el-option v-for="option in field.options" :key="option.value" :label="option.label" :value="option.value" />
        </el-select>
        <el-date-picker v-else-if="field.type === 'date'" v-model="modelValue.details[field.key]" type="date" value-format="YYYY-MM-DD" :placeholder="'选择' + field.label" />
        <el-input v-else v-model="modelValue.details[field.key]" :type="field.max > 200 ? 'textarea' : 'text'" :rows="3" :maxlength="field.max" :placeholder="field.placeholder || '选填，请如实填写'" :show-word-limit="field.max > 200" />
      </el-form-item>
    </div>
    <p v-if="!profile.id" class="trace-form-tip">请先在上方选择商品分类，再填写对应的生产资料。</p>
    <p class="trace-form-tip">切换分类或产品类型后，仅保存当前类型适用的专属字段；通用说明和实拍图继续保留。</p>
    <details v-if="legacyFacts.length" class="trace-legacy">
      <summary>旧版通用表单资料（已保留）</summary>
      <p>这些是旧版表单填写的内容，保留原字段含义，未自动转换为养殖或加工事实。</p>
      <dl><div v-for="fact in legacyFacts" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div></dl>
      <el-button size="small" plain @click="modelValue.legacyPlanting = null">移除旧版资料</el-button>
    </details>
    <el-form-item label="生产过程说明"><el-input v-model="modelValue.productionDescription" type="textarea" :rows="4" maxlength="2000" show-word-limit placeholder="介绍种植、养殖、日常管护、采收等实际过程，不填写未经证实的功效或认证。" /></el-form-item>
    <el-form-item :label="profile.photoLabel + '（选填）'">
      <FarmerApplicationImage v-model="photoUrls" v-model:files="files" label="溯源实拍图" :max="8" :allow-links="false" :disabled="disabled" @checking="emit('checking', $event)" />
      <p class="trace-form-tip">最多 8 张 JPG / PNG，每张不超过 5MB。与商品轮播图独立保存，请勿上传身份证等私人资料。</p>
    </el-form-item>
    <div v-if="modelValue.photos.length || files.length" class="trace-photo-captions">
      <p>图片说明（选填，按上方图片顺序）</p>
      <el-input v-for="(photo, index) in modelValue.photos" :key="photo.url" v-model="photo.caption" maxlength="120" :aria-label="'实拍图 ' + (index + 1) + ' 说明'" :placeholder="'实拍图 ' + (index + 1) + '：例如，采摘当天的果园'" />
      <el-input v-for="(file, index) in files" :key="file.name + file.lastModified + index" :model-value="fileCaptions.get(file) || ''" @update:model-value="value => fileCaptions.set(file, value)" maxlength="120" :aria-label="'待上传图 ' + (index + 1) + ' 说明'" :placeholder="'待上传图 ' + (index + 1) + '：' + file.name" />
    </div>
  </div>
</template>

<style scoped>
.trace-profile-title { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin: 0 0 16px; padding: 12px 14px; background: #f1f5ec; border-radius: 6px; }
.trace-profile-title strong { color: #315e40; font-size: 13px; font-weight: 500; }
.trace-profile-title span { color: #7a8576; font-size: 11px; }
.trace-legacy { margin-bottom: 22px; padding: 14px; background: #f8f8f3; border: 1px solid #e4e9de; border-radius: 6px; color: #7a8576; font-size: 12px; line-height: 1.8; }
.trace-legacy summary { cursor: pointer; color: #526d46; }
.trace-legacy dl > div { display: grid; grid-template-columns: 100px minmax(0, 1fr); gap: 10px; margin-bottom: 8px; }
.trace-legacy dd { margin: 0; overflow-wrap: anywhere; }
.trace-form-tip { margin: 0 0 18px; color: #7a8576; font-size: 12px; line-height: 1.8; }
.trace-form :deep(.el-date-editor.el-input) { width: 100%; }
.trace-form :deep(.el-form-item__content) { min-width: 0; }
.trace-form :deep(.farmer-image-field) { width: 100%; }
.trace-photo-captions { display: grid; gap: 10px; margin-bottom: 22px; }
.trace-photo-captions p { margin: 0; color: #6f825f; font-size: 12px; }
</style>
