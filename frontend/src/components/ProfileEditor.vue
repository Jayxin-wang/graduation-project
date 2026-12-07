<!--
个人资料编辑弹窗：使用 Element Plus 表单校验，支持头像、昵称、性别、生日、省市与签名。
form 是临时草稿；点击保存并由后端提交成功后，才更新共享展示资料。
昵称、性别、生日、地区、签名保存到 MySQL users，头像由后端保存图片并记录地址。
-->
<script setup>
import { computed, nextTick, reactive, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import { displayUser as user, saveProfile, hasLegacyProfile, profileMigrationError } from '../stores/profile.js';
import { authErrorMessage } from '../api/auth.js';
import { prepareAvatar } from '../utils/avatar.js';
import RegionPicker from './RegionPicker.vue';

// Vue 的 v-model 契约：父级传 modelValue，子级发 update:modelValue 通知开关变化。
const props = defineProps({ modelValue: Boolean });
const emit = defineEmits(['update:modelValue']);
const visible = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) });
const formRef = ref();
const fileInput = ref();
const saving = ref(false);
const imageBusy = ref(false);
// 弹窗草稿与正式展示资料分离，取消时直接关闭，不覆盖已保存的数据。
const form = reactive({ nickname: '', avatarUrl: '', gender: 'secret', birthday: '', region: '', signature: '' });
// 记录打开弹窗时的账号；imageTask 防止较慢的旧图片任务覆盖新选择。
let ownerId;
let imageTask = 0;

// 使用本地日期，不用 UTC 转换，避免在午夜附近误判生日。
function isDisabledBirthday(date) {
  const today = new Date();
  today.setHours(23, 59, 59, 999);
  return date > today || date.getFullYear() < 1900;
}
// 校验规则由 el-form 在失焦、选择变化或提交时执行；服务端接口仍需独立校验。
const rules = {
  nickname: [{ validator: (rule, value, done) => {
    const length = Array.from(value.trim()).length;
    done(length < 1 || length > 20 ? new Error('昵称需为 1 至 20 个字，不能只填写空格') : undefined);
  }, trigger: 'blur' }],
  birthday: [{ validator: (rule, value, done) => {
    if (!value) return done();
    const date = new Date(value + 'T00:00:00');
    done(Number.isNaN(date.getTime()) || isDisabledBirthday(date) ? new Error('请选择有效的生日，不能晚于今天') : undefined);
  }, trigger: 'change' }],
  region: [{ max: 50, message: '地区最多填写 50 个字', trigger: 'blur' }],
  signature: [{ max: 80, message: '个性签名最多填写 80 个字', trigger: 'blur' }]
};

// 每次打开都复制已保存的资料；取消编辑不会改动页面上的正式展示状态。
watch(() => props.modelValue, async open => {
  imageTask += 1;
  imageBusy.value = false;
  if (!open) return;
  ownerId = user.value?.id;
  Object.assign(form, {
    nickname: user.value?.nickname || '',
    avatarUrl: user.value?.avatarUrl || '',
    gender: user.value?.gender || 'secret',
    birthday: user.value?.birthday || '',
    region: user.value?.region || '',
    signature: user.value?.signature || ''
  });
  await nextTick();
  formRef.value?.clearValidate();
});
watch(() => user.value?.id, () => { visible.value = false; });

/** 读取并压缩图片；用任务编号丢弃关闭弹窗或再次选图后返回的旧结果。 */
async function chooseAvatar(event) {
  const file = event.target.files?.[0];
  event.target.value = ''; // 清空选择，允许用户再次选择同一张图片。
  if (!file) return;
  const task = ++imageTask;
  imageBusy.value = true;
  try {
    const avatar = await prepareAvatar(file);
    if (task === imageTask && props.modelValue) form.avatarUrl = avatar;
  } catch (error) {
    if (task === imageTask && props.modelValue) ElMessage.error(error.message);
  } finally {
    if (task === imageTask) imageBusy.value = false;
  }
}

