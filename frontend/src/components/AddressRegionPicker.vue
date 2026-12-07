<!--
收货地区三级联动：一个输入入口内依次选省、市、区县，完整选择后才提交给父表单。
组件内部保存临时选择，关闭未完成的浮层不会清空原地址；旧区县或未收录区县支持手动填写。
province/city/district 最终仍以三个名称返回，数据库字段与既有地址接口保持一致。
-->
<script setup>
import { computed, reactive, ref, useId, watch } from 'vue';
import provinces from '../data/china-regions.json';
import districtRegions from '../data/china-address-regions.json';

const props = defineProps({ modelValue: { type: Array, default: () => [] }, disabled: Boolean });
const emit = defineEmits(['update:modelValue', 'change']);
const open = ref(false);
const stage = ref('province');
const draft = reactive({ province: '', city: '', district: '' });
const manualDistrict = ref(false);
const panelId = useId();
const selectedLabel = computed(() => props.modelValue.filter(Boolean).join(' / '));
const complete = computed(() => !!draft.province && !!draft.city && !!draft.district.trim());
// 加入当前已保存的名称，兼容旧地址、调整过名称的地区及未收录地区，不擅自改写原数据。
const provinceNames = computed(() => [...new Set([...provinces.map(item => item.name), props.modelValue[0]].filter(Boolean))]);
const cityNames = computed(() => {
  const names = provinces.find(item => item.name === draft.province)?.cities || [];
  const savedCity = draft.province === props.modelValue[0] ? props.modelValue[1] : '';
  return [...new Set([...names, savedCity].filter(Boolean))];
});
const districtNames = computed(() => {
  const names = districtRegions.find(item => item.name === draft.province)?.cities.find(item => item.name === draft.city)?.districts || [];
  const savedDistrict = draft.province === props.modelValue[0] && draft.city === props.modelValue[1] ? props.modelValue[2] : '';
  return [...new Set([...names, savedDistrict].filter(Boolean))];
});
watch(open, visible => {
  if (!visible) return;
  const [province = '', city = '', district = ''] = props.modelValue;
  Object.assign(draft, { province, city, district });
  stage.value = !province ? 'province' : !city ? 'city' : 'district';
  manualDistrict.value = false;
});
watch(() => props.disabled, disabled => { if (disabled) open.value = false; });
function chooseProvince(name) {
  if (draft.province !== name) { draft.city = ''; draft.district = ''; }
  draft.province = name;
  manualDistrict.value = false;
  stage.value = 'city';
}
function chooseCity(name) {
  if (draft.city !== name) draft.district = '';
  draft.city = name;
  manualDistrict.value = false;
  stage.value = 'district';
}
function chooseDistrict(name) { draft.district = name; confirm(); }
/** 只有完整路径才提交，避免仅点了省份就破坏已经保存的省市区对应关系。 */
function confirm() {
  if (props.disabled || !complete.value) return;
  const value = [draft.province, draft.city, draft.district.trim()];
  emit('update:modelValue', value);
  emit('change', value);
  open.value = false;
}
function clear() {
  if (props.disabled) return;
  emit('update:modelValue', []);
  emit('change', []);
  open.value = false;
}
</script>

<template>
  <el-popover v-model:visible="open" trigger="click" placement="bottom-start" :width="500"
    :disabled="disabled" :show-arrow="false" :teleported="true" popper-class="address-region-popper">
    <template #reference>
      <div class="address-region-control" :class="{ 'is-disabled': disabled }">
        <button type="button" class="address-region-trigger" :disabled="disabled" aria-label="选择收货省市区"
          aria-haspopup="dialog" :aria-expanded="open" :aria-controls="panelId" @keydown.esc.stop="open = false">
          <span :class="{ 'is-placeholder': !selectedLabel }">{{ selectedLabel || '请选择省 / 市 / 区县' }}</span>
          <svg viewBox="0 0 20 20" fill="none" aria-hidden="true"><path d="m6 8 4 4 4-4" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" /></svg>
        </button>
        <button v-if="selectedLabel && !disabled" type="button" class="address-region-clear" aria-label="清空收货地区" @click.stop="clear">×</button>
      </div>
    </template>
    <section :id="panelId" class="address-region-panel" role="dialog" aria-label="选择收货地区" @keydown.esc.stop="open = false">
      <div class="address-region-heading"><strong>选择收货地区</strong><button type="button" aria-label="关闭地区选择" @click="open = false">×</button></div>
      <div class="address-region-tabs" role="tablist" aria-label="省市区选择步骤">
        <button type="button" role="tab" :aria-selected="stage === 'province'" :class="{ 'is-active': stage === 'province' }" @click="stage = 'province'">{{ draft.province || '选择省份' }}</button>
        <span aria-hidden="true">/</span>
        <button type="button" role="tab" :aria-selected="stage === 'city'" :disabled="!draft.province" :class="{ 'is-active': stage === 'city' }" @click="stage = 'city'">{{ draft.city || '选择城市' }}</button>
        <span aria-hidden="true">/</span>
        <button type="button" role="tab" :aria-selected="stage === 'district'" :disabled="!draft.city" :class="{ 'is-active': stage === 'district' }" @click="stage = 'district'">{{ draft.district || '选择区县' }}</button>
      </div>
      <p class="address-region-hint">{{ stage === 'province' ? '请选择省份、自治区或直辖市' : stage === 'city' ? '请选择城市或同级地区' : '请选择区县，完成后自动填入地址' }}</p>
      <div v-if="stage === 'province'" class="address-region-options address-region-provinces" aria-label="收货省份">
        <button v-for="name in provinceNames" :key="name" type="button" :class="{ 'is-selected': draft.province === name }" :aria-pressed="draft.province === name" @click="chooseProvince(name)">{{ name }}</button>
      </div>
      <div v-else-if="stage === 'city'" class="address-region-options address-region-cities" aria-label="收货城市">
        <button v-for="name in cityNames" :key="name" type="button" :class="{ 'is-selected': draft.city === name }" :aria-pressed="draft.city === name" @click="chooseCity(name)">{{ name }}</button>
      </div>
      <template v-else>
        <div v-if="districtNames.length" class="address-region-options address-region-districts" aria-label="收货区县">
          <button v-for="name in districtNames" :key="name" type="button" :class="{ 'is-selected': draft.district === name }" :aria-pressed="draft.district === name" @click="chooseDistrict(name)">{{ name }}</button>
        </div>
        <div v-if="manualDistrict || !districtNames.length" class="address-region-manual">
          <label :for="panelId + '-district'">填写区 / 县名称</label>
          <el-input :id="panelId + '-district'" v-model="draft.district" placeholder="请输入实际区县名称" maxlength="40" autocomplete="shipping address-level3" @keydown.enter.prevent="confirm" />
          <el-button type="primary" :disabled="!complete" @click="confirm">确认地区</el-button>
        </div>
        <button v-else type="button" class="address-region-manual-link" @click="manualDistrict = true">没有找到区县？手动填写</button>
      </template>
    </section>
  </el-popover>
