<!--
收货地址模块：空列表展示加号入口；已保存地址展示卡片，提供编辑、删除、设为默认。
正式数据只来自后端 user_addresses，form 是独立草稿，取消或保存失败不会覆盖列表。
账号切换时清空旧数据；请求序号防止旧响应覆盖新账号或刚保存的地址。
-->
<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue';
import { ElMessage, ElMessageBox } from 'element-plus';
import AccountIcon from './AccountIcon.vue';
import AddressRegionPicker from './AddressRegionPicker.vue';
import { currentUser } from '../stores/session.js';
import { addressApi, addressError } from '../api/addresses.js';

const addresses = ref([]);
const limit = ref(20);
const loading = ref(false);
const loaded = ref(false);
const loadError = ref('');
const mutating = ref(false);
const dialogOpen = ref(false);
const formError = ref('');
const formRef = ref();
const editingId = ref(null);
const editorOwner = ref(null);
const editingDefault = ref(false);
const form = reactive({ recipient: '', phone: '', province: '', city: '', district: '', detailAddress: '', label: '', defaultAddress: false });
// 页面只展示一个地区选择框，保存时依旧拆成三个字段，兼容原有后端和数据库。
const regionPath = computed({
  get: () => [form.province, form.city, form.district],
  set: ([province = '', city = '', district = '']) => Object.assign(form, { province, city, district })
});
const SYNC_KEY = 'he-feng-ji-addresses-updated';
let generation = 0;
let alive = true;
let refreshAfterMutation = false;
const rules = {
  recipient: [{ required: true, whitespace: true, message: '请填写收货人姓名', trigger: 'blur' }, { max: 30, message: '收货人最多 30 个字', trigger: 'blur' }],
  phone: [{ required: true, message: '请填写收货手机号', trigger: 'blur' }, { pattern: /^1[0-9]{10}$/, message: '请输入 11 位手机号', trigger: 'blur' }],
  district: [{ validator: (rule, value, done) => {
    done(form.province && form.city && value?.trim() ? undefined : new Error('请选择完整的省 / 市 / 区县'));
  }, trigger: 'change' }],
  detailAddress: [{ required: true, whitespace: true, message: '请填写街道、门牌号等详细地址', trigger: 'blur' }]
};
function validateRegion() { formRef.value?.validateField('district').catch(() => {}); }

/** 只接受属于当前登录用户、且属于最新请求的列表。 */
function accept(response, ownerId, task) {
  if (!alive || generation !== task || currentUser.value?.id !== ownerId) return false;
  if (response.ownerId !== ownerId || !Array.isArray(response.addresses)) throw new Error('登录状态已变化，请刷新地址列表');
  addresses.value = response.addresses;
  limit.value = response.limit;
  loaded.value = true;
  loadError.value = '';
  return true;
}
async function load() {
  if (!alive || !currentUser.value) return;
  if (mutating.value) { refreshAfterMutation = true; return; }
  const ownerId = currentUser.value.id;
  const task = ++generation;
  loading.value = true;
  try { accept(await addressApi.list(), ownerId, task); }
  catch (error) { if (alive && task === generation && ownerId === currentUser.value?.id) loadError.value = addressError(error); }
  finally { if (task === generation) loading.value = false; }
}
// 不把地址或手机号放入 localStorage；其他标签页只收到“需要重新查询”的随机通知。
function announce() { try { localStorage.setItem(SYNC_KEY, Date.now() + ':' + Math.random()); } catch {} }

