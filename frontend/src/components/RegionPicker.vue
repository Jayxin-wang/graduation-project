<!--
省市两步选择器：省份与城市选项来自本地 JSON，通过 v-model 向父表单提交文本。
只有完成选市才提交完整值；关闭未完成的浮层不修改父表单。
这里选择的是个人所在地区；实际收货地址由 AccountAddresses 单独管理。
-->
<script setup>
import { computed, ref, useId, watch } from 'vue';
import regions from '../data/china-regions.json';

const props = defineProps({ modelValue: { type: String, default: '' } });
const emit = defineEmits(['update:modelValue']);
const open = ref(false);
// stage 控制当前显示省份还是城市；province/city 是本次选择的临时值。
const stage = ref('province');
const province = ref('');
const city = ref('');
const panelId = useId();
const cities = computed(() => regions.find(item => item.name === province.value)?.cities || []);

watch(open, visible => {
  if (!visible) return;
  // 兼容此前“安徽省 · 宣城市”这样的已保存文本。
  const [savedProvince = '', savedCity = ''] = props.modelValue.split(/\s*[·/]\s*/);
  province.value = regions.some(item => item.name === savedProvince) ? savedProvince : '';
  city.value = savedCity;
  stage.value = province.value ? 'city' : 'province';
});

/** 先选省份；更换省份时清空临时城市，避免省市不匹配。 */
function chooseProvince(name) {
  if (province.value !== name) city.value = '';
  province.value = name;
  stage.value = 'city';
}
/** 选市完成才通知父组件，并关闭浮层。 */
function chooseCity(name) {
  // 只有选完整个省市路径才提交，切换省份或关闭浮层不会误改已保存值。
  emit('update:modelValue', province.value + ' · ' + name);
  open.value = false;
}
/** 清空父表单中的所在地区，并重置当前选择步骤。 */
function clear() {
  emit('update:modelValue', '');
  province.value = '';
  city.value = '';
  open.value = false;
}
</script>

<template>
  <el-popover v-model:visible="open" trigger="click" placement="bottom-start" :width="450"
    popper-class="region-picker-popper" :show-arrow="false" :teleported="true">
    <template #reference>
      <div class="region-picker-control">
        <button type="button" class="region-picker-trigger" aria-label="所在地区，选择中国省市"
          :aria-expanded="open" :aria-controls="panelId" aria-haspopup="dialog" @keydown.esc.stop="open = false">
          <span :class="{ 'is-placeholder': !modelValue }">{{ modelValue || '请选择省份 / 城市（选填）' }}</span>
          <svg class="region-picker-chevron" viewBox="0 0 20 20" fill="none" aria-hidden="true"><path d="m6 8 4 4 4-4" stroke="currentColor" stroke-width="1.5" stroke-linecap="round" /></svg>
        </button>
        <button v-if="modelValue" type="button" class="region-picker-clear" aria-label="清空所在地区" @click.stop="clear">×</button>
      </div>
    </template>
    <section :id="panelId" class="region-picker-panel" role="dialog" aria-label="选择所在省市" @keydown.esc.stop="open = false">
      <div class="region-picker-heading"><strong>选择所在地区</strong><button type="button" aria-label="关闭地区选择" @click="open = false">×</button></div>
      <div class="region-picker-tabs" role="tablist" aria-label="地区选择步骤">
        <button type="button" role="tab" :aria-selected="stage === 'province'" :class="{ 'is-active': stage === 'province' }" @click="stage = 'province'">{{ province || '省份' }}</button>
        <span aria-hidden="true">/</span>
        <button type="button" role="tab" :aria-selected="stage === 'city'" :disabled="!province" :class="{ 'is-active': stage === 'city' }" @click="stage = 'city'">{{ city || '城市' }}</button>
      </div>
      <p class="region-picker-hint">{{ stage === 'province' ? '请选择省份、自治区或直辖市' : '请选择城市或同级地区' }}</p>
      <div v-if="stage === 'province'" class="region-picker-tags region-provinces" aria-label="省份标签">
        <button v-for="item in regions" :key="item.name" type="button" :class="{ 'is-selected': province === item.name }"
          :aria-pressed="province === item.name" @click="chooseProvince(item.name)">{{ item.name }}</button>
      </div>
      <div v-else class="region-picker-tags region-cities" aria-label="城市标签">
        <button v-for="name in cities" :key="name" type="button" :class="{ 'is-selected': city === name }"
          :aria-pressed="city === name" @click="chooseCity(name)">{{ name }}</button>
      </div>
      <p class="region-picker-note">仅选择省市，不用于收货地址。</p>
    </section>
  </el-popover>
