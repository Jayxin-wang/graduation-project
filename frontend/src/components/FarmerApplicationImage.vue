<!--
  农户入驻申请 / 商品编辑共用的多图片选择器。

  modelValue 保存已经存在的图片地址，files 保存尚未上传的浏览器 File；
  父表单在最终提交时逐张上传 files，再把后端返回的地址追加到 modelValue。
  这样可以一次选择多张图片，也可以单独删除某一张，不会影响其他图片。
-->
<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';

const props = defineProps({
  modelValue: { type: [Array, String], default: () => [] },
  files: { type: Array, default: () => [] },
  label: { type: String, default: '图片' },
  disabled: Boolean,
  max: { type: Number, default: 8 },
  // 入驻申请保留原有链接入口；商品编辑只允许选择文件，并提示第一张为封面。
  allowLinks: { type: Boolean, default: true },
  showCover: Boolean
});
const emit = defineEmits(['update:modelValue', 'update:files', 'change', 'checking']);
const fileInput = ref();
const linkInput = ref('');
const checking = ref(false);
const localPreviews = ref([]);
let selectionVersion = 0;

const savedUrls = computed(() => {
  const values = Array.isArray(props.modelValue) ? props.modelValue : [props.modelValue];
  return values.map(value => String(value || '').trim()).filter(Boolean);
});
const total = computed(() => savedUrls.value.length + props.files.length);
const items = computed(() => [
  ...savedUrls.value.map((url, index) => ({ kind: 'url', index, url, key: `url-${index}` })),
  ...props.files.map((file, index) => ({ kind: 'file', index, file, url: localPreviews.value[index] || '', key: `file-${index}` }))
]);

function revokePreviews() {
  localPreviews.value.forEach(url => { if (url) URL.revokeObjectURL(url); });
  localPreviews.value = [];
}
function rebuildPreviews(files) {
  revokePreviews();
  localPreviews.value = files.map(file => URL.createObjectURL(file));
}
watch(() => props.files, rebuildPreviews, { immediate: true, deep: true });

function emitChange() { emit('change'); }
function setSavedUrls(values) {
  emit('update:modelValue', [...new Set(values.map(value => String(value || '').trim()).filter(Boolean))]);
  emitChange();
}
function setFiles(values) {
  emit('update:files', values);
  emitChange();
}

function checkFile(file) {
  if (!['image/jpeg', 'image/png'].includes(file.type)) return Promise.reject(new Error('请选择 JPG 或 PNG 格式的图片'));
  if (!file.size || file.size > 5 * 1024 * 1024) return Promise.reject(new Error('图片不能为空且不能超过 5MB'));
  const temporaryUrl = URL.createObjectURL(file);
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => {
      URL.revokeObjectURL(temporaryUrl);
      if (!image.naturalWidth || !image.naturalHeight) return reject(new Error('这张图片无法打开，请重新选择'));
      if (image.naturalWidth * image.naturalHeight > 24000000) return reject(new Error('图片尺寸过大，请选择不超过 2400 万像素的图片'));
      resolve();
    };
    image.onerror = () => { URL.revokeObjectURL(temporaryUrl); reject(new Error('这张图片无法打开，请重新选择')); };
    image.src = temporaryUrl;
  });
}

async function chooseFiles(event) {
  const selected = Array.from(event.target.files || []);
  event.target.value = '';
  if (!selected.length || props.disabled) return;
  if (total.value >= props.max) {
    ElMessage.warning(`最多上传 ${props.max} 张${props.label}`);
    return;
  }
  const version = ++selectionVersion;
  checking.value = true;
  emit('checking', true);
  if (selected.length > props.max - total.value) ElMessage.warning(`最多 ${props.max} 张${props.label}，超出部分不会添加`);
  const valid = [];
  try {
    for (const file of selected.slice(0, props.max - total.value)) {
      try { await checkFile(file); valid.push(file); }
      catch (error) { if (version === selectionVersion) ElMessage.error(error.message); }
    }
    if (version !== selectionVersion || props.disabled || !valid.length) return;
    setFiles([...props.files, ...valid]);
  } finally {
    if (version === selectionVersion) { checking.value = false; emit('checking', false); }
  }
}

function removeItem(item) {
  if (props.disabled || checking.value) return;
  if (item.kind === 'url') {
    const values = [...savedUrls.value];
    values.splice(item.index, 1);
    setSavedUrls(values);
  } else {
    const values = [...props.files];
    values.splice(item.index, 1);
    setFiles(values);
  }
}

function validLink(value) {
  try {
    const url = new URL(value.trim());
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password;
  } catch { return false; }
}
function addLink() {
  const value = linkInput.value.trim();
  if (!value) return;
  if (!validLink(value)) return ElMessage.error('请输入完整的 http 或 https 图片地址');
  if (total.value >= props.max) return ElMessage.warning(`最多添加 ${props.max} 张${props.label}`);
  setSavedUrls([...savedUrls.value, value]);
  linkInput.value = '';
}
onBeforeUnmount(() => { selectionVersion++; revokePreviews(); emit('checking', false); });
</script>