/** 统一执行写请求：成功后以服务器快照更新，失败保留草稿和原列表。 */
async function mutate(ownerId, operation) {
  if (mutating.value) return false;
  if (ownerId !== currentUser.value?.id) throw new Error('登录账号已变化，请重新打开地址页面');
  const task = ++generation;
  loading.value = false;
  mutating.value = true;
  try {
    const response = await operation();
    if (!accept(response, ownerId, task)) return false;
    announce();
    return true;
  } finally {
    if (task === generation) {
      mutating.value = false;
      if (refreshAfterMutation) { refreshAfterMutation = false; load(); }
    }
  }
}
async function openEditor(address = null) {
  if (mutating.value || !currentUser.value) return;
  editingId.value = address?.id ?? null;
  editorOwner.value = currentUser.value.id;
  editingDefault.value = !!address?.defaultAddress;
  Object.assign(form, { recipient: address?.recipient || '', phone: address?.phone || '', province: address?.province || '',
    city: address?.city || '', district: address?.district || '', detailAddress: address?.detailAddress || '',
    label: address?.label || '', defaultAddress: address?.defaultAddress || addresses.value.length === 0 });
  formError.value = '';
  dialogOpen.value = true;
  await nextTick();
  formRef.value?.clearValidate();
}
async function save() {
  if (mutating.value || !await formRef.value?.validate().catch(() => false)) return;
  formError.value = '';
  const ownerId = editorOwner.value;
  const id = editingId.value;
  const body = { ...form, expectedUserId: ownerId, recipient: form.recipient.trim(), phone: form.phone.trim(),
    district: form.district.trim(), detailAddress: form.detailAddress.trim() };
  try {
    if (await mutate(ownerId, () => id == null ? addressApi.create(body) : addressApi.update(id, body))) {
      dialogOpen.value = false;
      ElMessage.success(id == null ? '收货地址已添加' : '收货地址已更新');
    }
  } catch (error) { if (editorOwner.value === ownerId && currentUser.value?.id === ownerId) formError.value = addressError(error); }
}
async function makeDefault(address) {
  const ownerId = currentUser.value?.id;
  try { if (await mutate(ownerId, () => addressApi.makeDefault(address.id, ownerId))) ElMessage.success('已设为默认地址'); }
  catch (error) { if (currentUser.value?.id === ownerId) ElMessage.error(addressError(error)); }
}
async function remove(address) {
  const ownerId = currentUser.value?.id;
  try {
    await ElMessageBox.confirm('确定删除这条收货地址吗？删除后可重新添加。', '删除收货地址', {
      confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning', customClass: 'address-delete-confirm'
    });
  } catch { return; }
  // 确认框停留期间可能已切换账号，不能在新账号下继续旧操作。
  if (currentUser.value?.id !== ownerId) return;
  try { if (await mutate(ownerId, () => addressApi.remove(address.id, ownerId))) ElMessage.success('收货地址已删除'); }
  catch (error) { if (currentUser.value?.id === ownerId) ElMessage.error(addressError(error)); }
}
function storageChanged(event) { if (event.key === SYNC_KEY && event.newValue) load(); }
function focused() { if (document.visibilityState !== 'hidden') load(); }
function visibilityChanged() { if (document.visibilityState === 'visible') load(); }
// 切换身份立即丢弃旧账号的地址和弹窗，正在返回的旧响应也会被 generation 拦截。
watch(() => currentUser.value?.id, () => {
  generation += 1;
  addresses.value = []; loaded.value = false; loading.value = false; loadError.value = '';
  dialogOpen.value = false; editorOwner.value = null; mutating.value = false; refreshAfterMutation = false;
  load();
}, { immediate: true, flush: 'sync' });
onMounted(() => {
  window.addEventListener('storage', storageChanged);
  window.addEventListener('focus', focused);
  document.addEventListener('visibilitychange', visibilityChanged);
});
onBeforeUnmount(() => {
  alive = false; generation += 1;
  window.removeEventListener('storage', storageChanged);
  window.removeEventListener('focus', focused);
  document.removeEventListener('visibilitychange', visibilityChanged);
});
</script>