/** 等待校验通过 → 按原账号保存 → 关闭弹窗；保存失败则保留填写内容。 */
async function save() {
  if (saving.value || imageBusy.value) return;
  const valid = await formRef.value?.validate().catch(() => false);
  if (!valid) return;
  saving.value = true;
  try {
    await saveProfile(ownerId, { ...form });
    visible.value = false;
    ElMessage.success('个人资料已保存');
  } catch (error) {
    ElMessage.error(error.isAxiosError ? authErrorMessage(error) : error.message);
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <!-- 只有资料编辑使用弹窗，个人中心仍然是独立页面。 -->
  <el-config-provider :locale="zhCn">
  <el-dialog v-model="visible" title="编辑个人资料" class="profile-editor-dialog" width="580px"
    :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving" destroy-on-close append-to-body align-center>
    <p class="profile-editor-intro">添一点关于你的细节，让禾风集更了解你。</p>
    <el-form ref="formRef" :model="form" :rules="rules" :disabled="saving" label-position="top"
      class="profile-editor-form" @submit.prevent="save">
      <div class="profile-editor-avatar-row">
        <button type="button" class="profile-editor-avatar-button" aria-label="选择头像"
          :disabled="imageBusy || saving" @click="fileInput?.click()">
          <el-avatar :size="76" :src="form.avatarUrl || undefined">{{ form.nickname.trim().slice(0, 1) || '禾' }}</el-avatar>
          <span class="profile-editor-camera" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none"><path d="M8 6l1.5-2h5L16 6h4v14H4V6h4Z" /><circle cx="12" cy="12.5" r="3.5" /></svg>
          </span>
        </button>
        <div class="profile-editor-avatar-help">
          <strong>个人头像</strong>
          <div class="profile-editor-avatar-actions">
            <button type="button" :disabled="imageBusy || saving" @click="fileInput?.click()">{{ imageBusy ? '正在处理…' : '更换头像' }}</button>
            <button v-if="form.avatarUrl" type="button" :disabled="imageBusy || saving" @click="form.avatarUrl = ''">恢复默认</button>
          </div>
          <p>支持 JPG、PNG、WebP，图片不超过 5MB</p>
        </div>
        <input ref="fileInput" class="visually-hidden profile-editor-file" type="file" accept="image/jpeg,image/png,image/webp" tabindex="-1" @change="chooseAvatar" />
      </div>

      <el-form-item label="昵称" prop="nickname" required>
        <el-input v-model="form.nickname" placeholder="给自己取一个喜欢的昵称" maxlength="20" show-word-limit autocomplete="nickname" />
      </el-form-item>
      <div class="profile-editor-grid">
        <el-form-item label="性别" prop="gender">
          <el-radio-group v-model="form.gender" aria-label="性别">
            <el-radio value="secret">保密</el-radio><el-radio value="male">男</el-radio><el-radio value="female">女</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="生日" prop="birthday">
          <el-date-picker v-model="form.birthday" type="date" placeholder="选择生日（选填）"
            format="YYYY-MM-DD" value-format="YYYY-MM-DD" :disabled-date="isDisabledBirthday" :editable="false"
            popper-class="profile-birthday-picker" />
        </el-form-item>
      </div>
      <el-form-item label="所在地区" prop="region">
        <RegionPicker v-model="form.region" />
        <p class="profile-editor-field-tip">填写你所在的地区即可，不作为收货地址。</p>
      </el-form-item>
      <el-form-item label="个性签名" prop="signature">
        <el-input v-model="form.signature" type="textarea" :rows="3" maxlength="80" show-word-limit
          placeholder="写下一句话，分享你的生活态度（选填）" resize="none" />
      </el-form-item>
      <p class="profile-editor-storage-note">{{ hasLegacyProfile ? "检测到旧版浏览器资料，保存后会同步到你的账号。" : "保存后资料会同步到账号，换浏览器登录也可查看。" }}</p>
      <p v-if="hasLegacyProfile && profileMigrationError" class="profile-editor-storage-note" role="status">旧资料尚未同步：{{ profileMigrationError }}。可点击保存修改重试。</p>
      <div class="profile-editor-footer">
        <el-button class="profile-editor-cancel" :disabled="saving" @click="visible = false">取消</el-button>
        <el-button class="profile-editor-save" type="primary" native-type="submit" :loading="saving" :disabled="imageBusy">保存修改</el-button>
      </div>
    </el-form>
  </el-dialog>
  </el-config-provider>
</template>

<style>
/* 弹窗挂在 body 下，使用专属类控制样式，避免影响登录与协议弹窗。 */
.profile-editor-dialog.el-dialog {
  --el-color-primary: #315e40;
  --el-color-primary-light-3: #688c6c;
  --el-color-primary-light-9: #f0f5eb;
  --el-border-color: #dfe5d7;
  --el-text-color-regular: #55634b;
  width: min(580px, calc(100vw - 32px));
  padding: 28px 30px 24px;
  border: 1px solid #e2e8d8;
  border-radius: 14px;
  background: #fffefa;
}
.profile-editor-dialog .el-dialog__header { padding: 0 28px 0 0; }
.profile-editor-dialog .el-dialog__title { color: #314d34; font-size: 20px; font-weight: 600; letter-spacing: 1px; }
.profile-editor-dialog .el-dialog__headerbtn { top: 15px; right: 14px; }
.profile-editor-dialog .el-dialog__body { max-height: calc(100dvh - 155px); overflow: auto; padding: 0; }
.profile-editor-intro { margin: 10px 0 0; color: #919981; font-size: 12px; line-height: 1.8; }
.profile-editor-avatar-row { display: flex; align-items: center; gap: 20px; padding: 24px 0; margin-bottom: 20px; border-bottom: 1px solid #edf0e5; }
.profile-editor-avatar-button { position: relative; padding: 0; border: 0; border-radius: 50%; background: transparent; cursor: pointer; }
.profile-editor-dialog .el-avatar { display: flex; border: 1px solid #dae5ce; color: #4c6c40; background: #edf3e5; font-size: 28px; }
.profile-editor-camera { position: absolute; bottom: 0; right: -2px; display: grid; place-items: center; width: 25px; height: 25px; border: 2px solid #fffefa; border-radius: 50%; color: white; background: #63805a; }
.profile-editor-camera svg { width: 14px; height: 14px; stroke: currentColor; stroke-width: 1.6; }
.profile-editor-avatar-help strong { color: #536247; font-size: 13px; font-weight: 500; }
.profile-editor-avatar-actions { display: flex; gap: 16px; margin-top: 8px; }
.profile-editor-avatar-actions button { padding: 0; border: 0; background: transparent; color: #416d42; font-size: 12px; cursor: pointer; }
.profile-editor-avatar-actions button:last-child:not(:first-child) { color: #9b9f90; }
.profile-editor-avatar-help p { margin: 9px 0 0; color: #a1a791; font-size: 10px; line-height: 1.7; }
.profile-editor-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 24px; }
.profile-editor-dialog .el-form-item { margin-bottom: 21px; }
.profile-editor-dialog .el-form-item__label { height: auto; margin-bottom: 8px; padding: 0; color: #58674d; font-size: 12px; line-height: 1.5; }
.profile-editor-dialog .el-input__wrapper { min-height: 40px; border-radius: 5px; background: #fff; box-shadow: 0 0 0 1px #dfe5d7 inset; }
.profile-editor-dialog .el-input__wrapper.is-focus { box-shadow: 0 0 0 1px #8da27d inset; }
.profile-editor-dialog .el-input__inner { height: 38px; padding: 0; border: 0; background: transparent; box-shadow: none; color: #4b5d43; font-size: 12px; }
.profile-editor-dialog .el-textarea__inner { padding: 11px 13px 24px; border-radius: 5px; color: #4b5d43; background: #fff; font-size: 12px; line-height: 1.8; box-shadow: 0 0 0 1px #dfe5d7 inset; }
.profile-editor-dialog .el-textarea__inner:focus { box-shadow: 0 0 0 1px #8da27d inset; }
.profile-editor-dialog .el-input__count, .profile-editor-dialog .el-textarea .el-input__count { color: #a3ab98; background: transparent; font-size: 10px; }
.profile-editor-dialog .el-radio { margin-right: 16px; height: 40px; }
.profile-editor-dialog .el-radio:last-child { margin-right: 0; }
.profile-editor-dialog .el-radio__label { padding-left: 6px; font-size: 12px; }
.profile-editor-dialog .el-date-editor.el-input { width: 100%; }
.profile-editor-field-tip { width: 100%; margin: 5px 0 0; color: #a1a790; font-size: 10px; line-height: 1.6; }
.profile-editor-storage-note { margin: 3px 0 0; padding-top: 2px; color: #9da58f; font-size: 10px; line-height: 1.8; }
.profile-editor-footer { display: flex; justify-content: flex-end; gap: 10px; padding-top: 20px; }
.profile-editor-footer .el-button { height: 38px; min-width: 88px; margin-left: 0; border-radius: 5px; font-size: 12px; }
.profile-editor-save.el-button { --el-button-bg-color: #315e40; --el-button-border-color: #315e40; --el-button-hover-bg-color: #244733; --el-button-hover-border-color: #244733; }
.profile-birthday-picker { --el-color-primary: #315e40; }
@media (max-width: 560px) {
  .profile-editor-dialog.el-dialog { padding: 24px 20px 20px; }
  .profile-editor-grid { grid-template-columns: 1fr; gap: 0; }
  .profile-editor-avatar-row { gap: 16px; }
  .profile-editor-avatar-help p { max-width: 185px; }
}
</style>
