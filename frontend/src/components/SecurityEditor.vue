<!-- 安全操作弹窗：密码与验证码仅存在当前草稿，关闭后清空，不写入浏览器存储。 -->
<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import { currentUser, setCurrentUser } from '../stores/session.js';
import { setCurrentAdmin } from '../stores/admin.js';
import { announceIdentityChange } from '../stores/identitySync.js';
import { clearCart } from '../stores/cart.js';
import { clearFavorites } from '../stores/favorites.js';
import { securityApi, securityError } from '../api/account-security.js';
import { farmerApi } from '../api/farmer.js';
import { acceptFarmerApplication } from '../stores/farmerApplication.js';
import { loadCatalog } from '../stores/catalog.js';
import { isCertifiedFarmer } from '../utils/farmer-status.js';

const props = defineProps({ modelValue: { type: String, default: '' } });
const emit = defineEmits(['update:modelValue']);
const router = useRouter();
const visible = computed({ get: () => !!props.modelValue, set: value => { if (!value) emit('update:modelValue', ''); } });
const title = computed(() => ({ phone: '修改登录手机号', password: '修改登录密码', email: currentUser.value?.email ? '更换绑定邮箱' : '绑定邮箱', delete: '注销账号', withdraw: '放弃农户身份 · 安全验证' })[props.modelValue] || '账号安全');
// 放弃农户身份复用账号安全弹窗，只显示当前账号，不再要求重复填写账号。
const intro = computed(() => ({
  phone: '验证新手机号后更换登录账号，原有资料会继续保留。',
  password: '设置一个新的登录密码，修改后所有设备都需要重新登录。',
  email: '验证邮箱后完成绑定，邮箱暂不作为登录账号。',
  delete: '注销后账号及关联个人数据将永久删除，无法恢复。',
  withdraw: '为确认是你本人操作，请输入登录密码和当前手机号的验证码。验证通过后恢复普通用户身份，自家商品将下架，账号、收藏、购物袋和订单记录保留。'
})[props.modelValue] || '');
const maskedPhone = computed(() => currentUser.value?.phone?.replace(/^([0-9]{3})[0-9]{4}([0-9]{4})$/, '$1****$2') || '');
const formRef = ref();
const saving = ref(false);
const sending = ref(false);
const errorText = ref('');
const developmentCode = ref('');
const codeMessage = ref('');
const form = reactive({ currentPassword: '', newPhone: '', newPassword: '', confirmPassword: '', email: '', code: '', confirmed: false });
let ownerId;
// 每次关闭、切换操作或切换账号都更新版本，旧请求不能回填新弹窗或修改新账号状态。
let formVersion = 0;
// 同一账号、用途、目标的倒计时保留至到期；服务端还会独立限制发送频率。
const deadlines = reactive(new Map());
const clock = ref(Date.now());
const target = computed(() => props.modelValue === 'phone' ? form.newPhone : props.modelValue === 'email' ? form.email.trim().toLowerCase() : currentUser.value?.phone || '');
const cooldownKey = computed(() => ownerId + ':' + props.modelValue + ':' + target.value);
const remaining = computed(() => Math.max(0, Math.ceil(((deadlines.get(cooldownKey.value) || 0) - clock.value) / 1000)));
const timer = setInterval(() => { clock.value = Date.now(); }, 1000);
onBeforeUnmount(() => clearInterval(timer));
const rules = {
  currentPassword: [{ required: true, message: '请输入当前登录密码', trigger: 'blur' }],
  newPhone: [{ required: true, message: '请输入新手机号', trigger: 'blur' }, { pattern: /^1[0-9]{10}$/, message: '请输入正确的 11 位手机号', trigger: 'blur' }],
  newPassword: [{ required: true, message: '请输入新密码', trigger: 'blur' }, { min: 8, max: 64, message: '新密码需为 8 至 64 位', trigger: 'blur' }],
  confirmPassword: [{ validator: (rule, value, done) => done(value && value === form.newPassword ? undefined : new Error('两次输入的新密码不一致')), trigger: 'blur' }],
  email: [{ required: true, message: '请输入邮箱地址', trigger: 'blur' }, { type: 'email', message: '请输入有效的邮箱地址', trigger: 'blur' }],
  code: [{ required: true, message: '请输入验证码', trigger: 'blur' }, { pattern: /^[0-9]{6}$/, message: '请输入六位验证码', trigger: 'blur' }],
  confirmed: [{ validator: (rule, value, done) => done(value ? undefined : new Error('请先勾选并确认注销后果')), trigger: 'change' }]
};
function reset() {
  formVersion++;
  saving.value = false; sending.value = false;
  Object.assign(form, { currentPassword: '', newPhone: '', newPassword: '', confirmPassword: '', email: '', code: '', confirmed: false });
  errorText.value = ''; developmentCode.value = ''; codeMessage.value = '';
}
watch(() => props.modelValue, () => { reset(); ownerId = currentUser.value?.id; formRef.value?.clearValidate(); });
watch(() => currentUser.value?.id, () => { visible.value = false; reset(); });
watch(target, () => { form.code = ''; developmentCode.value = ''; codeMessage.value = ''; });
watch([() => currentUser.value?.role, () => currentUser.value?.farmerStatus], () => {
  if (props.modelValue === 'withdraw' && !isCertifiedFarmer(currentUser.value)) visible.value = false;
});
function sameOwner() { return ownerId != null && currentUser.value?.id === ownerId; }

