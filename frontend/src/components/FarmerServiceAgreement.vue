<!-- 农户入驻协议阅读弹窗：关闭后回到申请表，不代替用户勾选同意。 -->
<script setup>
import { ref } from 'vue';
import { farmerServiceAgreement } from '../data/farmer-service-agreement.js';

defineProps({ modelValue: { type: Boolean, default: false } });
const emit = defineEmits(['update:modelValue']);
const contentRef = ref();
function close() { emit('update:modelValue', false); }
// 每次打开从第一条开始阅读；协议窗口的滚动不影响下层申请表。
function resetScroll() { if (contentRef.value) contentRef.value.scrollTop = 0; }
</script>

<template>
  <el-dialog :model-value="modelValue" :title="'《' + farmerServiceAgreement.title + '》'"
    width="760px" top="5vh" class="farmer-service-agreement-dialog" append-to-body destroy-on-close
    :style="{ maxWidth: 'calc(100vw - 32px)' }" :close-on-click-modal="false"
    @update:model-value="emit('update:modelValue', $event)" @opened="resetScroll">
    <article ref="contentRef" class="farmer-service-agreement-content" tabindex="0" aria-label="农户入驻服务协议正文">
      <p class="farmer-service-agreement-intro">申请入驻前，请仔细阅读并充分理解以下条款。</p>
      <section v-for="section in farmerServiceAgreement.sections" :key="section.title">
        <h3>{{ section.title }}</h3>
        <p v-for="item in section.items" :key="item.slice(0, 3)">{{ item }}</p>
      </section>
    </article>
    <template #footer><el-button type="primary" @click="close">返回申请表</el-button></template>
  </el-dialog>
</template>

<style>
/* 独立类名仅作用于协议弹窗，保持原申请表、登录弹窗的样式。 */
.farmer-service-agreement-dialog.el-dialog {
  display: flex; flex-direction: column; max-height: 90dvh; margin: 5vh auto;
  border: 1px solid #dfe6d7; border-radius: 10px;
  --el-color-primary: #315e40; --el-color-primary-light-3: #6b8d72;
  --el-color-primary-light-5: #9fb5a0; --el-color-primary-dark-2: #244833;
}
.farmer-service-agreement-dialog .el-dialog__header { margin-right: 24px; }
.farmer-service-agreement-dialog .el-dialog__title { color: #315e40; font-size: 18px; line-height: 1.6; }
.farmer-service-agreement-dialog .el-dialog__body { display: flex; min-height: 0; overflow: hidden; }
.farmer-service-agreement-content { width: 100%; min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding: 0 12px 4px 0; color: #56664f; font-size: 13px; line-height: 1.9; overflow-wrap: anywhere; }
.farmer-service-agreement-content:focus-visible { outline: 2px solid #9fb5a0; outline-offset: -2px; }
.farmer-service-agreement-content .farmer-service-agreement-intro { margin: 0 0 20px; color: #87967b; }
.farmer-service-agreement-content h3 { margin: 23px 0 10px; color: #315e40; font-size: 15px; font-weight: 600; }
.farmer-service-agreement-content section:first-of-type h3 { margin-top: 0; }
.farmer-service-agreement-content section p { margin: 0 0 10px; }
.farmer-service-agreement-dialog .el-dialog__footer { padding-top: 16px; border-top: 1px solid #edf0e7; }
@media (max-width: 600px) {
  .farmer-service-agreement-dialog .el-dialog__title { font-size: 16px; }
  .farmer-service-agreement-content { font-size: 12px; }
}
</style>