<template>
  <div class="farmer-image-field">
    <input ref="fileInput" class="farmer-image-input" type="file" accept="image/jpeg,image/png" multiple
      :aria-label="'选择' + label" :disabled="disabled || checking || total >= max" @change="chooseFiles" />
    <div class="farmer-image-gallery" :class="{ 'has-image': items.length }">
      <div v-for="(item, position) in items" :key="item.key" class="farmer-image-item">
        <el-image :src="item.url" fit="cover" :preview-src-list="items.map(image => image.url)" :initial-index="position" preview-teleported class="farmer-image-preview" :alt="label">
          <template #error><span class="farmer-image-failed">加载失败</span></template>
        </el-image>
        <span v-if="showCover && position === 0" class="farmer-image-cover">封面</span>
        <span v-if="item.kind === 'file'" class="farmer-image-pending">待上传</span>
        <button type="button" class="farmer-image-remove" :aria-label="'移除第' + (position + 1) + '张' + label"
          :disabled="disabled || checking" @click="removeItem(item)">×</button>
      </div>
      <button v-if="total < max" type="button" class="farmer-image-pick" :disabled="disabled || checking"
        :aria-label="'选择' + label" @click="fileInput?.click()">
        <svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M12 5v14M5 12h14" /></svg>
        <span>选择图片</span>
      </button>
      <div v-if="!items.length" class="farmer-image-empty-copy">
        <strong>从电脑选择图片</strong>
        <p>支持 JPG、PNG，每张不超过 5MB，可一次选择多张</p>
      </div>
    </div>
    <div class="farmer-image-toolbar">
      <span>已添加 {{ total }} / {{ max }} 张</span>
      <button type="button" :disabled="disabled || checking || total >= max" @click="fileInput?.click()">继续添加图片</button>
    </div>
    <details v-if="allowLinks" class="farmer-image-link">
      <summary>使用图片链接</summary>
      <div class="farmer-image-link-row">
        <el-input v-model="linkInput" :disabled="disabled || checking || total >= max" maxlength="1000"
          placeholder="粘贴 http:// 或 https:// 图片链接" :aria-label="label + '链接'" @keydown.enter.prevent="addLink" />
        <el-button type="primary" plain :disabled="disabled || checking || total >= max" @click="addLink">添加</el-button>
      </div>
    </details>
  </div>
</template>

<style scoped>
.farmer-image-field { width: 100%; min-width: 0; }
.farmer-image-input { display: none; }
.farmer-image-gallery { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 14px; border: 1px dashed #ccd9c5; border-radius: 8px; background: #f8faf5; }
.farmer-image-gallery.has-image { border-style: solid; }
.farmer-image-item { position: relative; flex: 0 0 112px; width: 112px; height: 104px; overflow: hidden; border-radius: 6px; background: #e9eee3; }
.farmer-image-preview { display: block; width: 100%; height: 100%; }
.farmer-image-pick { display: flex; flex: 0 0 96px; flex-direction: column; align-items: center; justify-content: center; gap: 6px; width: 96px; height: 88px; padding: 0; border: 1px dashed #b8c9ae; border-radius: 5px; color: #718768; background: #fff; cursor: pointer; font: inherit; font-size: 11px; }
.farmer-image-pick:hover { border-color: #608655; color: #315e40; }
.farmer-image-pick:disabled { cursor: default; opacity: .6; }
.farmer-image-pick svg { width: 22px; height: 22px; stroke: currentColor; stroke-width: 1.5; }
.farmer-image-empty-copy { min-width: 180px; color: #52664a; font-size: 12px; line-height: 1.6; }
.farmer-image-empty-copy strong { font-weight: 500; }
.farmer-image-empty-copy p { margin: 4px 0 0; color: #8b9881; font-size: 11px; }
.farmer-image-remove { position: absolute; top: 4px; right: 4px; display: grid; place-items: center; width: 22px; height: 22px; padding: 0; border: 0; border-radius: 50%; color: #fff; background: #55764acc; cursor: pointer; font-size: 18px; line-height: 1; }
.farmer-image-remove:hover { background: #b65f55; }
.farmer-image-remove:disabled { cursor: default; opacity: .6; }
.farmer-image-cover { position: absolute; top: 5px; left: 5px; padding: 2px 5px; border-radius: 3px; color: #fff; background: #315e40e6; font-size: 10px; line-height: 1.5; }
.farmer-image-pending { position: absolute; bottom: 0; left: 0; right: 0; padding: 3px; color: #fff; background: #315e40cc; font-size: 10px; line-height: 1.6; text-align: center; }
.farmer-image-failed { display: flex; align-items: center; justify-content: center; height: 100%; color: #9a8d7c; background: #f0eee7; font-size: 11px; }
.farmer-image-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 7px; color: #839377; font-size: 11px; }
.farmer-image-toolbar button { padding: 0; border: 0; color: #55764a; background: transparent; cursor: pointer; font-size: 11px; }
.farmer-image-toolbar button:disabled { cursor: default; opacity: .5; }
.farmer-image-link { margin-top: 7px; color: #839377; font-size: 11px; }
.farmer-image-link summary { display: inline-block; cursor: pointer; line-height: 1.8; }
.farmer-image-link summary::before { content: '＋ '; }
.farmer-image-link[open] summary { margin-bottom: 6px; }
.farmer-image-link[open] summary::before { content: '－ '; }
.farmer-image-link-row { display: flex; gap: 8px; align-items: center; }
.farmer-image-link-row .el-button { height: 32px; margin: 0; font-size: 11px; }
@media (max-width: 480px) { .farmer-image-gallery { gap: 8px; padding: 10px; }.farmer-image-item { flex-basis: 84px; width: 84px; height: 80px; }.farmer-image-pick { flex-basis: 84px; width: 84px; height: 80px; }.farmer-image-link-row { align-items: stretch; flex-direction: column; }.farmer-image-link-row .el-input, .farmer-image-link-row .el-button { width: 100%; } }
</style>