/** 只校验发送所需字段；返回时核对账号、操作和目标，丢弃旧请求结果。 */
async function sendCode() {
  if (sending.value || saving.value || remaining.value || !sameOwner()) return;
  const version = formVersion;
  const action = props.modelValue;
  const fields = ['currentPassword', ...(props.modelValue === 'phone' ? ['newPhone'] : props.modelValue === 'email' ? ['email'] : [])];
  if (!await formRef.value?.validateField(fields).then(() => true).catch(() => false)) return;
  if (version !== formVersion || props.modelValue !== action || sending.value || saving.value || !sameOwner()) return;
  const destination = target.value;
  const key = cooldownKey.value;
  const id = ownerId;
  sending.value = true; errorText.value = '';
  try {
    const response = await securityApi.sendCode({ expectedUserId: id, currentPassword: form.currentPassword,
      action: ({ phone: 'CHANGE_PHONE', email: 'BIND_EMAIL', delete: 'DELETE_ACCOUNT', withdraw: 'WITHDRAW_FARMER' })[action], target: destination });
    if (version !== formVersion || !sameOwner() || ownerId !== id || props.modelValue !== action || target.value !== destination) return;
    deadlines.set(key, Date.now() + response.retryAfterSeconds * 1000);
    clock.value = Date.now(); developmentCode.value = response.developmentCode || '';
    codeMessage.value = response.message + (response.expiresInSeconds ? '，验证码有效期 ' + Math.ceil(response.expiresInSeconds / 60) + ' 分钟' : '');
    ElMessage.success(response.message);
  } catch (error) { if (version === formVersion && sameOwner() && props.modelValue === action) errorText.value = securityError(error); }
  finally { if (version === formVersion) sending.value = false; }
}