</template>

<style scoped>
.region-picker-control { position: relative; width: 100%; }
.region-picker-trigger { display: flex; align-items: center; justify-content: space-between; gap: 12px; width: 100%; min-height: 40px; padding: 10px 12px; border: 1px solid #dfe5d7; border-radius: 5px; color: #4b5d43; background: #fff; font-size: 12px; line-height: 1.6; text-align: left; cursor: pointer; }
.region-picker-trigger > span { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.region-picker-trigger:hover, .region-picker-trigger[aria-expanded="true"] { border-color: #8da27d; }
.region-picker-trigger:focus-visible { outline: 2px solid #a9bb99; outline-offset: 2px; }
.region-picker-trigger .is-placeholder { color: #a8b0a1; }
.region-picker-chevron { flex-shrink: 0; width: 18px; height: 18px; color: #8e9c83; }
.region-picker-clear { position: absolute; top: 50%; right: 33px; transform: translateY(-50%); width: 20px; height: 22px; padding: 0; border: 0; border-radius: 50%; color: #9ca892; background: white; font-size: 17px; cursor: pointer; }
.region-picker-control:has(.region-picker-clear) .region-picker-trigger { padding-right: 60px; }
.region-picker-control:has(.region-picker-clear) .region-picker-chevron { position: absolute; right: 11px; }
</style>
<style>
/* 浮层放在 body 下，避免被资料编辑弹窗的滚动区域截断。 */
.region-picker-popper.el-popover.el-popper { max-width: calc(100vw - 42px); padding: 17px; border-color: #dfe7d5; border-radius: 10px; background: #fffefa; box-shadow: 0 10px 32px #203e251c; }
.region-picker-panel { color: #526347; }
.region-picker-heading { display: flex; align-items: center; justify-content: space-between; padding-bottom: 14px; }
.region-picker-heading strong { color: #415a3a; font-size: 13px; font-weight: 500; }
.region-picker-heading > button { width: 24px; height: 24px; padding: 0; border: 0; background: transparent; color: #9ba68f; font-size: 19px; cursor: pointer; }
.region-picker-tabs { display: flex; align-items: center; gap: 15px; border-bottom: 1px solid #e9eddf; }
.region-picker-tabs > button { max-width: 47%; min-height: 36px; padding: 0 0 8px; border: 0; border-bottom: 2px solid transparent; color: #96a087; background: transparent; font-size: 12px; cursor: pointer; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.region-picker-tabs > button.is-active { border-bottom-color: #547b49; color: #315e40; }
.region-picker-tabs > button:disabled { cursor: default; opacity: .65; }
.region-picker-tabs > span { padding-bottom: 8px; color: #c8d0bf; }
.region-picker-hint { margin: 14px 0 10px; color: #9aa58e; font-size: 10px; }
.region-picker-tags { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); align-content: start; gap: 8px; max-height: 230px; overflow-y: auto; padding: 2px 3px 5px 1px; }
.region-picker-tags > button { min-height: 34px; padding: 6px; border: 1px solid #e7ecde; border-radius: 5px; color: #78856a; background: #fafbf6; font-size: 11px; line-height: 1.5; cursor: pointer; overflow-wrap: anywhere; }
.region-picker-tags > button:hover, .region-picker-tags > button.is-selected { border-color: #bccfaa; color: #3f6638; background: #eef4e5; }
.region-picker-tags > button:focus-visible { outline: 2px solid #a3ba8f; outline-offset: 1px; }
.region-picker-note { margin: 12px 0 0; padding-top: 10px; border-top: 1px solid #edf0e7; color: #a2ab97; font-size: 10px; }
@media (max-width: 420px) { .region-picker-tags { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
</style>
