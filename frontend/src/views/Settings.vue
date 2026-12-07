<!-- 独立设置页：资料编辑复用已有组件，安全操作由专用表单和后端接口处理。 -->
<script setup>
import { computed, nextTick, onMounted, reactive, ref, shallowReactive, watch } from 'vue';
import { RouterLink, useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import AccountMenu from '../components/AccountMenu.vue';
import AccountIcon from '../components/AccountIcon.vue';
import ProfileEditor from '../components/ProfileEditor.vue';
import SecurityEditor from '../components/SecurityEditor.vue';
import FarmerApplicationImage from '../components/FarmerApplicationImage.vue';
import FarmerServiceAgreement from '../components/FarmerServiceAgreement.vue';
import { displayUser as user } from '../stores/profile.js';
import { logoutSession } from '../stores/session.js';
import { setCurrentAdmin } from '../stores/admin.js';
import { announceIdentityChange } from '../stores/identitySync.js';
import { authErrorMessage } from '../api/auth.js';
import { farmerApi } from '../api/farmer.js';
import { isCertifiedFarmer, farmerResultTitle, farmerResultType } from '../utils/farmer-status.js';
import { latestFarmerApplication as farmerApplication, farmerApplicationLoading, farmerApplicationError,
  farmerApplicationImageLimit, refreshFarmerApplication, acceptFarmerApplication } from '../stores/farmerApplication.js';

const route = useRoute();
const router = useRouter();
const profileOpen = ref(false);
const securityAction = ref('');
const loggingOut = ref(false);
const section = computed(() => route.query.section === 'security' ? 'security' : 'profile');
const phone = computed(() => user.value?.phone?.replace(/^([0-9]{3})[0-9]{4}([0-9]{4})$/, '$1****$2') || '');
const email = computed(() => user.value?.email?.replace(/^(.{1,2})[^@]*(@.*)$/, '$1***$2') || '尚未绑定');
const rows = computed(() => [
  { key: 'phone', icon: 'phone', title: '登录手机号', text: phone.value, hint: '更换手机号后，使用新号码登录', action: '修改' },
  { key: 'password', icon: 'lock', title: '登录密码', text: '已设置', hint: '定期更换密码，让账号多一份安心', action: '修改' },
  { key: 'email', icon: 'mail', title: '邮箱绑定', text: email.value, hint: '验证邮箱后保存到你的账号', action: user.value?.email ? '更换' : '去绑定' },
  { key: 'delete', icon: 'trash', title: '注销账号', text: '', hint: '永久删除账号及相关个人数据，请谨慎操作', action: '申请注销' }
]);
const farmerApplyOpen = ref(false), farmerApplyBusy = ref(false), farmerApplyFormRef = ref();
// 阅读弹窗和同意勾选分别管理；阅读协议不会自动同意，重新申请时必须重新勾选。
const farmerAgreementOpen = ref(false), farmerAgreementAccepted = ref(false);
const farmerApplyForm = reactive({ applicantName: '', contactPhone: '', villageTown: '', baseName: '', baseAddress: '', productTypes: '', baseIntro: '', identityImages: [], baseImages: [], applicationNote: '' });
// 已上传地址和待上传 File 分开保存；每类最多 8 张。关闭申请窗口时清空临时 File。
const farmerImageFiles = shallowReactive({ identityImages: [], baseImages: [] });
const farmerImageChecking = reactive({ identityImages: false, baseImages: false });
const checkingFarmerImages = computed(() => Object.values(farmerImageChecking).some(Boolean));
const farmerImageSections = [
  { key: 'identityImages', label: '身份及经营材料证明', title: '身份及经营材料证明（开发阶段可不填）', tip: '可添加身份证明、营业执照、经营资质或基地承包证明等相关材料图片，开发阶段可不上传。' },
  { key: 'baseImages', label: '基地实拍图片', title: '基地实拍图片', tip: '至少添加 1 张，可添加基地环境、种养过程、产品实拍等多角度照片。', required: true }
];
const farmerSubmitText = ref('提交申请');
let applicationOwnerId;
function validateApplicationImages(key, required) {
  return (rule, value, done) => {
    const urls = Array.isArray(value) ? value : [];
    const count = urls.length + farmerImageFiles[key].length;
    if (!count && required) return done(new Error('请至少添加一张基地实拍图片'));
    if (count > 8) return done(new Error('每类材料最多添加 8 张图片'));
    for (const url of urls) {
      if (/^\/api\/farmer-images\/[1-9][0-9]*-[0-9a-f-]{36}\.jpg$/.test(url)) continue;
      try {
        const parsed = new URL(url);
        if (['http:', 'https:'].includes(parsed.protocol) && !parsed.username && !parsed.password) continue;
      } catch { /* 在下方显示统一的图片提示。 */ }
      return done(new Error('请选择本地图片，或添加完整的 http/https 图片链接'));
    }
    done();
  };
}
const farmerApplyRules = {
  applicantName: [{ required: true, whitespace: true, message: '请填写申请人姓名', trigger: 'blur' }],
  contactPhone: [{ required: true, pattern: /^1[0-9]{10}$/, message: '请输入正确的手机号', trigger: 'blur' }],
  villageTown: [{ required: true, whitespace: true, message: '请填写所在村镇', trigger: 'blur' }],
  baseName: [{ required: true, whitespace: true, message: '请填写种植基地名称', trigger: 'blur' }],
  baseAddress: [{ required: true, whitespace: true, message: '请填写基地地址', trigger: 'blur' }],
  productTypes: [{ required: true, whitespace: true, message: '请填写农产品类型', trigger: 'blur' }],
  baseIntro: [{ required: true, whitespace: true, message: '请填写基地简介', trigger: 'blur' }],
  ...Object.fromEntries(farmerImageSections.map(({ key, required }) => [key, [{ required: !!required, validator: validateApplicationImages(key, required), trigger: 'blur' }]])),
  applicationNote: [{ required: true, whitespace: true, message: '请填写申请说明', trigger: 'blur' }]
};
const farmerReviewTitle = computed(() => farmerResultTitle(farmerApplication.value?.status));
const isFarmer = computed(() => isCertifiedFarmer(user.value));
const farmerIdentityBusy = ref(false);
/** 先说明影响，确认后只打开验证表单；实际变更由安全弹窗在密码与验证码通过后提交。 */
async function withdrawFarmerIdentity() {
  if (farmerIdentityBusy.value || !isFarmer.value) return;
  const ownerId = user.value.id;
  farmerIdentityBusy.value = true;
  try {
    await ElMessageBox.confirm('放弃后将恢复为普通用户，自己的商品会下架，农户管理面板将关闭。个人资料、申请和订单记录会保留，仍可正常购物，之后也能重新申请入驻。',
      '确认放弃农户身份？', { confirmButtonText: '继续验证', cancelButtonText: '保留身份', type: 'warning', closeOnClickModal: false });
    if (user.value?.id !== ownerId) throw new Error('登录账号已变化，请刷新页面后重试');
    if (!isFarmer.value) throw new Error('农户身份已变化，请刷新页面后重试');
    securityAction.value = 'withdraw';
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(authErrorMessage(error));
  } finally { farmerIdentityBusy.value = false; }
}
const farmerReviewTime = computed(() => farmerApplication.value?.reviewedAt
  ? new Date(farmerApplication.value.reviewedAt).toLocaleString('zh-CN', { hour12: false }) : '');
function loadFarmerApplication() { return refreshFarmerApplication().catch(() => {}); }
function openFarmerApply() {
  const ownerId = user.value?.id;
  if (!ownerId) return;
  farmerAgreementAccepted.value = false;
  farmerAgreementOpen.value = false;
  applicationOwnerId = user.value?.id;
  releaseApplicationFiles();
  const application = farmerApplication.value || {};
  Object.assign(farmerApplyForm, {
    applicantName: application.applicantName || user.value?.nickname || '',
    contactPhone: application.contactPhone || user.value?.farmerContact || user.value?.phone || '',
    villageTown: application.villageTown || '',
    baseName: application.baseName || user.value?.farmerName || '',
    baseAddress: application.baseAddress || '',
    productTypes: application.productTypes || '',
    baseIntro: application.baseIntro || user.value?.farmerIntro || '',
    // 旧申请里单独上传的运营材料也放入同一个区域，避免重新申请时遗漏旧图片。
    identityImages: [...new Set([
      ...applicationImages(application, 'identityImages', 'identityImage'),
      ...applicationImages(application, 'operationImages')
    ])],
    baseImages: applicationImages(application, 'baseImages', 'baseImage'),
    applicationNote: application.applicationNote || ''
  });
  farmerApplyOpen.value = true;
}
// 历史申请只有一个图片地址，也会按单张图片恢复到新版图片列表。
function applicationImages(application, key, legacyKey) {
  if (Array.isArray(application[key])) return [...application[key]];
  return legacyKey && application[legacyKey] ? [application[legacyKey]] : [];
}
async function submitFarmerApply() {
  if (farmerApplyBusy.value || checkingFarmerImages.value) return;
  // 在表单校验和图片上传前拦截，避免未同意协议就发送申请或上传材料。
  if (!farmerAgreementAccepted.value) return void ElMessage.warning('请先阅读并同意《禾风集农户入驻服务协议》');
  const ownerId = applicationOwnerId;
  farmerApplyBusy.value = true;
  try {
    // 未完成升级时保留表单，不把多张图片发送给旧的单图接口。
    if (!farmerApplicationImageLimit.value) {
      await loadFarmerApplication();
      if (!farmerApplicationImageLimit.value) throw new Error('多图申请接口尚未启用，请先升级农户数据库并重启后端，再重试提交');
    }
    if (!(await farmerApplyFormRef.value?.validate().catch(() => false))) return;
    assertApplicationOwner(ownerId);
    // 每张上传成功后立即保存地址并移出待上传队列。中途失败重试时保留已完成的图片。
    for (const { key, label } of farmerImageSections) {
      while (farmerImageFiles[key].length) {
        farmerSubmitText.value = `正在上传${label}（${farmerApplyForm[key].length + 1}）…`;
        assertApplicationOwner(ownerId);
        const result = await farmerApi.uploadApplicationImage(farmerImageFiles[key][0]);
        assertApplicationOwner(ownerId);
        farmerApplyForm[key].push(result.url);
        farmerImageFiles[key] = farmerImageFiles[key].slice(1);
      }
    }
    farmerSubmitText.value = '正在提交…';
    const result = await farmerApi.apply({ ...farmerApplyForm, agreed: farmerAgreementAccepted.value });
    assertApplicationOwner(ownerId);
    acceptFarmerApplication(ownerId, result.application);
    farmerApplyOpen.value = false;
    ElMessage.success('农户入驻申请已提交，请等待管理员审核');
  } catch (error) {
    ElMessage.error(error.isAxiosError ? authErrorMessage(error) : error.message);
  } finally {
    farmerApplyBusy.value = false;
    farmerSubmitText.value = '提交申请';
  }
}
function assertApplicationOwner(ownerId) {
  if (!ownerId || user.value?.id !== ownerId || applicationOwnerId !== ownerId) {
    throw new Error('登录账号已变化，请重新打开农户申请表');
  }
}
async function validateImageField(key) {
  await nextTick(); // 等 v-model 同步完文件/地址再校验，移除图片时也能及时更新必填提示。
  farmerApplyFormRef.value?.validateField(key).catch(() => {});
}
function releaseApplicationFiles() {
  for (const { key } of farmerImageSections) {
    farmerImageFiles[key] = [];
    farmerImageChecking[key] = false;
  }
}
watch(farmerApplyOpen, open => {
  if (!open) {
    farmerAgreementOpen.value = false;
    farmerAgreementAccepted.value = false;
  }
});
watch(() => user.value?.id, () => {
  farmerApplyOpen.value = false;
  releaseApplicationFiles();
});
onMounted(loadFarmerApplication);
async function logout() {
  if (loggingOut.value) return;
  try { await ElMessageBox.confirm('确定退出当前账号吗？', '退出登录', { confirmButtonText: '退出登录', cancelButtonText: '再逛一会儿', type: 'info' }); }
  catch { return; }
  loggingOut.value = true;
  try {
    await logoutSession(); setCurrentAdmin(null); announceIdentityChange();
    await router.replace({ name: 'mall' }); ElMessage.success('已退出登录');
  } catch (error) { ElMessage.error(authErrorMessage(error)); }
  finally { loggingOut.value = false; }
}
</script>

<template>
  <div class="settings-page">
    <div class="settings-announcement">顺时而食 · 把田野的好时节带回家</div>
    <header class="settings-header">
      <!-- 品牌区域仅用于展示；返回商城使用右侧的“继续逛商城”入口。 -->
      <div class="brand">
        <span class="brand-symbol" aria-hidden="true"><svg viewBox="0 0 40 40" fill="none"><path d="M20 34V15m0 8c-7 0-11-4-11-10 6 0 10 3 11 8m0-2c0-7 4-12 11-13 0 7-4 12-11 13Zm-7 15c1-5 4-8 7-10 3 2 6 5 7 10" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" /></svg></span>
        <span class="brand-name">禾风集<span>HE FENG JI</span></span>
      </div>
      <div class="settings-header-actions"><RouterLink :to="{ name: 'mall' }">继续逛商城 ↗</RouterLink><AccountMenu /></div>
    </header>
    <main class="settings-main">
      <nav class="settings-breadcrumb" aria-label="面包屑导航"><RouterLink :to="{ name: 'mall' }">商城首页</RouterLink><span>/</span><span>设置</span></nav>
      <div class="settings-title"><div><p>YOUR LITTLE CORNER</p><h1>设置</h1></div><span>照顾好生活，也照顾好你的账号。</span></div>
      <div class="settings-layout">
        <aside class="settings-sidebar">
          <div class="settings-user"><el-avatar :size="58" :src="user?.avatarUrl || ''">{{ user?.nickname?.slice(0, 1) || '禾' }}</el-avatar><strong>{{ user?.nickname }}</strong><span>{{ phone }}</span></div>
          <nav aria-label="设置分类">
            <RouterLink :to="{ name: 'settings' }" :class="{ active: section === 'profile' }" :aria-current="section === 'profile' ? 'page' : undefined"><AccountIcon name="profile" />个人资料<span>→</span></RouterLink>
            <RouterLink :to="{ name: 'settings', query: { section: 'security' } }" :class="{ active: section === 'security' }" :aria-current="section === 'security' ? 'page' : undefined"><AccountIcon name="shield" />账号安全<span>→</span></RouterLink>
          </nav>
          <RouterLink :to="{ name: 'account' }" class="settings-return">返回个人中心 ↗</RouterLink>
        </aside>
        <section v-if="section === 'profile'" class="settings-card" aria-labelledby="settings-profile-title">
          <div class="settings-card-heading"><span class="settings-section-icon"><AccountIcon name="profile" /></span><div><h2 id="settings-profile-title">个人资料</h2><p>添一点关于你的细节，让相遇更亲切。</p></div></div>
          <div class="settings-profile-preview">
            <el-avatar :size="84" :src="user?.avatarUrl || ''">{{ user?.nickname?.slice(0, 1) || '禾' }}</el-avatar>
            <div><h3>{{ user?.nickname }}</h3><p>{{ user?.signature || '认真生活，好好吃饭。' }}</p><span>{{ user?.region || '还没有填写所在地区' }}</span></div>
          </div>
          <dl class="settings-profile-details"><div><dt>性别</dt><dd>{{ ({ male: '男', female: '女', secret: '保密' })[user?.gender] || '保密' }}</dd></div><div><dt>生日</dt><dd>{{ user?.birthday || '尚未填写' }}</dd></div></dl>
          <p class="settings-profile-note">你可以修改头像、昵称、性别、生日、所在地区和个性签名。</p>
          <el-button class="settings-primary" type="primary" @click="profileOpen = true">编辑个人资料 <span aria-hidden="true">↗</span></el-button>
          <div class="farmer-apply-panel">
            <div><span>FARMER PLAN</span><h3>{{ isFarmer ? '我的农户身份' : '申请成为禾风集农户' }}</h3><p v-if="isFarmer">你已通过审核，可以进入农户管理面板维护自己的商品。</p><p v-else-if="farmerApplication?.status === 'PENDING'">你的申请正在审核中，管理员通过后，下一次登录会自动进入农户管理面板。</p><p v-else-if="farmerApplication?.status === 'REJECTED'">上次申请未通过：{{ farmerApplication.reviewNote || '请补充资料后重新提交。' }}</p><p v-else-if="farmerApplication?.status === 'REVOKED'">农户身份已被撤销：{{ farmerApplication.reviewNote }}</p><p v-else-if="farmerApplication?.status === 'WITHDRAWN'">你已主动放弃农户身份，仍可正常购物，也可以重新申请入驻。</p><p v-else>填写申请人、基地、产品类型和图片等资料，审核通过后即可发布自己的农产品。</p></div>
            <div v-if="isFarmer" class="farmer-identity-actions">
              <RouterLink :to="{ name: 'farmer' }" class="farmer-apply-button">进入管理面板 ↗</RouterLink>
              <el-button link type="danger" :loading="farmerIdentityBusy" @click="withdrawFarmerIdentity">放弃农户身份</el-button>
            </div>
            <button v-else-if="farmerApplication?.status !== 'PENDING'" type="button" class="farmer-apply-button" @click="openFarmerApply">{{ farmerApplication ? '重新申请 ↗' : '申请入驻 ↗' }}</button>
            <span v-else class="farmer-apply-status">审核中</span>
          </div>
          <!-- 审核意见保留在页面上，关闭全站通知也可以随时回来查看。 -->
          <el-alert v-if="farmerApplication" :title="farmerReviewTitle" :closable="false" show-icon
            :type="farmerResultType(farmerApplication.status)"
            class="farmer-review-result">
            <template #default>
              <p v-if="farmerApplication.status === 'REJECTED'">审核意见：{{ farmerApplication.reviewNote || '请补充资料后重新提交。' }}</p>
              <p v-else-if="farmerApplication.status === 'APPROVED'">你已成为认证农户，可以进入农户管理面板维护商品。{{ farmerApplication.reviewNote ? '审核意见：' + farmerApplication.reviewNote : '' }}</p>
              <p v-else-if="farmerApplication.status === 'REVOKED'">驳回原因：{{ farmerApplication.reviewNote }}。如需恢复农户身份，请修改资料后重新申请。</p>
              <p v-else-if="farmerApplication.status === 'WITHDRAWN'">{{ farmerApplication.reviewNote }} 之后仍可重新申请入驻，审核通过后恢复农户身份。</p>
              <p v-else>申请已提交，请等待管理员审核。结果更新后会在站内通知你。</p>
              <small v-if="farmerReviewTime">处理时间：{{ farmerReviewTime }}</small>
            </template>
          </el-alert>
          <div class="farmer-review-refresh">
            <span v-if="farmerApplicationError" role="alert">{{ farmerApplicationError }}</span>
            <span v-else>在线时每 15 秒检查审核结果，返回页面时也会更新。</span>
            <el-button link :loading="farmerApplicationLoading" @click="loadFarmerApplication">刷新审核状态</el-button>
          </div>
        </section>
        <section v-else class="settings-card" aria-labelledby="settings-security-title">
          <div class="settings-card-heading"><span class="settings-section-icon"><AccountIcon name="shield" /></span><div><h2 id="settings-security-title">账号安全</h2><p>每一份安心，都从妥善保管账号开始。</p></div></div>
          <div class="settings-security-list">
            <div v-for="row in rows" :key="row.key" class="settings-security-row" :class="{ 'is-danger': row.key === 'delete' }">
              <AccountIcon :name="row.icon" /><div class="settings-row-copy"><div><h3>{{ row.title }}</h3><span v-if="row.text">{{ row.text }}</span></div><p>{{ row.hint }}</p></div>
              <button type="button" :data-security-action="row.key" @click="securityAction = row.key">{{ row.action }}<span aria-hidden="true">↗</span></button>
            </div>
          </div>
          <div class="settings-logout"><p>暂时离开，也期待下次相遇。</p><el-button :loading="loggingOut" class="settings-logout-button" @click="logout"><AccountIcon name="logout" />退出登录</el-button></div>
        </section>
      </div>
    </main>
    <footer class="settings-footer">禾风集 <span>·</span> 顺时而食，向新而生</footer>
    <ProfileEditor v-model="profileOpen" />
    <el-dialog v-model="farmerApplyOpen" title="申请成为农户" width="760px" top="4vh" class="farmer-apply-dialog" :style="{ maxWidth: 'calc(100vw - 32px)' }" :close-on-click-modal="false"
      :close-on-press-escape="!farmerApplyBusy" :show-close="!farmerApplyBusy" destroy-on-close @closed="releaseApplicationFiles">
      <el-form ref="farmerApplyFormRef" :model="farmerApplyForm" :rules="farmerApplyRules" :disabled="farmerApplyBusy" label-position="top" @submit.prevent="submitFarmerApply">
        <el-alert v-if="!farmerApplicationLoading && !farmerApplicationImageLimit" class="farmer-multi-image-upgrade"
          type="warning" :closable="false" show-icon title="多图申请需要先升级数据库并重启后端，当前填写的资料可以继续编辑。" />
        <div class="farmer-apply-grid">
          <el-form-item label="申请人姓名" prop="applicantName"><el-input v-model="farmerApplyForm.applicantName" maxlength="80" placeholder="请填写真实姓名" /></el-form-item>
          <el-form-item label="联系电话" prop="contactPhone"><el-input v-model="farmerApplyForm.contactPhone" maxlength="11" placeholder="请填写手机号" /></el-form-item>
          <el-form-item label="所在村镇" prop="villageTown"><el-input v-model="farmerApplyForm.villageTown" maxlength="120" placeholder="例如：四川省成都市某某镇" /></el-form-item>
          <el-form-item label="种植基地名称" prop="baseName"><el-input v-model="farmerApplyForm.baseName" maxlength="120" placeholder="例如：王家生态农场" /></el-form-item>
        </div>
        <el-form-item label="基地地址" prop="baseAddress"><el-input v-model="farmerApplyForm.baseAddress" maxlength="200" placeholder="请填写基地的详细地址" /></el-form-item>
        <el-form-item label="农产品类型" prop="productTypes"><el-input v-model="farmerApplyForm.productTypes" maxlength="200" placeholder="例如：蔬菜、水果、茶叶、蜂蜜" /></el-form-item>
        <el-form-item label="基地简介" prop="baseIntro"><el-input v-model="farmerApplyForm.baseIntro" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="介绍种植方式、规模、采收时间等信息" /></el-form-item>
        <el-form-item v-for="imageSection in farmerImageSections" :key="imageSection.key"
          :label="imageSection.title" :prop="imageSection.key">
          <FarmerApplicationImage v-model="farmerApplyForm[imageSection.key]" v-model:files="farmerImageFiles[imageSection.key]"
            :label="imageSection.label" :disabled="farmerApplyBusy" @change="validateImageField(imageSection.key)"
            @checking="farmerImageChecking[imageSection.key] = $event" />
          <p class="farmer-apply-field-tip">{{ imageSection.tip }}每类最多 8 张，提交申请时统一上传。</p>
        </el-form-item>
        <el-form-item label="申请说明" prop="applicationNote"><el-input v-model="farmerApplyForm.applicationNote" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="说明申请入驻的原因、合作想法或其他补充信息" /></el-form-item>
        <div class="farmer-apply-dialog-footer">
          <div class="farmer-apply-agreement">
            <el-checkbox v-model="farmerAgreementAccepted" aria-label="同意禾风集农户入驻服务协议">
              我已仔细阅读并同意<button type="button" class="farmer-apply-agreement-link"
                @click.stop.prevent="farmerAgreementOpen = true">《禾风集农户入驻服务协议》</button>，承诺所提交入驻资料真实有效，自愿遵守平台所有管理规则。
            </el-checkbox>
          </div>
          <div class="farmer-apply-dialog-actions">
            <el-button @click="farmerApplyOpen = false">取消</el-button>
            <el-button type="primary" native-type="submit" :loading="farmerApplyBusy"
              :disabled="checkingFarmerImages || !farmerAgreementAccepted">{{ checkingFarmerImages ? '正在检查图片…' : farmerSubmitText }}</el-button>
          </div>
        </div>
      </el-form>
    </el-dialog>
    <FarmerServiceAgreement v-model="farmerAgreementOpen" />
    <SecurityEditor v-model="securityAction" />
  </div>
</template>

<style scoped>
.settings-page { min-height: 100dvh; display: flex; flex-direction: column; background: #f7f8f2; }
.settings-announcement { padding: 7px 16px; background: #eef2e6; text-align: center; color: #7e8e6d; font-size: 11px; letter-spacing: 2px; }
.settings-header { min-height: 89px; display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 18px max(6.2%, calc((100vw - 1180px) / 2)); border-bottom: 1px solid var(--line); background: #fcfcf8; }
.settings-header-actions { display: flex; align-items: center; gap: 30px; }
.settings-header-actions > a { color: #6f7d62; font-size: 12px; }
.settings-main { flex: 1; width: 100%; max-width: 1180px; margin: 0 auto; padding: 25px 24px 65px; }
.settings-breadcrumb { display: flex; gap: 12px; color: #8b9283; font-size: 11px; }
.settings-title { display: flex; justify-content: space-between; align-items: flex-end; gap: 20px; margin: 29px 0; }
.settings-title p { margin: 0 0 9px; font-size: 9px; color: #889a74; letter-spacing: 2.5px; }
.settings-title h1 { margin: 0; color: #2b482f; font-size: 28px; font-weight: 600; letter-spacing: 2px; }
.settings-title > span { color: #8c9583; font-size: 12px; }
.settings-layout { display: grid; grid-template-columns: 240px minmax(0, 1fr); gap: 24px; align-items: start; }
.settings-sidebar { padding: 28px 16px 22px; border: 1px solid #dfe7d6; border-radius: 12px; background: #f0f4e8; }
.settings-user { display: flex; flex-direction: column; align-items: center; gap: 10px; margin-bottom: 28px; min-width: 0; }
.settings-page :deep(.el-avatar) { flex-shrink: 0; color: #5a7550; background: #e2ead5; border: 3px solid #fcfdf7; font-family: var(--font); font-size: 24px; }
.settings-user strong { max-width: 100%; color: #3c5635; font-size: 15px; font-weight: 500; overflow-wrap: anywhere; }
.settings-user > span { color: #92a081; font-size: 11px; }
.settings-sidebar nav { display: flex; flex-direction: column; gap: 8px; }
.settings-sidebar nav a { display: flex; align-items: center; gap: 12px; padding: 15px; border-radius: 7px; font-size: 13px; color: #7a896e; }
.settings-sidebar nav a.active { background: #fffef8; box-shadow: 0 3px 12px #485a2410; color: #3e613a; }
.settings-sidebar nav svg { width: 19px; height: 19px; }.settings-sidebar nav a span { margin-left: auto; color: #a2af91; }
.settings-return { display: block; margin: 27px 15px 0; color: #8e9b7e; font-size: 11px; }
.settings-card { min-width: 0; min-height: 460px; padding: 30px 34px; border: 1px solid #e0e6d8; border-radius: 12px; background: #fffefa; }
.settings-card-heading { display: flex; align-items: center; gap: 14px; padding-bottom: 24px; border-bottom: 1px solid #edf0e4; }
.settings-section-icon { display: grid; place-items: center; width: 42px; height: 42px; border-radius: 10px; background: #f1f5e9; color: #809767; }.settings-section-icon svg { width: 23px; height: 23px; }
.settings-card-heading h2 { margin: 0 0 7px; color: #3c5635; font-size: 18px; font-weight: 500; }.settings-card-heading p { margin: 0; color: #9aa18f; font-size: 11px; line-height: 1.6; }
.settings-profile-preview { display: flex; align-items: center; gap: 23px; margin: 29px 0; }.settings-profile-preview > div { min-width: 0; }
.settings-profile-preview h3 { margin: 0 0 10px; font-size: 18px; color: #3d5637; font-weight: 500; overflow-wrap: anywhere; }.settings-profile-preview p { margin: 0 0 9px; color: #87947b; font-size: 12px; line-height: 1.7; overflow-wrap: anywhere; }.settings-profile-preview div > span { color: #a1aa96; font-size: 11px; }
.settings-profile-details { display: flex; gap: 70px; padding-bottom: 23px; border-bottom: 1px solid #edf0e4; }.settings-profile-details > div { display: flex; gap: 20px; font-size: 12px; }.settings-profile-details dt { color: #a1aa96; }.settings-profile-details dd { margin: 0; color: #64765a; }
.settings-profile-note { margin: 23px 0 18px; color: #929e85; font-size: 11px; line-height: 1.8; }
.settings-primary.el-button { height: 41px; padding: 0 22px; --el-button-bg-color: #315e40; --el-button-border-color: #315e40; --el-button-hover-bg-color: #426f4d; --el-button-hover-border-color: #426f4d; font-size: 12px; }.settings-primary span[aria-hidden] { margin-left: 28px; }
.settings-security-row { display: flex; align-items: center; gap: 18px; padding: 24px 0; border-bottom: 1px solid #edf0e4; }.settings-security-row > svg { flex-shrink: 0; width: 22px; height: 22px; color: #9bad87; }
.settings-row-copy { flex: 1; min-width: 0; }.settings-row-copy > div { display: flex; align-items: center; flex-wrap: wrap; gap: 10px 18px; }.settings-row-copy h3 { margin: 0; color: #506346; font-size: 13px; font-weight: 500; }.settings-row-copy span { color: #9ca68f; font-size: 11px; overflow-wrap: anywhere; }.settings-row-copy p { margin: 9px 0 0; color: #a2aa98; font-size: 10px; line-height: 1.7; }
.settings-security-row > button { display: flex; align-items: center; flex-shrink: 0; gap: 16px; border: 0; padding: 8px 0 8px 8px; background: transparent; color: #73905e; font-size: 11px; cursor: pointer; }.settings-security-row.is-danger > button { color: #b4836e; }
.settings-logout { display: flex; align-items: center; justify-content: space-between; gap: 15px; padding-top: 27px; }.settings-logout p { color: #a0a895; font-size: 11px; }.settings-logout-button.el-button { height: 36px; padding: 0 15px; border-color: #dfe6d7; color: #7f8e72; background: transparent; font-size: 11px; }.settings-logout-button svg { width: 16px; height: 16px; margin-right: 8px; }
.settings-footer { min-height: 64px; padding: 23px; border-top: 1px solid #e5e9dc; color: #919c84; font-size: 11px; text-align: center; }.settings-footer span { padding: 0 8px; }
.farmer-apply-panel { display: flex; align-items: center; justify-content: space-between; gap: 20px; margin-top: 29px; padding: 19px 20px; border: 1px solid #dfe8d5; border-radius: 7px; background: #f7faf2; }.farmer-apply-panel > div { min-width: 0; }.farmer-apply-panel > div > span { color: #9aab8b; font-size: 9px; letter-spacing: 1.8px; }.farmer-apply-panel h3 { margin: 7px 0 6px; color: #4b6544; font-size: 14px; font-weight: 500; }.farmer-apply-panel p { margin: 0; color: #87987d; font-size: 10px; line-height: 1.7; }.farmer-apply-button { flex: 0 0 auto; padding: 9px 13px; border: 1px solid #8ca47e; border-radius: 4px; color: #55764a; background: transparent; font-size: 10px; cursor: pointer; }.farmer-apply-button:hover { color: #fff; background: #55764a; }.farmer-apply-status { flex: 0 0 auto; color: #a1ad94; font-size: 10px; }.farmer-apply-dialog :deep(.el-input__wrapper), .farmer-apply-dialog :deep(.el-textarea__inner) { box-shadow: none; border: 1px solid #dfe6d7; }
.farmer-identity-actions { display: flex; flex: 0 0 auto; flex-direction: column; align-items: center; gap: 10px; }.farmer-identity-actions .el-button { font-size: 11px; }
.farmer-apply-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 0 18px; }.farmer-apply-field-tip { margin: 6px 0 0; color: #9aa58f; font-size: 10px; line-height: 1.5; }.farmer-apply-dialog-actions { display: flex; justify-content: flex-end; gap: 10px; padding-top: 10px; }.farmer-apply-dialog .el-button--primary { --el-button-bg-color: #315e40; --el-button-border-color: #315e40; }
.farmer-review-result { margin-top: 15px; align-items: flex-start; }
.farmer-review-result p { margin: 6px 0; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; }
.farmer-review-result small { display: block; margin-top: 6px; font-size: 11px; }
.farmer-review-refresh { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; margin-top: 10px; color: #929e86; font-size: 10px; }
.farmer-review-refresh .el-button { font-size: 11px; color: #58774c; }
@media (max-width: 700px) {
  .settings-header { min-height: 78px; padding: 15px 18px; }.settings-header-actions { gap: 18px; }.settings-header-actions > a { font-size: 10px; }
  .settings-main { padding: 21px 16px 38px; }.settings-title { margin: 25px 0; }.settings-title > span { display: none; }
  .settings-layout { grid-template-columns: minmax(0, 1fr); gap: 16px; }.settings-sidebar { padding: 10px; }.settings-user, .settings-return { display: none; }
  .settings-sidebar nav { flex-direction: row; gap: 8px; }.settings-sidebar nav a { flex: 1; justify-content: center; padding: 13px; font-size: 12px; }.settings-sidebar nav a span { display: none; }
  .settings-card { padding: 23px 20px; min-height: 420px; }.settings-profile-preview { gap: 15px; }.settings-profile-details { gap: 25px; }.settings-profile-details > div { gap: 12px; }
  .farmer-apply-panel { align-items: flex-start; flex-direction: column; gap: 13px; }.farmer-apply-grid { grid-template-columns: 1fr; }
  .settings-security-row { gap: 12px; padding: 22px 0; }.settings-security-row > svg { width: 19px; height: 19px; }.settings-security-row > button { gap: 7px; font-size: 10px; }.settings-row-copy h3 { font-size: 12px; }.settings-logout { flex-wrap: wrap; }
}
</style>

<style>
/* el-dialog 挂载在 body 下，使用专属全局类设置高度，滚动时保留标题和关闭按钮。 */
.farmer-apply-dialog.el-dialog {
  display: flex;
  flex-direction: column;
  max-height: 92dvh;
  margin: 4vh auto;
  border: 1px solid #dfe6d7;
  border-radius: 10px;
  --el-color-primary: #315e40;
  --el-color-primary-light-3: #6f8e65;
  --el-color-primary-light-5: #9cb191;
  --el-color-primary-light-7: #c7d6bd;
  --el-color-primary-light-8: #dce5d4;
  --el-color-primary-light-9: #f1f5ec;
  --el-color-primary-dark-2: #244733;
}
.farmer-apply-dialog .el-dialog__body { min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding-right: 8px; }
.farmer-apply-dialog .el-input__wrapper, .farmer-apply-dialog .el-textarea__inner { box-shadow: 0 0 0 1px #dfe6d7 inset; }
.farmer-multi-image-upgrade { margin-bottom: 18px; }
/* 协议置于提交区域左侧，长文字自然换行，小屏幕时按钮另起一行。 */
.farmer-apply-dialog-footer { display: flex; align-items: flex-end; gap: 20px; padding-top: 14px; border-top: 1px solid #edf0e7; }
.farmer-apply-agreement { flex: 1; min-width: 0; }
.farmer-apply-agreement .el-checkbox { height: auto; align-items: flex-start; margin-right: 0; white-space: normal; }
.farmer-apply-agreement .el-checkbox__input { margin-top: 4px; }
.farmer-apply-agreement .el-checkbox__label { padding-left: 8px; color: #7d8c73; font-size: 12px; line-height: 1.8; white-space: normal; overflow-wrap: anywhere; }
.farmer-apply-agreement .el-checkbox.is-checked .el-checkbox__label { color: #7d8c73; }
.farmer-apply-agreement-link { display: inline; padding: 0; border: 0; background: none; color: #315e40; font: inherit; line-height: inherit; cursor: pointer; }
.farmer-apply-agreement-link:hover { color: #55764a; text-decoration: underline; text-underline-offset: 3px; }
.farmer-apply-agreement-link:focus-visible { outline: 2px solid #9fb5a0; outline-offset: 2px; }
.farmer-apply-dialog-footer .farmer-apply-dialog-actions { flex: 0 0 auto; padding-top: 0; }
@media (max-width: 600px) {
  .farmer-apply-dialog-footer { flex-direction: column; align-items: stretch; gap: 14px; }
  .farmer-apply-dialog-footer .farmer-apply-dialog-actions { align-self: flex-end; }
}
</style>
