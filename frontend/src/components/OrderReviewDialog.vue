<!-- 每个订单商品独立评价；图片先在本机预览，提交时才上传。 -->
<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { reviewApi } from '../api/reviews.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser } from '../stores/session.js';
const props = defineProps({ modelValue: Boolean, order: Object, initialItemId: Number });
const emit = defineEmits(['update:modelValue', 'submitted']);
const opened = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) });
const selected = ref(null), loading = ref(false), saving = ref(false), error = ref(''), available = ref(false), existing = ref({});
const drafts = reactive({});
const fileInput = ref(null);
const dimensions = [['productRating', '商品品质', '新鲜程度、口感与商品描述'], ['logisticsRating', '物流体验', '配送时效与包裹完好程度'], ['serviceRating', '商家服务', '沟通、响应与服务体验']];
const completedItems = computed(() => (props.order?.items || []).filter(item => item.status === 'COMPLETED' && item.farmerId !== currentUser.value?.id));
const item = computed(() => completedItems.value.find(value => value.id === selected.value));
const published = computed(() => existing.value[selected.value]);
const draft = computed(() => drafts[selected.value]);
const rated = computed(() => dimensions.every(([key]) => Number(draft.value?.[key]) >= 0.5));
const overall = computed(() => rated.value ? dimensions.reduce((sum, [key]) => sum + Number(draft.value[key]), 0) / 3 : null);
const half = value => Math.round(Number(value || 0) * 2) / 2;
const score = value => value == null ? '—' : Number(value).toFixed(2);
let generation = 0, alive = true;
function ensureDraft(id) {
  if (!drafts[id]) drafts[id] = { productRating: 0, logisticsRating: 0, serviceRating: 0, content: '', files: [], committed: false };
}
function selectItem(id) { if (saving.value) return; selected.value = id; ensureDraft(id); error.value = ''; }
function stillCurrent(task, ownerId, orderId) { return alive && task === generation && props.modelValue && currentUser.value?.id === ownerId && props.order?.id === orderId; }
// 服务器拒绝删除已发布的图片，因此提交超时后清理草稿也不会删掉真实评价返图。
function disposeDrafts(orderId, ownerId) {
  for (const [itemId, value] of Object.entries(drafts)) {
    for (const photo of value.files) {
      URL.revokeObjectURL(photo.preview);
      if (photo.url && !value.committed && ownerId === currentUser.value?.id) void reviewApi.removeImage(orderId, Number(itemId), ownerId, photo.url).catch(() => {});
    }
    delete drafts[itemId];
  }
}
let contextOrder = null, contextOwner = null;
async function initialize() {
  const task = ++generation;
  disposeDrafts(contextOrder, contextOwner); existing.value = {}; selected.value = null; available.value = false; error.value = ''; saving.value = false; loading.value = false;
  if (!props.modelValue || !props.order || !currentUser.value) return;
  const ownerId = currentUser.value.id, orderId = props.order.id;
  contextOrder = orderId; contextOwner = ownerId;
  if (props.order.buyerId !== ownerId) { error.value = '账号已切换，请重新打开订单'; return; }
  const first = completedItems.value.find(value => value.id === props.initialItemId) || completedItems.value.find(value => !value.reviewed) || completedItems.value[0];
  if (first) { selected.value = first.id; ensureDraft(first.id); }
  loading.value = true;
  try {
    const response = await reviewApi.own(orderId);
    if (!stillCurrent(task, ownerId, orderId)) return;
    if (response.buyerId !== ownerId || response.orderId !== orderId) throw new Error('订单归属校验失败');
    available.value = response.available;
    existing.value = Object.fromEntries(response.items.map(value => [value.orderItemId, value.review]));
  } catch (cause) { if (stillCurrent(task, ownerId, orderId)) error.value = authErrorMessage(cause); }
  finally { if (stillCurrent(task, ownerId, orderId)) loading.value = false; }
}
watch([() => props.modelValue, () => props.order?.id, () => currentUser.value?.id], () => { void initialize(); }, { immediate: true });
function chooseFiles(event) {
  const files = [...(event.target.files || [])]; event.target.value = '';
  if (!draft.value || saving.value) return;
  for (const file of files) {
    if (draft.value.files.length >= 6) { ElMessage.warning('每件商品最多上传6张图片'); break; }
    if (!['image/jpeg', 'image/png'].includes(file.type)) { ElMessage.warning('请选择 JPG 或 PNG 图片'); continue; }
    if (!file.size || file.size > 5 * 1024 * 1024) { ElMessage.warning('每张图片不能超过5MB，且不能为空'); continue; }
    draft.value.files.push({ file, preview: URL.createObjectURL(file), url: '' });
  }
}
function removePhoto(index) {
  const photo = draft.value.files[index];
  if (saving.value || !photo) return;
  draft.value.files.splice(index, 1); URL.revokeObjectURL(photo.preview);
  if (photo.url) void reviewApi.removeImage(contextOrder, selected.value, contextOwner, photo.url).catch(() => {});
}
async function submit() {
  if (saving.value || loading.value || !draft.value || published.value || !available.value) return;
  if (!rated.value) { error.value = '请先为商品、物流和商家服务分别打分（最低0.5星）'; return; }
  if (!draft.value.content.trim()) { error.value = '请填写你的收货体验'; return; }
  const ownerId = currentUser.value?.id, orderId = props.order.id, itemId = selected.value, task = generation, value = draft.value;
  saving.value = true; error.value = '';
  try {
    // 串行上传，失败后保留已成功的 URL 以便重试，不重复上传。
    for (const photo of value.files) {
      if (photo.url) continue;
      const response = await reviewApi.upload(orderId, itemId, ownerId, photo.file);
      if (response.buyerId !== ownerId || response.orderItemId !== itemId) throw new Error('图片归属校验失败');
      photo.url = response.url;
      if (!stillCurrent(task, ownerId, orderId)) { if (ownerId === currentUser.value?.id) void reviewApi.removeImage(orderId, itemId, ownerId, photo.url).catch(() => {}); return; }
    }
    if (!stillCurrent(task, ownerId, orderId)) return;
    const response = await reviewApi.submit(orderId, itemId, { expectedUserId: ownerId, productRating: value.productRating, logisticsRating: value.logisticsRating, serviceRating: value.serviceRating, content: value.content.trim(), images: value.files.map(photo => photo.url) });
    value.committed = true;
    if (!stillCurrent(task, ownerId, orderId)) return;
    if (response.buyerId !== ownerId || response.orderItemId !== itemId) throw new Error('评价归属校验失败');
    existing.value[itemId] = response.review;
    ElMessage.success('评价发布成功，已展示到商品详情页'); emit('submitted', response);
  } catch (cause) {
    if (!stillCurrent(task, ownerId, orderId)) return;
    error.value = authErrorMessage(cause);
    // 网络超时可能发生在服务器已经保存之后，重新读取可避免反复提交。
    try {
      const response = await reviewApi.own(orderId);
      if (!stillCurrent(task, ownerId, orderId) || response.buyerId !== ownerId) return;
      const found = response.items.find(entry => entry.orderItemId === itemId);
      if (found) { value.committed = true; existing.value[itemId] = found.review; error.value = ''; emit('submitted', response); }
    } catch { /* 原错误保留，用户可以重试。 */ }
  } finally { if (stillCurrent(task, ownerId, orderId)) saving.value = false; }
}
function nextItem() { const next = completedItems.value.find(value => !existing.value[value.id]); if (next) selectItem(next.id); else opened.value = false; }
onBeforeUnmount(() => { alive = false; generation++; disposeDrafts(contextOrder, contextOwner); });
</script>
<template>
  <el-dialog v-model='opened' title='分享收货体验' width='760px' class='order-review-dialog' append-to-body :close-on-click-modal='!saving' :close-on-press-escape='!saving' :show-close='!saving' destroy-on-close>
    <div v-loading='loading' class='review-form-body'>
      <p class='review-form-note'>每件商品单独评价，让新鲜与用心被更多人看见。</p>
      <div class='review-item-tabs' v-if='completedItems.length > 1'>
        <button v-for='value in completedItems' :key='value.id' :disabled='saving' :class='{ active: selected === value.id }' @click='selectItem(value.id)'>{{ value.productName }}<small>{{ existing[value.id] ? '已评价' : '待评价' }}</small></button>
      </div>
      <div v-if='item' class='review-product-mini'><el-image :src='item.image' fit='cover' /><div><strong>{{ item.productName }}</strong><p>{{ item.unit }} · × {{ item.quantity }}</p></div><span>已确认收货</span></div>
      <el-alert v-if='error' :title='error' type='error' :closable='false' show-icon />
      <el-alert v-if='!loading && !available && !error' title='评价数据表尚未升级，升级完成后即可发布评价。' type='info' :closable='false' />
      <template v-if='published'>
        <div class='review-published-title'>✓ 评价已发布 <span>{{ new Date(published.createdAt).toLocaleString('zh-CN') }}</span></div>
        <div class='review-rating-row' v-for='[key, label] in dimensions' :key='key'><strong>{{ label }}</strong><el-rate :model-value='Number(published[key])' disabled allow-half /><b>{{ published[key] }} 分</b></div>
        <div class='review-overall'><span>综合评分</span><el-rate :model-value='half(published.overallRating)' disabled allow-half /><strong>{{ score(published.overallRating) }} 分</strong></div>
        <p class='review-written'>{{ published.content }}</p>
        <div class='review-published-photos'><el-image v-for='(url, index) in published.images' :key='url' :src='url' :preview-src-list='published.images' :initial-index='index' preview-teleported fit='cover' /></div>
        <div v-if='published.reply' class='review-merchant-answer'><strong>商家回复</strong><p>{{ published.reply }}</p></div>
      </template>
      <el-form v-else-if='item && available' label-position='top' :disabled='saving || loading' @submit.prevent='submit'>
        <div v-for='[key, label, hint] in dimensions' :key='key' class='review-rating-row'><div><strong>{{ label }}</strong><small>{{ hint }}</small></div><el-rate v-model='draft[key]' class='review-editable-rate' allow-half :aria-label='label' /></div>
        <div class='review-overall'><span>综合评分</span><el-rate :model-value='half(overall)' disabled allow-half /><strong>{{ score(overall) }} 分</strong><small>三项评分的平均值</small></div>
        <el-form-item label='写下你的体验'><el-input v-model='draft.content' type='textarea' :rows='4' maxlength='500' show-word-limit placeholder='新鲜度、口感、包装或服务，有哪些想分享的？（必填）' /></el-form-item>
        <label class='review-photo-title'>晒一晒你的新鲜 <small>可选 · 最多6张 JPG / PNG，每张不超过5MB</small></label>
        <div class='review-upload-grid'>
          <div v-for='(photo, index) in draft.files' :key='photo.preview' class='review-upload-photo'><img :src='photo.preview' :alt='`待上传返图 ${index + 1}`' /><button type='button' :disabled='saving' :aria-label='`移除第${index + 1}张图片`' @click='removePhoto(index)'>×</button></div>
          <button v-if='draft.files.length < 6' type='button' class='review-add-photo' :disabled='saving' @click='fileInput?.click()'><span>＋</span>添加图片</button>
        </div>
        <input ref='fileInput' class='review-file-input' type='file' accept='image/jpeg,image/png' multiple @change='chooseFiles' />
        <p class='review-privacy-note'>评价和返图会公开展示，昵称将脱敏。请勿上传手机号、地址、身份证等私人信息。</p>
      </el-form>
    </div>
    <template #footer><el-button :disabled='saving' @click='opened = false'>{{ published ? '完成' : '暂不评价' }}</el-button><el-button v-if='published && completedItems.some(value => !existing[value.id])' type='primary' @click='nextItem'>评价下一件</el-button><el-button v-else-if='!published && available && item' type='primary' :loading='saving' :disabled='loading' @click='submit'>{{ saving ? '正在上传并发布…' : '发布评价' }}</el-button></template>
  </el-dialog>