/** 后端成功才更新状态；失败保留草稿；注销提交前再做一次明确确认。 */
async function save() {
  if (saving.value || sending.value || !sameOwner()) return;
  const version = formVersion;
  const action = props.modelValue;
  if (!await formRef.value?.validate().catch(() => false)) return;
  if (version !== formVersion || props.modelValue !== action || saving.value || sending.value || !sameOwner()) return;
  if (action === 'delete') {
    try { await ElMessageBox.confirm('注销后，账号、个人资料、收货地址和登录记录将永久删除。本浏览器的收藏与购物袋也会清空。确定继续吗？', '最后确认', { type: 'warning', confirmButtonText: '确认注销账号', cancelButtonText: '保留账号', confirmButtonClass: 'security-delete-confirm' }); }
    catch { return; }
  }
  if (version !== formVersion || !sameOwner() || props.modelValue !== action || saving.value || sending.value) return;
  const id = ownerId;
  const base = { expectedUserId: id, currentPassword: form.currentPassword };
  saving.value = true; errorText.value = '';
  try {
    let response;
    if (action === 'phone') response = await securityApi.changePhone({ ...base, newPhone: form.newPhone, code: form.code });
    else if (action === 'password') response = await securityApi.changePassword({ ...base, newPassword: form.newPassword });
    else if (action === 'email') response = await securityApi.bindEmail({ ...base, email: form.email.trim(), code: form.code });
    else if (action === 'withdraw') response = await farmerApi.withdrawIdentity({ ...base, code: form.code });
    else response = await securityApi.deleteAccount({ ...base, code: form.code, confirmed: form.confirmed });
    if (version !== formVersion || !sameOwner() || id !== ownerId || props.modelValue !== action) return;
    if (action === 'withdraw') {
      setCurrentUser(response.user);
      acceptFarmerApplication(id, response.application);
      announceIdentityChange();
      visible.value = false;
      ElMessage.success('已放弃农户身份，仍可正常使用商城');
      // 身份已经成功保存，商品目录刷新失败不能把本次操作误报为失败。
      void loadCatalog().catch(() => {});
      return;
    }
    if (action === 'email') {
      setCurrentUser(response.user); announceIdentityChange(); visible.value = false; ElMessage.success('邮箱已绑定'); return;
    }
    if (action === 'delete') {
      clearCart(); clearFavorites();
      try { localStorage.removeItem('he-feng-ji-profile:' + id); } catch {}
    }
    setCurrentUser(null); setCurrentAdmin(null); announceIdentityChange(); visible.value = false;
    await router.replace(action === 'delete' ? { name: 'mall' } : { name: 'mall', query: { login: '1', redirect: '/settings?section=security' } });
    ElMessage.success(response.message);
  } catch (error) { if (version === formVersion && sameOwner() && props.modelValue === action) errorText.value = securityError(error); }
  finally { if (version === formVersion) saving.value = false; }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="460px" class="security-editor-dialog" append-to-body align-center destroy-on-close
    :close-on-click-modal="false" :close-on-press-escape="!saving && !sending" :show-close="!saving && !sending">
    <p class="security-editor-intro">{{ intro }}</p>
    <el-form ref="formRef" :model="form" :rules="rules" label-position="top" :disabled="saving || sending" class="security-editor-form" @submit.prevent="save">
      <el-form-item label="当前登录密码" prop="currentPassword"><el-input v-model="form.currentPassword" type="password" show-password autocomplete="current-password" maxlength="64" placeholder="请输入当前密码" data-field="currentPassword" /></el-form-item>
      <el-form-item v-if="modelValue === 'phone'" label="新手机号" prop="newPhone"><el-input v-model="form.newPhone" inputmode="tel" autocomplete="tel" maxlength="11" placeholder="请输入新的 11 位手机号" data-field="newPhone" /></el-form-item>
      <template v-if="modelValue === 'password'">
        <el-form-item label="新密码" prop="newPassword"><el-input v-model="form.newPassword" type="password" show-password autocomplete="new-password" maxlength="64" placeholder="设置 8 至 64 位新密码" data-field="newPassword" /></el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword"><el-input v-model="form.confirmPassword" type="password" show-password autocomplete="new-password" maxlength="64" placeholder="请再次输入新密码" data-field="confirmPassword" /></el-form-item>
      </template>
      <el-form-item v-if="modelValue === 'email'" label="邮箱地址" prop="email"><el-input v-model="form.email" type="email" autocomplete="email" maxlength="254" placeholder="例如：hello@example.com" data-field="email" /></el-form-item>
      <p v-if="modelValue === 'delete' || modelValue === 'withdraw'" class="security-delete-phone">验证当前手机号：{{ maskedPhone }}</p>
      <el-form-item v-if="modelValue !== 'password'" label="验证码" prop="code">
        <div class="security-code-row"><el-input v-model="form.code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="请输入六位验证码" data-field="code" /><el-button :loading="sending" :disabled="remaining > 0 || saving" class="security-send-code" @click="sendCode">{{ remaining ? remaining + ' 秒后重试' : '获取验证码' }}</el-button></div>
      </el-form-item>
      <p v-if="developmentCode" class="security-development-code" role="status">本地演示验证码：<strong>{{ developmentCode }}</strong><span>{{ codeMessage }}。请将验证码填入上方输入框。</span></p>
      <p v-else-if="codeMessage" class="security-code-message" role="status">{{ codeMessage }}</p>
      <el-form-item v-if="modelValue === 'delete'" prop="confirmed" class="security-confirm-item"><el-checkbox v-model="form.confirmed">我已了解并同意注销后永久删除相关数据</el-checkbox></el-form-item>
      <p v-if="errorText" class="security-form-error" role="alert">{{ errorText }}</p>
      <div class="security-editor-actions"><el-button :disabled="saving || sending" @click="visible = false">取消</el-button><el-button native-type="submit" :type="['delete', 'withdraw'].includes(modelValue) ? 'danger' : 'primary'" :loading="saving" :disabled="sending" class="security-submit">{{ modelValue === 'delete' ? '申请注销' : modelValue === 'withdraw' ? '验证并放弃身份' : '确认修改' }}</el-button></div>
    </el-form>
  </el-dialog>
</template>

<style>
/* Element Plus 将弹窗挂载到 body，专属类名可避免改变登录、地址等现有弹窗。 */
.security-editor-dialog.el-dialog { max-width: calc(100vw - 28px); max-height: calc(100dvh - 32px); display: flex; flex-direction: column; align-self: center; flex-shrink: 0; margin: 16px auto; padding: 25px 27px; border: 1px solid #e0e7d7; border-radius: 13px; background: #fffefa; --el-color-primary: #315e40; }
.security-editor-dialog .el-dialog__title { color: #365132; font-size: 18px; }.security-editor-dialog .el-dialog__body { min-height: 0; overflow-y: auto; overscroll-behavior: contain; }
.security-editor-intro { margin: 3px 0 23px; color: #929c85; font-size: 11px; line-height: 1.9; }
.security-editor-form .el-form-item { margin-bottom: 21px; }.security-editor-form .el-form-item__label { padding-bottom: 7px; color: #607452; font-size: 12px; }
.security-editor-form .el-input__wrapper { min-height: 40px; background: #fcfdf7; box-shadow: 0 0 0 1px #dfe5d7 inset; }.security-editor-form .el-input__inner { color: #49623f; font-size: 12px; }
.security-code-row { display: flex; align-items: center; gap: 10px; width: 100%; min-width: 0; }.security-code-row .el-input { flex: 1; min-width: 0; }.security-send-code.el-button { height: 40px; padding: 0 13px; color: #6c835a; border-color: #dce5d2; background: #f1f5e9; font-size: 11px; }
.security-development-code { padding: 12px 14px; border: 1px solid #eee1bd; border-radius: 6px; background: #fff9eb; color: #9c8554; font-size: 11px; line-height: 1.8; }.security-development-code strong { letter-spacing: 2px; }.security-development-code span { display: block; margin-top: 3px; }
.security-code-message, .security-delete-phone { color: #8f9c81; font-size: 11px; line-height: 1.8; }.security-confirm-item .el-checkbox { height: auto; align-items: flex-start; }.security-confirm-item .el-checkbox__input { margin-top: 4px; }.security-confirm-item .el-checkbox__label { white-space: normal; color: #949b88; font-size: 11px; line-height: 1.9; }
.security-form-error { color: #b86e57; font-size: 12px; line-height: 1.8; }.security-editor-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 25px; }.security-editor-actions .el-button { min-width: 84px; height: 38px; margin: 0; font-size: 12px; }.security-delete-confirm.el-button { --el-button-bg-color: #bb765e; --el-button-border-color: #bb765e; }
@media (max-width: 480px) { .security-editor-dialog.el-dialog { padding: 22px 19px; }.security-send-code.el-button { padding: 0 10px; } }
</style>