</template>

<style scoped>
.address-region-control { position: relative; width: 100%; }
.address-region-trigger { display: flex; align-items: center; justify-content: space-between; gap: 12px; width: 100%; min-height: 40px; padding: 9px 12px; border: 1px solid #dce5d1; border-radius: 4px; color: #506148; background: #fffef9; font: inherit; font-size: 14px; line-height: 1.6; text-align: left; cursor: pointer; }
.address-region-trigger > span { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.address-region-trigger .is-placeholder { color: #a8abb2; }
.address-region-trigger > svg { flex-shrink: 0; width: 17px; height: 17px; color: #a2a9a0; }
.address-region-trigger:hover, .address-region-trigger[aria-expanded="true"] { border-color: #688a5e; }
.address-region-trigger:focus-visible { outline: 2px solid #a6bb94; outline-offset: 2px; }
.address-region-control:has(.address-region-clear) .address-region-trigger { padding-right: 58px; }
.address-region-control:has(.address-region-clear) .address-region-trigger > svg { position: absolute; right: 11px; }
.address-region-clear { position: absolute; right: 33px; top: 50%; transform: translateY(-50%); width: 20px; height: 22px; padding: 0; border: 0; color: #9ba78e; background: #fffef9; font-size: 18px; cursor: pointer; }
.address-region-trigger:disabled { color: #a7afa1; background: #f5f7f2; cursor: not-allowed; }
/* 跟随父级 Element Plus 表单项的校验状态，错误仍显示在这一个地区字段下。 */
:global(.address-editor-form .el-form-item.is-error) .address-region-trigger { border-color: #f56c6c; }
</style>

<style>
.address-region-popper.el-popover.el-popper { max-width: calc(100vw - 42px); padding: 17px; border-color: #dfe7d5; border-radius: 10px; background: #fffefa; box-shadow: 0 10px 32px #203e251c; --el-color-primary: #356246; }
.address-region-panel { color: #526347; }
.address-region-heading { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding-bottom: 12px; }
.address-region-heading strong { color: #415a3a; font-size: 13px; font-weight: 500; }
.address-region-heading > button { width: 24px; height: 24px; padding: 0; border: 0; background: transparent; color: #9ba68f; font-size: 19px; cursor: pointer; }
.address-region-tabs { display: flex; align-items: center; gap: 11px; border-bottom: 1px solid #e9eddf; }
.address-region-tabs > button { flex: 1; min-width: 0; min-height: 36px; padding: 0 0 9px; border: 0; border-bottom: 2px solid transparent; background: transparent; color: #8f9c81; font: inherit; font-size: 12px; text-align: center; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; cursor: pointer; }
.address-region-tabs > button.is-active { color: #315e40; border-bottom-color: #547b49; }
.address-region-tabs > button:disabled { opacity: .6; cursor: default; }
.address-region-tabs > span { padding-bottom: 9px; color: #c5cebc; }
.address-region-hint { margin: 14px 0 10px; color: #9aa58e; font-size: 11px; }
.address-region-options { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; align-content: start; max-height: min(230px, 32dvh); overflow-y: auto; padding: 2px 3px 4px 1px; }
.address-region-options > button { min-height: 34px; padding: 6px; border: 1px solid #e7ecde; border-radius: 5px; color: #78856a; background: #fafbf6; font: inherit; font-size: 11px; line-height: 1.5; overflow-wrap: anywhere; cursor: pointer; }
.address-region-options > button:hover, .address-region-options > button.is-selected { border-color: #bccfaa; color: #3f6638; background: #eef4e5; }
.address-region-options > button:focus-visible { outline: 2px solid #a3ba8f; outline-offset: 1px; }
.address-region-manual-link { margin-top: 13px; padding: 0; border: 0; color: #7b906b; background: none; font: inherit; font-size: 11px; cursor: pointer; }
.address-region-manual { display: flex; flex-wrap: wrap; align-items: center; gap: 9px; margin-top: 14px; }
.address-region-manual > label { width: 100%; color: #8a977d; font-size: 11px; }
.address-region-manual .el-input { flex: 1; min-width: 130px; }
@media (max-width: 420px) { .address-region-options { grid-template-columns: repeat(3, minmax(0, 1fr)); } .address-region-tabs { gap: 6px; } }
</style>