<template>
  <div class="account-addresses" :aria-busy="loading || mutating">
    <div v-if="loadError" class="addresses-error" role="alert">
      <span>{{ loadError }}</span><el-button size="small" :loading="loading" :disabled="mutating" @click="load">重新加载</el-button>
    </div>
    <div v-if="loading && !loaded" class="addresses-loading" role="status">正在读取收货地址…</div>
    <template v-else-if="loaded">
      <div v-if="!addresses.length" class="addresses-empty">
        <span class="addresses-empty-icon"><AccountIcon name="address" /></span>
        <h3>为新鲜，留一个收货的地方</h3>
        <p>还没有收货地址，添加后就可以在这里管理。</p>
        <button type="button" class="addresses-add-primary" @click="openEditor()"><span aria-hidden="true">＋</span> 添加收货地址</button>
      </div>
      <template v-else>
        <div class="addresses-toolbar"><p>已保存 <strong>{{ addresses.length }}</strong> / {{ limit }} 个地址<span>默认地址将优先用于后续下单</span></p>
          <button type="button" class="addresses-add-primary" :disabled="mutating || addresses.length >= limit" @click="openEditor()"><span aria-hidden="true">＋</span> 添加收货地址</button>
        </div>
        <div class="addresses-grid">
          <article v-for="address in addresses" :key="address.id" class="address-card" :class="{ 'is-default': address.defaultAddress }" :data-address-id="address.id">
            <div class="address-card-top"><span class="address-card-icon"><AccountIcon name="address" /></span>
              <span v-if="address.defaultAddress" class="address-default-badge">默认地址</span><span v-if="address.label" class="address-label">{{ address.label }}</span>
            </div>
            <div class="address-recipient"><strong>{{ address.recipient }}</strong><span>{{ address.phone }}</span></div>
            <p class="address-area">{{ address.province }} {{ address.city }} {{ address.district }}</p>
            <p class="address-detail">{{ address.detailAddress }}</p>
            <div class="address-card-footer"><span v-if="address.defaultAddress" class="address-default-note">下单时优先选择</span>
              <button v-else type="button" class="address-set-default" :disabled="mutating" @click="makeDefault(address)">设为默认</button>
              <div><button type="button" class="address-edit" :disabled="mutating" @click="openEditor(address)">编辑</button>
                <button type="button" class="address-delete" :disabled="mutating" @click="remove(address)">删除</button></div>
            </div>
          </article>
        </div>
      </template>
    </template>

    <el-dialog v-model="dialogOpen" :title="editingId == null ? '添加收货地址' : '编辑收货地址'" width="560px"
      class="address-editor-dialog" align-center append-to-body destroy-on-close :close-on-click-modal="false"
      :close-on-press-escape="!mutating" :show-close="!mutating">
      <p class="address-editor-intro">把每一份新鲜，送到你想要的地方。</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" class="address-editor-form" :disabled="mutating" @submit.prevent="save">
        <div class="address-editor-grid">
          <el-form-item label="收货人" prop="recipient" required><el-input v-model="form.recipient" placeholder="收货人姓名" maxlength="30" autocomplete="shipping name" /></el-form-item>
          <el-form-item label="手机号" prop="phone" required><el-input v-model="form.phone" placeholder="11 位收货手机号" maxlength="11" inputmode="tel" autocomplete="shipping tel" /></el-form-item>
        </div>
        <el-form-item label="所在地区" prop="district" required>
          <AddressRegionPicker v-model="regionPath" :disabled="mutating" @change="validateRegion" />
        </el-form-item>
        <el-form-item label="详细地址" prop="detailAddress" required><el-input v-model="form.detailAddress" type="textarea" :rows="3" placeholder="街道、乡镇、村组、小区、楼栋及门牌号" maxlength="160" show-word-limit resize="none" autocomplete="shipping street-address" /></el-form-item>
        <el-form-item label="地址标签（选填）"><el-radio-group v-model="form.label" aria-label="地址标签"><el-radio-button value="">不设置</el-radio-button><el-radio-button v-for="label in ['家', '公司', '学校', '其他']" :key="label" :value="label">{{ label }}</el-radio-button></el-radio-group></el-form-item>
        <div class="address-default-setting"><el-switch v-model="form.defaultAddress" :disabled="editingDefault || !addresses.length || mutating" aria-label="设为默认收货地址" /><span>设为默认地址</span></div>
        <p class="address-editor-note">{{ editingDefault ? '如需更换默认地址，请将另一条地址设为默认。' : !addresses.length ? '第一条收货地址将自动设为默认地址。' : '保存后，地址会保存在你的账号中。' }}</p>
        <p v-if="formError" class="address-form-error" role="alert">{{ formError }}</p>
        <div class="address-editor-footer"><el-button :disabled="mutating" @click="dialogOpen = false">取消</el-button><el-button class="address-save" type="primary" native-type="submit" :loading="mutating">保存地址</el-button></div>
      </el-form>
    </el-dialog>
  </div>
</template>