</template>
<style>
.order-review-dialog{max-width:calc(100vw - 24px);--el-color-primary:#315e40;--el-rate-fill-color:#49734d}.order-review-dialog{margin-top:6vh;display:flex;flex-direction:column;max-height:88vh}.order-review-dialog .el-dialog__body{padding-top:8px;overflow-y:auto;min-height:0}.order-review-dialog .el-rate{--el-rate-fill-color:#49734d;--el-rate-disabled-void-color:#dce4d5;--el-rate-void-color:#dce4d5}.review-form-note{font-size:13px;color:#89927f;margin:0 0 18px}.review-item-tabs{display:flex;gap:8px;overflow-x:auto;margin:0 0 18px;padding-bottom:4px}.review-item-tabs button{border:1px solid #e4e9dd;background:#fff;color:#6d7c63;border-radius:8px;min-width:130px;padding:10px 14px;text-align:left;cursor:pointer}.review-item-tabs button.active{border-color:#4c7447;background:#f1f6ea;color:#315e40}.review-item-tabs small{display:block;margin-top:5px;font-size:10px;opacity:.7}.review-product-mini{display:flex;gap:14px;align-items:center;background:#f8faf4;padding:14px;border-radius:12px;margin-bottom:22px}.review-product-mini .el-image{width:62px;height:62px;border-radius:8px;flex-shrink:0}.review-product-mini>div:not(.el-image){flex:1}.review-product-mini strong{font-size:14px;color:#355437}.review-product-mini p{margin:7px 0 0;font-size:12px;color:#8b947e}.review-product-mini>span{font-size:11px;color:#769163;white-space:nowrap}.review-rating-row{display:flex;gap:16px;align-items:center;padding:12px 0;border-bottom:1px solid #f1f3ec}.review-rating-row>div:first-child{flex:1}.review-rating-row strong{font-size:14px;font-weight:500;color:#45633e}.review-rating-row small{display:block;font-size:11px;color:#98a08f;margin-top:5px}.review-rating-row .review-editable-rate{--el-rate-icon-size:32px;height:40px;flex-shrink:0}.review-rating-row b{font-size:13px;font-weight:500;color:#6a825c}.review-overall{display:flex;align-items:center;gap:14px;background:#f3f7ed;border-radius:10px;padding:12px 16px;margin:18px 0 24px;color:#4d7041;flex-wrap:wrap}.review-overall>span{font-size:13px}.review-overall>strong{font-size:18px;font-weight:500}.review-overall>small{font-size:11px;color:#99a08f;margin-left:auto}.review-photo-title{font-size:13px;color:#51684b}.review-photo-title small{display:block;font-size:11px;color:#9aa28f;margin-top:6px}.review-upload-grid{display:flex;flex-wrap:wrap;gap:12px;margin-top:14px}.review-upload-photo,.review-add-photo{width:94px;height:94px;border-radius:10px;position:relative}.review-upload-photo img{width:100%;height:100%;object-fit:cover;border-radius:10px}.review-upload-photo>button{position:absolute;right:-5px;top:-5px;width:22px;height:22px;border-radius:50%;border:1px solid #d7dfcf;background:#fff;cursor:pointer;color:#607751}.review-add-photo{border:1px dashed #c6d3bb;background:#f9fbf6;color:#8a9b7a;cursor:pointer;font-size:11px;display:flex;align-items:center;justify-content:center;flex-direction:column;gap:4px}.review-add-photo>span{font-size:26px;font-weight:300}.review-file-input{display:none}.review-privacy-note{font-size:11px;line-height:1.8;color:#9ba28f;margin:15px 0 0}.review-written,.review-merchant-answer p{white-space:pre-wrap;overflow-wrap:anywhere;line-height:1.8;color:#52624a}.review-published-title{color:#527b45;font-size:14px;margin:20px 0 8px}.review-published-title>span{font-size:11px;color:#99a28d;margin-left:15px}.review-published-photos{display:flex;gap:10px;flex-wrap:wrap}.review-published-photos .el-image{width:94px;height:94px;border-radius:10px;cursor:zoom-in}.review-merchant-answer{background:#f5f8f0;padding:15px;margin-top:18px;border-radius:10px;font-size:13px}.review-merchant-answer>strong{color:#6c855a}.review-form-body>.el-alert{margin-bottom:14px}@media(max-width:560px){.review-rating-row{gap:9px;flex-wrap:wrap}.review-rating-row>div:first-child{min-width:100%;margin-bottom:4px}.review-product-mini>span{display:none}.review-overall{gap:10px}.review-overall>small{width:100%;margin:0}.review-published-title>span{display:block;margin:5px 0}.review-product-mini>div:not(.el-image){min-width:0;overflow-wrap:anywhere}.review-rating-row .el-rate{--el-rate-icon-size:22px}.review-rating-row .review-editable-rate{--el-rate-icon-size:28px}}
</style>