<style scoped>
.account-addresses { padding-top: 4px; --el-color-primary: #356246; --el-color-primary-light-3: #6e9279; --el-color-primary-light-9: #f0f5e9; }
.addresses-empty { display: flex; flex-direction: column; align-items: center; justify-content: center; min-height: 330px; padding: 45px 15px 38px; text-align: center; }
.addresses-empty-icon { display: grid; place-items: center; width: 80px; height: 80px; border-radius: 50%; color: #94aa7c; background: #f0f4e8; }
.addresses-empty-icon :deep(svg) { width: 32px; height: 32px; }
.addresses-empty h3 { margin: 24px 0 12px; color: #53664a; font-size: 18px; font-weight: 500; }
.addresses-empty p { margin: 0 0 28px; color: #929a88; font-size: 12px; line-height: 1.8; }
.addresses-add-primary { display: inline-flex; align-items: center; justify-content: center; gap: 8px; min-height: 40px; padding: 10px 20px; border: 1px solid #356246; border-radius: 5px; color: #fff; background: #356246; font: inherit; font-size: 13px; cursor: pointer; transition: background .2s; }
.addresses-add-primary:hover { background: #294e36; }
.addresses-add-primary > span { font-size: 20px; line-height: 1; }
.addresses-add-primary:disabled, .address-card button:disabled { opacity: .5; cursor: not-allowed; }
.addresses-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 22px 0; }
.addresses-toolbar p { margin: 0; color: #7c8871; font-size: 12px; }
.addresses-toolbar strong { color: #45683e; font-weight: 600; }
.addresses-toolbar p > span { display: block; margin-top: 7px; color: #9ca38f; font-size: 11px; }
.addresses-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 18px; padding-bottom: 8px; }
.address-card { padding: 23px; border: 1px solid #e2e7d8; border-radius: 8px; background: #fffefa; }
.address-card.is-default { border-color: #bacda4; background: #f7f9ef; }
.address-card-top { display: flex; align-items: center; gap: 9px; min-height: 28px; margin-bottom: 17px; }
.address-card-icon { display: flex; color: #8caa70; margin-right: auto; }
.address-card-icon :deep(svg) { width: 24px; height: 24px; }
.address-default-badge, .address-label { padding: 4px 8px; border-radius: 3px; font-size: 10px; }
.address-default-badge { color: #577a3e; background: #e8efda; }
.address-label { color: #91856d; background: #f1eee5; }
.address-recipient { display: flex; align-items: baseline; gap: 16px; flex-wrap: wrap; }
.address-recipient strong { color: #344e36; font-size: 16px; font-weight: 500; overflow-wrap: anywhere; }
.address-recipient > span { color: #89917f; font-size: 12px; }
.address-area { margin: 17px 0 7px; color: #849078; font-size: 12px; line-height: 1.7; overflow-wrap: anywhere; }
.address-detail { min-height: 40px; margin: 0 0 22px; color: #506148; font-size: 13px; line-height: 1.8; overflow-wrap: anywhere; }
.address-card-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding-top: 16px; border-top: 1px solid #e6ebdd; }
.address-card-footer > div { display: flex; gap: 20px; }
.address-card button { padding: 2px 0; border: 0; background: none; color: #68805a; font: inherit; font-size: 12px; cursor: pointer; }
.address-card button:hover { color: #294e36; }
.address-card .address-delete { color: #9a8e78; }
.address-default-note { color: #8c9b7e; font-size: 11px; }
.addresses-loading { padding: 90px 10px; text-align: center; color: #8a967a; font-size: 13px; }
.addresses-error { display: flex; align-items: center; justify-content: space-between; gap: 15px; padding: 16px; margin-top: 20px; border-radius: 6px; background: #fff6eb; color: #987144; font-size: 13px; }
@media (max-width: 640px) { .addresses-grid { grid-template-columns: 1fr; } .addresses-toolbar { align-items: flex-start; } .addresses-add-primary { padding: 9px 12px; white-space: nowrap; font-size: 12px; } .address-card { padding: 20px; } }
</style>

<!-- 弹窗挂载在 body，使用专属类名限制样式，不影响登录或个人资料弹窗。 -->
<style>
.address-editor-dialog.el-dialog { max-width: calc(100vw - 28px); border-radius: 12px; padding: 28px 30px; max-height: calc(100dvh - 32px); display: flex; flex-direction: column; align-self: center; flex-shrink: 0; margin: 16px auto; background: #fffef9; --el-color-primary: #356246; --el-color-primary-light-3: #6e9279; --el-color-primary-light-9: #f0f5e9; --el-border-color: #dce5d1; --el-fill-color-blank: #fffef9; }
.address-editor-dialog .el-dialog__body { min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding-right: 2px; }
.address-editor-dialog .el-dialog__title { color: #365033; font-size: 20px; font-weight: 500; }
.address-editor-intro { margin: 0 0 22px; color: #94a082; font-size: 12px; }
.address-editor-form .el-form-item { margin-bottom: 21px; }
.address-editor-form .el-form-item__label { color: #637258; font-size: 12px; }
.address-editor-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 16px; }
.address-editor-form .el-input__wrapper, .address-editor-form .el-select__wrapper { min-height: 38px; }
.address-editor-form .el-select { width: 100%; }
.address-editor-form .el-textarea__inner { padding: 10px 12px; line-height: 1.8; }
.address-default-setting { display: flex; align-items: center; gap: 11px; color: #637258; font-size: 12px; }
.address-editor-note { margin: 3px 0 0; color: #9ba48d; font-size: 11px; line-height: 1.8; }
.address-form-error { padding: 12px; color: #a4553f; background: #fff0e9; border-radius: 5px; font-size: 12px; }
.address-editor-footer { display: flex; justify-content: flex-end; gap: 10px; margin-top: 26px; padding-top: 20px; border-top: 1px solid #e7ecdf; }
.address-editor-footer .el-button { min-height: 39px; padding: 0 22px; }
@media (max-width: 480px) { .address-editor-dialog.el-dialog { padding: 23px 20px; } .address-editor-grid { grid-template-columns: 1fr; gap: 0; } }
</style>
