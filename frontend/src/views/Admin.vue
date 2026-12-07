<!--
管理员独立页面：商城原登录弹窗成功后进入 /admin。
各栏目读取真实后台接口；客户端路由校验只改善体验，权限仍由 Spring Security 强制执行。
所有编辑都先校验表单再保存，删除需要二次确认；接口异常保留输入并展示可重试的提示。
-->
<script setup>
import { computed, reactive, ref, watch, onBeforeUnmount } from 'vue';
import { RouterLink, useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import { adminApi } from '../api/admin.js';
import AdminOrders from '../components/AdminOrders.vue';
import OverviewAnalytics from '../components/OverviewAnalytics.vue';
import FarmerApplicationImage from '../components/FarmerApplicationImage.vue';
import FarmerCommentDrawer from '../components/FarmerCommentDrawer.vue';
import { hasReviewRating, reviewScore, reviewStars } from '../utils/review-rating.js';
import ProductProvenance from '../components/ProductProvenance.vue';
import ProductProvenanceForm from '../components/ProductProvenanceForm.vue';
import { emptyProvenance, serializeProvenance, profileFor } from '../utils/product-provenance.js';
import { authErrorMessage } from '../api/auth.js';
import { currentAdmin, setCurrentAdmin, logoutAdmin } from '../stores/admin.js';
import { setCurrentUser } from '../stores/session.js';
import { announceIdentityChange } from '../stores/identitySync.js';
import { loadCatalog } from '../stores/catalog.js';
import { isCertifiedFarmer, farmerStatusText } from '../utils/farmer-status.js';
import '../styles/admin.css';
import '../styles/product-editor.css';
import '../styles/farmer-comments.css';

const route = useRoute(), router = useRouter();
const menu = [
  { key: 'overview', label: '运营概览', en: 'OVERVIEW', path: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z' },
  { key: 'products', label: '商品管理', en: 'PRODUCTS', path: 'm3 7 9-4 9 4v11l-9 4-9-4V7Zm0 0 9 4 9-4M12 11v11M7 5l9 4' },
  { key: 'orders', label: '平台订单', en: 'ORDERS', path: 'M6 3h12v18H6zM9 8h6M9 12h6M9 16h4' },
  { key: 'members', label: '用户列表', en: 'MEMBERS', path: 'M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2M12 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM23 21v-2a4 4 0 0 0-3-3.9M16 3.1a4 4 0 0 1 0 7.8' },
  { key: 'farmer-applications', label: '农户审核', en: 'FARMERS', path: 'M12 3 4 7v5c0 5 3.4 8.7 8 10 4.6-1.3 8-5 8-10V7l-8-4Zm-3 9 2 2 4-4' },
  { key: 'comments', label: '评论管理', en: 'COMMENTS', path: 'M4 5h16v11H8l-4 4V5Zm4 5h8M8 13h5' },
  { key: 'settings', label: '页面设置', en: 'STOREFRONT', path: 'M3 4h18v16H3zM3 9h18M8 9v11M6 6.5h.01M9 6.5h.01M12 6.5h.01' }
];
const section = computed(() => menu.some(item => item.key === route.query.section) ? route.query.section : 'overview');
const currentMenu = computed(() => menu.find(item => item.key === section.value));
const categories = ['蔬菜', '水果', '粮油', '菌菇', '禽蛋鲜肉', '川海生鲜', '乳制鲜品', '清野芳集', '礼盒'];
const overview = reactive({ productCount: 0, publishedCount: 0, memberCount: 0, activeSessions: 0, serverTime: '' });
const rows = ref([]), total = ref(0), loading = ref(false), errorText = ref('');
const keyword = ref(''), category = ref(''), publication = ref(''), productSource = ref(''), page = ref(1);
// 概览每页显示 5 件商品，使用独立页码，避免与商品管理/用户列表的分页混用。
const recentPage = ref(1), recentTotal = ref(0);
const recentPageSize = 5;
// 筛选在后端分页前执行，计数、搜索和翻页都会保持当前身份条件。
const memberType = ref('');
const memberTypes = [{ value: '', label: '全部用户' }, { value: 'USER', label: '普通用户' }, { value: 'FARMER', label: '农户' }];
const applicationStatus = ref('');
const applicationDetail = ref(null), applicationDetailOpen = ref(false);
const loggingOut = ref(false), rowBusy = ref('');
const commentOpen = ref(false), selectedComment = ref(null);
let requestVersion = 0;
const today = computed(() => overview.serverTime ? new Date(overview.serverTime).toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' }) : '禾风集 · 管理工作台');
const publishedRatio = computed(() => overview.productCount ? Math.round(overview.publishedCount / overview.productCount * 100) : 0);
const time = value => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—';
const money = value => Number(value || 0).toFixed(2);
function link(key) { return { name: 'admin', query: key === 'overview' ? {} : { section: key } }; }

/** 401 时撤销前端身份并回到同一个商城登录弹窗；业务错误保留当前界面以便重试。 */
async function showError(error) {
  // 商品归属造成的操作权限限制不代表管理员会话失效，展示原因并保留登录。
  if (error.response?.status === 403 && error.response?.data?.message?.startsWith('农户商品')) {
    ElMessage.error(authErrorMessage(error)); return;
  }
  if ([401, 403].includes(error.response?.status)) {
    setCurrentAdmin(null);
    await router.replace({ name: 'mall', query: { login: '1', redirect: route.fullPath } });
    return;
  }
  errorText.value = authErrorMessage(error);
}
async function loadPanel() {
  const version = ++requestVersion;
  loading.value = true; errorText.value = '';
  try {
    if (section.value === 'overview') {
      const [summary, result] = await Promise.all([adminApi.overview(), adminApi.products({ page: recentPage.value - 1, size: recentPageSize })]);
      if (version !== requestVersion) return;
      Object.assign(overview, summary); rows.value = result.items; recentTotal.value = result.total;
    } else if (section.value === 'products') {
      const result = await adminApi.products({ keyword: keyword.value.trim(), category: category.value,
        published: ['true', 'false'].includes(publication.value) ? publication.value === 'true' : undefined,
        source: productSource.value, page: page.value - 1, size: 10 });
      if (version !== requestVersion) return;
      rows.value = result.items; total.value = result.total;
    } else if (section.value === 'members') {
      const result = await adminApi.members({ keyword: keyword.value.trim(), type: memberType.value, page: page.value - 1, size: 10 });
      if (version !== requestVersion) return;
      // 撤销最后一行或后台数据变化后，自动返回仍有数据的页码。
      const lastPage = Math.max(1, Math.ceil(result.total / 10));
      if (page.value > lastPage) { page.value = lastPage; await loadPanel(); return; }
      rows.value = result.items; total.value = result.total;
    } else if (section.value === 'farmer-applications') {
      const result = await adminApi.farmerApplications({ status: applicationStatus.value, keyword: keyword.value.trim(), page: page.value - 1, size: 10 });
      if (version !== requestVersion) return;
      rows.value = result.items; total.value = result.total;
    } else if (section.value === 'comments') {
      const result = await adminApi.comments({ page: page.value - 1, size: 10 });
      if (version !== requestVersion) return;
      rows.value = result.items; total.value = result.total;
    } else if (section.value === 'settings') {
      const result = await adminApi.content();
      if (version !== requestVersion) return;
      Object.assign(content, result); savedContent = { ...result };
    }
  } catch (error) {
    // 某些旧后端版本尚未注册农户审核路由时会返回 404；这只按空列表处理。
    // 401/403 仍然交给 showError，不能因为“没有申请”绕过后台权限校验。
    if (version === requestVersion && section.value === 'farmer-applications' && error.response?.status === 404) {
      rows.value = []; total.value = 0; errorText.value = '';
      return;
    }
    if (version === requestVersion) await showError(error);
  }
  finally { if (version === requestVersion) loading.value = false; }
}
function search() { page.value = 1; loadPanel(); }
// 和农户页共用评价抽屉；翻页、切换栏目或账号时清空选择，避免异步回复串页。
watch([section, page, () => currentAdmin.value?.id, () => currentAdmin.value?.role], () => {
  commentOpen.value = false; selectedComment.value = null;
});
function openComment(row) { selectedComment.value = row; commentOpen.value = true; }
function commentReplySaved(updated) {
  if (section.value !== 'comments' || selectedComment.value?.id !== updated.id) return;
  rows.value = rows.value.map(row => row.id === updated.id ? updated : row);
  selectedComment.value = updated;
}
function resetFilters() { keyword.value = ''; category.value = ''; publication.value = ''; productSource.value = ''; applicationStatus.value = ''; memberType.value = ''; search(); }

function filterMemberType(value) {
  if (memberType.value === value) return;
  memberType.value = value;
  search();
}
/** 必须填写原因才发送撤销请求，取消对话框不会更改数据库。 */
async function revokeFarmerIdentity(member) {
  if (rowBusy.value || !isCertifiedFarmer(member)) return;
  rowBusy.value = 'member:' + member.id;
  try {
    const { value } = await ElMessageBox.prompt(
      '将“' + member.nickname + '”恢复为普通用户，并下架其商品。申请和订单记录会保留；填写的原因会通知本人。',
      '驳回农户身份', {
        confirmButtonText: '确认驳回', cancelButtonText: '取消', type: 'warning', inputType: 'textarea',
        inputPlaceholder: '请填写驳回农户身份的原因（1～300字）',
        inputValidator: note => (note?.trim().length > 0 && note.trim().length <= 300) || '请填写 1～300 字的驳回原因',
        closeOnClickModal: false
      });
    await adminApi.revokeFarmerIdentity(member.id, value.trim());
    ElMessage.success('农户身份已驳回，原因已保存并通知用户');
    await Promise.all([loadPanel(), loadCatalog()]);
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      if ([401, 403].includes(error.response?.status)) await showError(error);
      else { ElMessage.error(authErrorMessage(error)); await loadPanel(); }
    }
  } finally { rowBusy.value = ''; }
}

const productOpen = ref(false), formRef = ref(), saving = ref(false), editingId = ref('');
const productFiles = ref([]), checkingProductImages = ref(false), checkingTraceImages = ref(false);
const provenanceEnabled = ref(false), provenanceFormRef = ref(), productSaveText = ref('保存商品');
const checkingAnyImages = computed(() => checkingProductImages.value || checkingTraceImages.value);
const productDetailOpen = ref(false), productDetail = ref(null);
const isFarmerProduct = product => product?.ownerId != null;
const approvalText = status => ({ PENDING: '待审核', APPROVED: '审核通过', REJECTED: '已驳回' }[status] || '待审核');
const productDetailImages = computed(() => {
  const product = productDetail.value;
  const images = Array.isArray(product?.images) ? product.images : [];
  return [...new Set([product?.image, ...images].filter(url => typeof url === 'string' && url.trim()))];
});
// 列表响应包含农户填写的完整字段；使用详情面板只读展示，不复用可编辑表单。
function viewProduct(product) { productDetail.value = { ...product }; productDetailOpen.value = true; }
let productAdminId = null, productEditVersion = 0;
const emptyProduct = () => ({ name: '', category: '蔬菜', origin: '', description: '', price: 1, unit: '/ 500g', badge: '', image: '', images: [], stock: 0, featured: 100, published: true, provenance: emptyProvenance() });
const form = reactive(emptyProduct());
const rules = {
  name: [{ required: true, whitespace: true, message: '请输入商品名称', trigger: 'blur' }],
  category: [{ required: true, message: '请选择分类', trigger: 'change' }],
  origin: [{ required: true, whitespace: true, message: '请输入商品产地', trigger: 'blur' }],
  description: [{ required: true, whitespace: true, message: '请输入商品简介', trigger: 'blur' }],
  unit: [{ required: true, whitespace: true, message: '请输入售卖规格', trigger: 'blur' }],
  price: [{ required: true, type: 'number', min: 0.01, max: 99999999.99, message: '价格需大于0且最多保留两位小数', trigger: 'change' }],
  images: [{ validator: (rule, value, done) => {
    const count = form.images.length + productFiles.value.length;
    done(count >= 1 && count <= 8 ? undefined : new Error('请上传 1 至 8 张商品图片'));
  }, trigger: 'change' }],
  'provenance.villageTown': [{ validator: (rule, value, done) => done(!provenanceEnabled.value || value?.trim() ? undefined : new Error('请填写产地村镇')), trigger: 'blur' }],
  'provenance.baseName': [{ validator: (rule, value, done) => done(!provenanceEnabled.value || value?.trim() ? undefined : new Error('请填写基地名称')), trigger: 'blur' }],
  'provenance.expectedMarketDate': [{ validator: (rule, value, done) => done(!provenanceEnabled.value || !profileFor(form.category).planting || !value || !form.provenance.sowingDate || value >= form.provenance.sowingDate ? undefined : new Error('预计上市时间不能早于播种时间')), trigger: 'change' }]
};
function validateProductImages() { formRef.value?.validateField('images').catch(() => {}); }
function assertProductAdmin(adminId, version) {
  if (currentAdmin.value?.id !== adminId || currentAdmin.value?.role !== 'ADMIN' || productEditVersion !== version) {
    throw new Error('当前管理员身份已变化，请重新打开商品编辑');
  }
}
function editProduct(product) {
  if (isFarmerProduct(product)) { viewProduct(product); return; }
  if (saving.value || checkingAnyImages.value) return;
  productAdminId = currentAdmin.value?.id;
  productEditVersion++;
  editingId.value = product?.id || '';
  productFiles.value = [];
  provenanceEnabled.value = Boolean(product?.provenance);
  const values = product || emptyProduct();
  const images = Array.isArray(product?.images) && product.images.length ? [...product.images] : product?.image ? [product.image] : [];
  Object.assign(form, values, {
    image: images[0] || '', images, stock: Number(product?.stock ?? 0),
    provenance: emptyProvenance(product?.provenance, product?.category || values.category)
  });
  form.price = Number(form.price);
  productOpen.value = true;
}
async function saveProduct() {
  if (saving.value || checkingAnyImages.value) return;
  const adminId = productAdminId, version = productEditVersion;
  saving.value = true;
  try {
    assertProductAdmin(adminId, version);
    if (!(await formRef.value?.validate().catch(() => false))) return;
    while (productFiles.value.length) {
      assertProductAdmin(adminId, version);
      productSaveText.value = `正在上传商品图片（${form.images.length + 1}）…`;
      const result = await adminApi.uploadProductImage(productFiles.value[0]);
      assertProductAdmin(adminId, version);
      form.images.push(result.url);
      form.image = form.images[0] || '';
      productFiles.value = productFiles.value.slice(1);
    }
    if (provenanceEnabled.value) {
      await provenanceFormRef.value?.uploadPending(() => assertProductAdmin(adminId, version), text => { productSaveText.value = text; });
    }
    productSaveText.value = '正在保存…';
    assertProductAdmin(adminId, version);
    const body = {
      ...form,
      image: form.images[0] || '',
      images: [...form.images],
      provenance: provenanceEnabled.value ? serializeProvenance(form.provenance, form.category) : null
    };
    if (editingId.value) await adminApi.updateProduct(editingId.value, body);
    else await adminApi.createProduct(body);
    productOpen.value = false; ElMessage.success('商品已保存');
    await Promise.all([loadPanel(), loadCatalog()]);
  } catch (error) { if ([401, 403].includes(error.response?.status)) await showError(error); else ElMessage.error(authErrorMessage(error)); }
  finally { saving.value = false; productSaveText.value = '保存商品'; }
}
async function publish(product) {
  if (isFarmerProduct(product)) return;
  if (rowBusy.value) return;
  rowBusy.value = product.id;
  try {
    await adminApi.publishProduct(product.id, !product.published);
    ElMessage.success(product.published ? '商品已下架' : '商品已上架');
    await Promise.all([loadPanel(), loadCatalog()]);
  } catch (error) { await showError(error); }
  finally { rowBusy.value = ''; }
}
async function deleteProduct(product) {
  if (isFarmerProduct(product)) return;
  if (rowBusy.value) return;
  rowBusy.value = product.id;
  try {
    await adminApi.deleteProduct(product.id); ElMessage.success('商品已删除');
    if (rows.value.length === 1 && page.value > 1) page.value -= 1;
    await Promise.all([loadPanel(), loadCatalog()]);
  } catch (error) { await showError(error); }
  finally { rowBusy.value = ''; }
}
/** 农户商品审核：驳回必须说明原因；取消或空白原因不发送写入请求。 */
async function approveProduct(product, approved) {
  if (rowBusy.value || !isFarmerProduct(product)) return;
  // 旧后端尚未支持原因保存时阻止提交，避免页面显示成功但原因没有写入数据库。
  if (!Object.hasOwn(product, 'reviewNote')) {
    ElMessage.warning('商品审核接口尚未更新，请先完成数据库升级并重启后端'); return;
  }
  rowBusy.value = product.id;
  try {
    let note = '';
    if (!approved) {
      const result = await ElMessageBox.prompt('请说明商品需要修改的问题，农户可以在管理面板查看原因。驳回后商品将停止销售。',
        '驳回农户商品', { inputType: 'textarea', inputPlaceholder: '例如：请补充清晰的商品实拍图和准确的产地信息',
          inputValidator: value => value?.trim().length > 0 && value.trim().length <= 300 || '请填写 1 至 300 字的驳回原因',
          confirmButtonText: '确认驳回', cancelButtonText: '取消', closeOnClickModal: false });
      note = result.value.trim();
    }
    const result = await adminApi.approveProduct(product.id, approved, note);
    if (productDetail.value?.id === product.id) productDetail.value = result;
    ElMessage.success(approved ? '商品审核已通过，由农户自行上架' : '商品已驳回，原因已保存并反馈给农户');
    await Promise.all([loadPanel(), loadCatalog()]);
  } catch (error) { if (error !== 'cancel' && error !== 'close') await showError(error); }
  finally { rowBusy.value = ''; }
}
function viewFarmerApplication(application) {
  applicationDetail.value = application;
  applicationDetailOpen.value = true;
}
// 证明材料统一展示；旧申请的运营材料和单图地址也保留在对应区域中。
const applicationImageGroups = computed(() => [
  { key: 'identityImages', legacy: 'identityImage', extra: 'operationImages', label: '身份及经营材料证明' },
  { key: 'baseImages', legacy: 'baseImage', label: '基地实拍图片' }
].map(group => {
  const value = applicationDetail.value || {};
  const urls = Array.isArray(value[group.key]) ? value[group.key] : value[group.legacy] ? [value[group.legacy]] : [];
  const extraUrls = group.extra && Array.isArray(value[group.extra]) ? value[group.extra] : [];
  return { ...group, urls: [...new Set([...urls, ...extraUrls])] };
}));
async function reviewFarmerApplication(application, approved) {
  if (rowBusy.value) return;
  let note = '';
  try {
    if (approved) await ElMessageBox.confirm('通过后，该用户下次登录会进入农户管理面板。', '通过农户申请', { confirmButtonText: '确认通过', cancelButtonText: '取消', type: 'success' });
    else note = (await ElMessageBox.prompt('可填写未通过原因，用户会在设置页看到。', '驳回农户申请', { confirmButtonText: '确认驳回', cancelButtonText: '取消', inputPlaceholder: '例如：请补充更完整的产地信息' })).value;
    rowBusy.value = application.id; await adminApi.reviewFarmerApplication(application.id, approved, note); ElMessage.success(approved ? '农户申请已通过' : '农户申请已驳回'); await loadPanel();
  } catch (error) { if (error !== 'cancel' && error !== 'close') ElMessage.error(authErrorMessage(error)); }
  finally { rowBusy.value = ''; }
}
const contentRef = ref(), contentBusy = ref(false);
const content = reactive({ announcement: '', heroTitle: '', heroSubtitle: '' });
let savedContent = {};
const contentRules = Object.fromEntries(['announcement', 'heroTitle', 'heroSubtitle'].map(key => [key, [{ required: true, whitespace: true, message: '请填写此项内容', trigger: 'blur' }]]));
async function saveContent() {
  if (contentBusy.value || !(await contentRef.value?.validate().catch(() => false))) return;
  contentBusy.value = true;
  try {
    const result = await adminApi.saveContent({ announcement: content.announcement, heroTitle: content.heroTitle, heroSubtitle: content.heroSubtitle });
    Object.assign(content, result); savedContent = { ...result };
    await loadCatalog(); ElMessage.success('页面内容已更新');
  } catch (error) { if ([401, 403].includes(error.response?.status)) await showError(error); else ElMessage.error(authErrorMessage(error)); }
  finally { contentBusy.value = false; }
}
async function exit() {
  if (loggingOut.value) return;
  loggingOut.value = true;
  try {
    await logoutAdmin();
    setCurrentAdmin(null);
    setCurrentUser(null);
    announceIdentityChange();
    await router.replace({ name: 'mall' }); ElMessage.success('已退出后台');
  }
  catch (error) { ElMessage.error(authErrorMessage(error)); }
  finally { loggingOut.value = false; }
}
// 栏目切换时重置筛选并请求新数据；版本号使较慢的旧请求不能覆盖新栏目。
watch(section, () => { commentOpen.value = false; selectedComment.value = null; productDetailOpen.value = false; productDetail.value = null; keyword.value = ''; category.value = ''; publication.value = ''; productSource.value = ''; applicationStatus.value = ''; memberType.value = ''; page.value = 1; recentPage.value = 1; total.value = 0; rows.value = []; loadPanel(); }, { immediate: true });
onBeforeUnmount(() => { requestVersion += 1; });
</script>

<template>
  <el-config-provider :locale="zhCn">
    <div class="admin-shell">
      <aside class="admin-sidebar">
        <RouterLink :to="link('overview')" class="admin-brand" aria-label="禾风集后台首页">
          <svg viewBox="0 0 40 40" fill="none" aria-hidden="true"><path d="M20 34V15m0 8c-7 0-11-4-11-10 6 0 10 3 11 8m0-2c0-7 4-12 11-13 0 7-4 12-11 13Zm-7 15c1-5 4-8 7-10 3 2 6 5 7 10" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" /></svg>
          <span>禾风集<small>管理工作台</small></span>
        </RouterLink>
        <p class="admin-nav-label">工作空间 <span>WORKSPACE</span></p>
        <nav class="admin-nav" aria-label="后台栏目">
          <RouterLink v-for="item in menu" :key="item.key" :to="link(item.key)" :data-section="item.key" :class="{ active: section === item.key }" :aria-current="section === item.key ? 'page' : undefined">
            <svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path :d="item.path" /></svg><span>{{ item.label }}</span><i v-if="section === item.key"></i>
          </RouterLink>
        </nav>
        <div class="admin-sidebar-bottom">
          <div class="admin-sidebar-note"><span>✳</span><strong>用心打理每一份新鲜</strong><p>从田间好物，到有序经营。</p></div>
          <RouterLink :to="{ name: 'mall' }" class="admin-back-store">前往商城 <span>↗</span></RouterLink>
        </div>
      </aside>
      <div class="admin-main">
        <header class="admin-topbar">
          <div class="admin-breadcrumb">管理工作台 <span>/</span><strong>{{ currentMenu.label }}</strong></div>
          <div class="admin-topbar-right"><RouterLink :to="{ name: 'mall' }">查看商城 ↗</RouterLink><span class="admin-header-divider"></span><span class="admin-avatar">管</span><div class="admin-identity"><strong>{{ currentAdmin?.nickname || '管理员' }}</strong><small>{{ currentAdmin?.username }}</small></div><button type="button" class="admin-logout" :disabled="loggingOut" @click="exit">{{ loggingOut ? '退出中…' : '退出' }}</button></div>
        </header>
        <main class="admin-workspace">
          <div class="admin-page-title"><div><p>{{ currentMenu.en }}</p><h1>{{ currentMenu.label }}</h1></div><span>{{ today }}</span></div>
          <div v-if="errorText" class="admin-error" role="alert"><span>{{ errorText }}</span><el-button size="small" @click="loadPanel">重新加载</el-button></div>

          <template v-if="section === 'overview'">
            <section class="admin-welcome" aria-label="运营提示">
              <div class="admin-welcome-copy"><h2>欢迎回来，{{ currentAdmin?.nickname || '管理员' }}</h2><p>查看平台数据，及时处理商品与订单。</p></div>
              <el-button class="admin-welcome-cta" @click="router.push(link('products'))">管理商城商品 <span aria-hidden="true">↗</span></el-button>
            </section>
            <section v-loading="loading" class="admin-metrics" aria-label="商城数据概览">
              <article><span class="metric-label">商品总数 <b>01</b></span><strong>{{ overview.productCount }}</strong><p>商城商品档案</p><span class="metric-mark">✳</span></article>
              <article><span class="metric-label">在售商品 <b>02</b></span><strong>{{ overview.publishedCount }}</strong><p>正在前台展示</p><span class="metric-mark">↗</span></article>
              <article><span class="metric-label">注册用户 <b>03</b></span><strong>{{ overview.memberCount }}</strong><p>已注册的商城用户</p><span class="metric-mark">○</span></article>
              <article><span class="metric-label">有效用户登录 <b>04</b></span><strong>{{ overview.activeSessions }}</strong><p>尚未过期的登录凭证</p><span class="metric-mark">◷</span></article>
            </section>
            <OverviewAnalytics scope="admin" :identity-id="currentAdmin?.id" @refresh="loadPanel" @auth-error="showError" />
            <div class="admin-overview-grid">
              <section class="admin-card admin-recent"><div class="admin-card-head"><div><h2>最近更新的商品</h2><p>每一次调整，都为更好的呈现</p></div><RouterLink :to="link('products')">查看全部 ↗</RouterLink></div>
                <el-table v-loading="loading" :data="rows" empty-text="还没有商品，去添加第一件好物吧">
                  <el-table-column label="商品" min-width="200"><template #default="{ row }"><div class="admin-product-cell"><el-image :src="row.image" fit="cover"><template #error><span>禾</span></template></el-image><div><strong>{{ row.name }}</strong><small>{{ row.origin }}</small></div></div></template></el-table-column>
                  <el-table-column label="售价" width="100"><template #default="{ row }"><span class="admin-price">¥{{ money(row.price) }}</span></template></el-table-column>
                  <el-table-column label="状态" width="110"><template #default="{ row }"><span class="admin-status" :class="{ offline: !row.published }">{{ row.published ? '已上架' : '已下架' }}</span></template></el-table-column>
                </el-table>
                <div class="admin-pagination admin-recent-pagination" aria-label="运营概览商品分页">
                  <span>共 {{ recentTotal }} 件商品 · 每页 {{ recentPageSize }} 件</span>
                  <el-pagination v-model:current-page="recentPage" :page-size="recentPageSize" :total="recentTotal"
                    :pager-count="5" :disabled="loading" layout="prev, pager, next" background @current-change="loadPanel" />
                </div>
              </section>
              <section class="admin-card admin-store-status"><div class="admin-card-head"><div><h2>商城概况</h2><p>好物有序，新鲜如常</p></div><span>✳</span></div><div class="admin-ring" :style="{ '--ratio': publishedRatio + '%' }"><div><strong>{{ publishedRatio }}<small>%</small></strong><span>商品上架率</span></div></div><div class="admin-status-legend"><span><i></i>已上架 <b>{{ overview.publishedCount }}</b></span><span><i></i>已下架 <b>{{ overview.productCount - overview.publishedCount }}</b></span></div><RouterLink :to="link('settings')" class="admin-settings-link">更新商城页面内容 <span>→</span></RouterLink></section>
            </div>
          </template>

          <section v-else-if="section === 'products'" class="admin-card admin-list-card">
            <div class="admin-card-head"><div><h2>商品档案 <span class="admin-total">{{ total }}</span></h2><p>管理自营商品，查看并审核农户提交的商品</p></div><el-button type="primary" @click="editProduct()">＋ 新增商品</el-button></div>
            <form class="admin-filter" @submit.prevent="search">
              <el-input v-model="keyword" placeholder="搜索商品名称 / 产地" clearable aria-label="搜索商品" />
              <el-select v-model="category" placeholder="全部分类" clearable aria-label="分类筛选">
                <el-option v-for="name in categories" :key="name" :label="name" :value="name" />
              </el-select>
              <el-select v-model="productSource" placeholder="全部来源" clearable aria-label="商品来源筛选">
                <el-option label="管理员商品" value="ADMIN" />
                <el-option label="农户商品" value="FARMER" />
              </el-select>
              <el-select v-model="publication" placeholder="全部状态" clearable aria-label="状态筛选">
                <el-option label="已上架" value="true" />
                <el-option label="已下架" value="false" />
              </el-select>
              <el-button native-type="submit" type="primary" plain>查询</el-button>
              <el-button @click="resetFilters">重置</el-button>
            </form>
            <el-table v-loading="loading" :data="rows" row-key="id" empty-text="没有符合条件的商品">
              <el-table-column label="商品信息" min-width="240"><template #default="{ row }"><div class="admin-product-cell"><el-image :src="row.image" fit="cover"><template #error><span>禾</span></template></el-image><div><strong>{{ row.name }}</strong><small>{{ row.origin }} · {{ row.unit }}</small></div></div></template></el-table-column>
              <el-table-column prop="category" label="分类" min-width="100" />
              <el-table-column label="商品来源" width="110"><template #default="{ row }">{{ row.ownerId ? '农户商品' : '管理员商品' }}</template></el-table-column>
              <el-table-column label="售价" min-width="100"><template #default="{ row }"><span class="admin-price">¥{{ money(row.price) }}</span></template></el-table-column>
              <el-table-column label="审核 / 状态" min-width="180"><template #default="{ row }"><p v-if="row.reviewNote" class="admin-review-note">驳回原因：{{ row.reviewNote }}</p><span v-if="row.approvalStatus && row.approvalStatus !== 'APPROVED'" class="admin-status" :class="{ offline: row.approvalStatus === 'REJECTED' }">{{ row.approvalStatus === 'PENDING' ? '待审核' : '已驳回' }}</span><span v-else class="admin-status" :class="{ offline: !row.published }">{{ row.published ? '已上架' : '已下架' }}</span></template></el-table-column>
              <el-table-column label="更新时间" min-width="165"><template #default="{ row }"><span class="admin-table-time">{{ time(row.updatedAt) }}</span></template></el-table-column>
              <el-table-column label="操作" width="250" fixed="right">
                <template #default="{ row }">
                  <div class="admin-row-actions">
                    <!-- 农户商品归农户维护，管理员仅查看内容、审核通过或填写原因驳回。 -->
                    <template v-if="isFarmerProduct(row)">
                      <el-button link type="primary" @click="viewProduct(row)">查看详情</el-button>
                      <el-button v-if="row.approvalStatus === 'PENDING'" link type="success" :disabled="!!rowBusy" @click="approveProduct(row, true)">通过</el-button>
                      <el-button v-if="row.approvalStatus !== 'REJECTED'" link type="danger" :disabled="!!rowBusy" @click="approveProduct(row, false)">驳回</el-button>
                    </template>
                    <template v-else>
                      <el-button link type="primary" :disabled="!!rowBusy" @click="editProduct(row)">编辑</el-button>
                      <el-button link :disabled="!!rowBusy" @click="publish(row)">{{ row.published ? '下架' : '上架' }}</el-button>
                      <el-popconfirm title="确认删除这件商品？此操作无法撤销。" width="230" confirm-button-text="删除" cancel-button-text="取消" @confirm="deleteProduct(row)">
                        <template #reference><el-button link type="danger" :disabled="!!rowBusy">删除</el-button></template>
                      </el-popconfirm>
                    </template>
                  </div>
                </template>
              </el-table-column>
            </el-table>
            <div class="admin-pagination"><span>共 {{ total }} 件商品</span><el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="prev, pager, next" background @current-change="loadPanel" /></div>
          </section>

          <!-- 用户目录有独立分支，不能掉入页面设置；资料来自 /api/admin/members。 -->
          <section v-else-if="section === 'members'" class="admin-card admin-list-card admin-members-card">
            <div class="admin-card-head">
              <div><h2>注册用户 <span class="admin-total">{{ total }}</span></h2><p>查看用户资料，按身份筛选并管理农户资格</p></div>
              <span class="admin-readonly">用户资料</span>
            </div>
            <form class="admin-filter" @submit.prevent="search">
              <el-input v-model="keyword" maxlength="80" placeholder="搜索昵称 / 手机号" clearable aria-label="搜索用户" />
              <el-button native-type="submit" type="primary" plain :disabled="loading">查询</el-button>
              <el-button :disabled="loading" @click="resetFilters">重置</el-button>
              <div class="admin-member-types" role="group" aria-label="筛选用户身份">
                <button v-for="type in memberTypes" :key="type.value" type="button"
                  :class="{ active: memberType === type.value }" :aria-pressed="memberType === type.value"
                  @click="filterMemberType(type.value)">{{ type.label }}</button>
              </div>
            </form>
            <el-table v-loading="loading" :data="rows" row-key="id" empty-text="没有符合条件的用户">
              <el-table-column prop="id" label="用户编号" width="110" />
              <el-table-column label="用户信息" min-width="220">
                <template #default="{ row }">
                  <div class="admin-member-cell">
                    <!-- 所有行都预留同一宽度的身份标签位置，让头像和昵称垂直对齐。 -->
                    <span class="admin-member-role-slot"><span v-if="isCertifiedFarmer(row)" class="admin-farmer-badge">农户</span></span>
                    <el-avatar :size="38" :src="row.avatarUrl || ''">{{ (row.nickname || '禾').slice(0, 1) }}</el-avatar>
                    <strong :title="row.nickname || '未设置昵称'">{{ row.nickname || '未设置昵称' }}</strong>
                  </div>
                </template>
              </el-table-column>
              <el-table-column prop="phone" label="手机号" min-width="155" />
              <el-table-column label="注册时间" min-width="190">
                <template #default="{ row }"><span class="admin-table-time">{{ time(row.createdAt) }}</span></template>
              </el-table-column>
              <el-table-column label="操作" width="165" fixed="right">
                <template #default="{ row }">
                  <el-button v-if="isCertifiedFarmer(row)" link type="danger" :disabled="!!rowBusy"
                    :loading="rowBusy === 'member:' + row.id" @click="revokeFarmerIdentity(row)">驳回农户身份</el-button>
                  <span v-else class="admin-table-time">—</span>
                </template>
              </el-table-column>
            </el-table>
            <div class="admin-pagination" aria-label="用户列表分页">
              <span>共 {{ total }} 位用户</span>
              <el-pagination v-model:current-page="page" :page-size="10" :total="total" :pager-count="5"
                :disabled="loading" layout="prev, pager, next" background @current-change="loadPanel" />
            </div>
            <p class="admin-footnote">绿色标签代表已认证农户。驳回身份需填写原因，用户会恢复为普通用户，仍可正常购物。</p>
          </section>

          <section v-else-if="section === 'farmer-applications'" class="admin-card admin-list-card">
            <div class="admin-card-head"><div><h2>农户入驻审核 <span class="admin-total">{{ total }}</span></h2><p>审核通过后，用户下次登录会进入农户管理面板</p></div><span class="admin-readonly">身份审核</span></div>
            <form class="admin-filter" @submit.prevent="search"><el-input v-model="keyword" placeholder="搜索农户名称 / 联系电话" clearable aria-label="搜索农户申请" /><el-select v-model="applicationStatus" placeholder="全部状态" clearable><el-option label="待审核" value="PENDING" /><el-option label="已通过" value="APPROVED" /><el-option label="已驳回" value="REJECTED" /><el-option label="身份已撤销" value="REVOKED" /><el-option label="已主动放弃" value="WITHDRAWN" /></el-select><el-button native-type="submit" type="primary" plain>查询</el-button><el-button @click="resetFilters">重置</el-button></form>
            <el-table v-loading="loading" :data="rows" row-key="id" empty-text="暂时没有农户入驻申请">
              <el-table-column label="申请人" min-width="170"><template #default="{ row }"><div><strong>{{ row.applicantName || row.farmerName || '?' }}</strong><small class="admin-table-time">{{ row.contactPhone }}</small></div></template></el-table-column>
              <el-table-column label="基地信息" min-width="210"><template #default="{ row }"><div><strong>{{ row.baseName || row.farmerName || '?' }}</strong><small class="admin-table-time">{{ row.villageTown || row.baseAddress || '?' }}</small></div></template></el-table-column>
              <el-table-column label="农产品类型" min-width="150" prop="productTypes" show-overflow-tooltip />
              <el-table-column label="审核状态" width="110"><template #default="{ row }"><span class="admin-status" :class="{ offline: ['REJECTED', 'REVOKED', 'WITHDRAWN'].includes(row.status) }">{{ farmerStatusText(row.status) }}</span></template></el-table-column>
              <el-table-column label="申请时间" width="175"><template #default="{ row }">{{ time(row.createdAt) }}</template></el-table-column>
              <el-table-column label="操作" width="230" fixed="right"><template #default="{ row }"><div class="admin-row-actions"><el-button link type="primary" @click="viewFarmerApplication(row)">查看详情</el-button><template v-if="row.status === 'PENDING'"><el-button link type="success" :disabled="!!rowBusy" @click="reviewFarmerApplication(row, true)">通过</el-button><el-button link type="danger" :disabled="!!rowBusy" @click="reviewFarmerApplication(row, false)">驳回</el-button></template></div></template></el-table-column>
            </el-table>
            <div class="admin-pagination"><span>共 {{ total }} 条申请</span><el-pagination v-model:current-page="page" :page-size="10" :total="total" layout="prev, pager, next" background @current-change="loadPanel" /></div>
            <p class="admin-footnote">审核结果和审核意见会在申请人的页面中提示。</p>
          </section>

          <section v-else-if="section === 'comments'" class="admin-card admin-list-card farmer-comments-card">
            <div class="admin-card-head"><div><h2>评论管理 <span class="admin-total">{{ total }}</span></h2><p>查看全平台顾客评价、评分与返图，并协助商家回复</p></div></div>
            <el-table v-loading="loading" :data="rows" empty-text="还没有用户评论">
              <el-table-column label="商品" min-width="220">
                <template #default="{ row }">
                  <button type="button" class="farmer-product-cell farmer-comment-product" :aria-label="'查看' + row.productName + '的评价详情'" @click="openComment(row)">
                    <el-image :src="row.image" fit="cover" :alt="row.productName"><template #error><span class="farmer-comment-image-fallback">禾</span></template></el-image>
                    <div><strong>{{ row.productName }}</strong><small>查看评价详情 ↗</small></div>
                  </button>
                </template>
              </el-table-column>
              <el-table-column label="用户评论" min-width="280">
                <template #default="{ row }"><div class="farmer-comment-preview">{{ row.content }}</div><small class="farmer-table-sub">{{ row.buyerNickname }} · {{ time(row.createdAt) }}</small><small v-if="row.images?.length" class="farmer-comment-photo-count">含 {{ row.images.length }} 张返图</small></template>
              </el-table-column>
              <el-table-column label="评分" width="156">
                <template #default="{ row }">
                  <div v-if="hasReviewRating(row.overallRating)" class="farmer-comment-rating"><el-rate :model-value="reviewStars(row.overallRating)" disabled allow-half :aria-label="'综合评分 ' + reviewScore(row.overallRating) + '分'" /><small>{{ reviewScore(row.overallRating) }} 分 · 综合评分</small></div>
                  <span v-else class="farmer-no-reply">暂无评分</span>
                </template>
              </el-table-column>
              <el-table-column label="商家回复" min-width="220">
                <template #default="{ row }"><span class="farmer-comment-preview" :class="{ 'farmer-no-reply': !row.reply }">{{ row.reply || '暂未回复' }}</span></template>
              </el-table-column>
              <el-table-column label="操作" width="110">
                <template #default="{ row }"><el-button link type="primary" @click="openComment(row)">{{ row.reply ? '修改回复' : '回复' }}</el-button></template>
              </el-table-column>
            </el-table>
            <div class="admin-pagination"><span>共 {{ total }} 条评价</span><el-pagination v-model:current-page="page" background layout="prev, pager, next" :page-size="10" :total="total" :disabled="loading" @current-change="loadPanel" /></div>
          </section>

          <AdminOrders v-else-if="section === 'orders'" />

          <div v-else-if="section === 'settings'" class="admin-settings-grid">
            <section v-loading="loading" class="admin-card admin-content-card"><div class="admin-card-head"><div><h2>商城首页内容</h2><p>更新后，用户重新进入或刷新商城即可看到</p></div><span class="admin-readonly">首页展示</span></div>
              <el-form ref="contentRef" :model="content" :rules="contentRules" label-position="top" class="admin-content-form" @submit.prevent="saveContent">
                <el-form-item label="顶部公告" prop="announcement"><el-input v-model="content.announcement" maxlength="120" show-word-limit placeholder="例如：顺时而食 · 把田野的好时节带回家" /></el-form-item>
                <el-form-item label="横幅主标题" prop="heroTitle"><el-input v-model="content.heroTitle" type="textarea" :rows="3" maxlength="80" show-word-limit /><p class="admin-field-tip">可以换行，前台会保留文字的换行布局。</p></el-form-item>
                <el-form-item label="横幅副标题" prop="heroSubtitle"><el-input v-model="content.heroSubtitle" type="textarea" :rows="4" maxlength="200" show-word-limit /></el-form-item>
                <div class="admin-form-actions"><el-button type="primary" native-type="submit" :loading="contentBusy" :disabled="loading">保存并更新</el-button><el-button :disabled="contentBusy || loading" @click="Object.assign(content, savedContent)">撤销未保存修改</el-button></div>
              </el-form>
            </section>
            <aside class="admin-card admin-preview-card"><p>STOREFRONT PREVIEW</p><h2>首页文案预览</h2><div class="admin-preview"><div>{{ content.announcement || '顶部公告' }}</div><section><span>从田间，到餐桌</span><h3>{{ content.heroTitle || '横幅主标题' }}</h3><p>{{ content.heroSubtitle || '横幅副标题' }}</p><b>逛逛本季好物 →</b></section></div><p class="admin-footnote">这里为文案预览，完整效果可点击右上角“查看商城”。</p></aside>
          </div>
          <footer class="admin-footer"><span>禾风集管理工作台</span><span>顺时而食，向新而生</span></footer>
        </main>
      </div>
    </div>

    <!-- 详情沿用右侧抽屉布局，只读展示农户资料；审核操作放在独立底栏，长内容可单独滚动。 -->
    <el-drawer
      v-model="productDetailOpen"
      title="农户商品详情"
      class="product-editor-drawer admin-product-detail-drawer"
      direction="rtl"
      size="700px"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <template v-if="productDetail">
        <p class="admin-product-detail-tip">商品内容由所属农户维护；审核通过后，由农户自行决定上架。</p>
        <div class="admin-product-detail-hero">
          <div class="admin-product-gallery">
            <el-image v-if="productDetailImages.length" class="admin-product-gallery-cover" :src="productDetailImages[0]"
              :preview-src-list="productDetailImages" :initial-index="0" preview-teleported fit="cover">
              <template #error>图片加载失败</template>
            </el-image>
            <div v-else class="admin-product-gallery-empty">暂无图片</div>
            <div v-if="productDetailImages.length > 1" class="admin-product-gallery-thumbnails">
              <div v-for="(url, index) in productDetailImages.slice(1)" :key="url" class="admin-product-gallery-thumbnail">
                <el-image :src="url" :preview-src-list="productDetailImages" :initial-index="index + 1" preview-teleported fit="cover">
                  <template #error>加载失败</template>
                </el-image>
              </div>
            </div>
            <span class="admin-product-gallery-count">共 {{ productDetailImages.length }} 张图片</span>
          </div>
          <div class="admin-product-detail-summary"><h3>{{ productDetail.name }}</h3><p>{{ productDetail.category }} · {{ productDetail.origin }}</p><strong>¥{{ money(productDetail.price) }} {{ productDetail.unit }}</strong></div>
        </div>
        <el-descriptions :column="1" border class="admin-product-descriptions">
          <el-descriptions-item label="商品编号">{{ productDetail.id }}</el-descriptions-item>
          <el-descriptions-item label="所属农户编号">{{ productDetail.ownerId }}</el-descriptions-item>
          <el-descriptions-item label="商品简介">{{ productDetail.description }}</el-descriptions-item>
          <el-descriptions-item label="库存">{{ productDetail.stock }}</el-descriptions-item>
          <el-descriptions-item label="商品角标">{{ productDetail.badge || '未设置' }}</el-descriptions-item>
          <el-descriptions-item label="展示排序">{{ productDetail.featured }}</el-descriptions-item>
          <el-descriptions-item :label="'图片地址（' + productDetailImages.length + '）'">
            <div class="admin-product-image-urls">
              <span v-for="(url, index) in productDetailImages" :key="url"><b>图片 {{ index + 1 }}</b>{{ url }}</span>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="审核状态">{{ approvalText(productDetail.approvalStatus) }}</el-descriptions-item>
          <el-descriptions-item label="前台状态">{{ productDetail.published ? '已上架' : '已下架' }}</el-descriptions-item>
          <el-descriptions-item label="审核意见"><span :class="{ 'admin-review-note': productDetail.reviewNote }">{{ productDetail.reviewNote || '暂无审核意见' }}</span></el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ time(productDetail.updatedAt) }}</el-descriptions-item>
        </el-descriptions>
        <ProductProvenance :provenance="productDetail.provenance" :origin="productDetail.origin" :category="productDetail.category" />
      </template>
      <template #footer>
        <div v-if="productDetail" class="product-editor-actions">
          <el-button @click="productDetailOpen = false">关闭</el-button>
          <el-button v-if="productDetail.approvalStatus === 'PENDING'" type="primary" :disabled="!!rowBusy" @click="approveProduct(productDetail, true)">通过审核</el-button>
          <el-button v-if="productDetail.approvalStatus !== 'REJECTED'" type="danger" plain :disabled="!!rowBusy" @click="approveProduct(productDetail, false)">驳回商品</el-button>
        </div>
      </template>
    </el-drawer>

    <!-- 商品维护从右侧展开；表单独立滚动，底部按钮始终可见，新增与编辑共用这份表单。 -->
    <el-drawer
      v-model="productOpen"
      :title="editingId ? '编辑商品' : '新增商品'"
      class="product-editor-drawer admin-product-drawer"
      direction="rtl"
      size="680px"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
      :close-on-press-escape="!saving && !checkingAnyImages"
      :show-close="!saving && !checkingAnyImages"
      @closed="productFiles = []"
    >
      <!-- 统一使用现有表单规则校验，避免浏览器的价格 step 校验拦截合法的小数金额。 -->
      <el-form novalidate id="admin-product-editor-form" ref="formRef" :model="form" :rules="rules" :disabled="saving" label-position="top" @submit.prevent="saveProduct">
        <el-form-item label="商品名称" prop="name"><el-input v-model="form.name" maxlength="80" placeholder="例如：当季新鲜番茄" /></el-form-item>
        <div class="admin-form-grid"><el-form-item label="商品分类" prop="category"><el-select v-model="form.category"><el-option v-for="name in categories" :key="name" :label="name" :value="name" /></el-select></el-form-item><el-form-item label="产地" prop="origin"><el-input v-model="form.origin" maxlength="80" placeholder="例如：山东 · 寿光" /></el-form-item></div>
        <el-form-item label="商品简介" prop="description"><el-input v-model="form.description" maxlength="200" type="textarea" :rows="2" show-word-limit /></el-form-item>
        <div class="admin-form-grid"><el-form-item label="售价（元）" prop="price"><el-input-number v-model="form.price" :min="0.01" :max="99999999.99" :precision="2" :step="1" controls-position="right" /></el-form-item><el-form-item label="库存" prop="stock"><el-input-number v-model="form.stock" :min="0" :max="999999" :precision="0" controls-position="right" /></el-form-item></div>
        <div class="admin-form-grid"><el-form-item label="售卖规格" prop="unit"><el-input v-model="form.unit" maxlength="30" placeholder="例如：/ 500g" /></el-form-item><el-form-item label="商品角标（选填）"><el-input v-model="form.badge" maxlength="30" placeholder="例如：本季限定" /></el-form-item></div>
        <el-form-item label="商品图片" prop="images">
          <FarmerApplicationImage v-model="form.images" v-model:files="productFiles" label="商品图片" :max="8" :allow-links="false" show-cover :disabled="saving" @checking="checkingProductImages = $event" @change="validateProductImages" />
          <p class="admin-field-tip">支持 JPG、PNG，每张不超过 5MB，可一次选择多张；第一张自动作为商品封面。</p>
        </el-form-item>
        <section class="farmer-trace-editor admin-trace-editor">
          <header><div><h3>产品溯源</h3><p>补充产地、生产方式和基地实拍资料，展示在商品详情页。</p></div><el-switch v-model="provenanceEnabled" active-text="填写溯源" :disabled="saving || checkingAnyImages" /></header>
          <ProductProvenanceForm v-if="provenanceEnabled" :key="productEditVersion" ref="provenanceFormRef" v-model="form.provenance" :category="form.category" :disabled="saving" :upload-image="adminApi.uploadProductImage" @checking="checkingTraceImages = $event" />
          <p v-else class="admin-field-tip">可选填。不填写不会影响商品保存；已有溯源资料关闭后保存会移除。</p>
        </section>
        <el-form-item label="推荐顺序"><el-input-number v-model="form.featured" :min="0" :max="9999" :precision="0" controls-position="right" /><p class="admin-field-tip">数值越小，默认排序越靠前。</p></el-form-item>
        <el-form-item label="前台展示"><el-switch v-model="form.published" active-text="上架" inactive-text="下架" /></el-form-item>
      </el-form>
      <!-- footer 在滚动表单之外；通过 form 属性提交上方表单，保留回车提交和原有校验。 -->
      <template #footer>
        <div class="product-editor-actions">
          <el-button :disabled="saving || checkingAnyImages" @click="productOpen = false">取消</el-button>
          <el-button type="primary" native-type="submit" form="admin-product-editor-form" :loading="saving" :disabled="checkingAnyImages">{{ productSaveText }}</el-button>
        </div>
      </template>
    </el-drawer>

    <FarmerCommentDrawer v-model="commentOpen" :comment="selectedComment" mode="admin" reply-label="商家回复" @saved="commentReplySaved" />

    <el-dialog v-model="applicationDetailOpen" title="农户入驻申请详情" width="780px" class="admin-application-dialog" destroy-on-close>
      <template v-if="applicationDetail">
        <el-descriptions :column="2" border class="admin-application-descriptions">
          <el-descriptions-item label="申请人姓名">{{ applicationDetail.applicantName || applicationDetail.farmerName || '?' }}</el-descriptions-item>
          <el-descriptions-item label="联系电话">{{ applicationDetail.contactPhone || '?' }}</el-descriptions-item>
          <el-descriptions-item label="所在村镇">{{ applicationDetail.villageTown || '?' }}</el-descriptions-item>
          <el-descriptions-item label="种植基地名称">{{ applicationDetail.baseName || applicationDetail.farmerName || '?' }}</el-descriptions-item>
          <el-descriptions-item label="基地地址" :span="2">{{ applicationDetail.baseAddress || '?' }}</el-descriptions-item>
          <el-descriptions-item label="农产品类型" :span="2">{{ applicationDetail.productTypes || '?' }}</el-descriptions-item>
          <el-descriptions-item label="基地简介" :span="2">{{ applicationDetail.baseIntro || applicationDetail.intro || '?' }}</el-descriptions-item>
          <el-descriptions-item label="申请说明" :span="2">{{ applicationDetail.applicationNote || '?' }}</el-descriptions-item>
          <el-descriptions-item label="审核状态"><span class="admin-status" :class="{ offline: ['REJECTED', 'REVOKED', 'WITHDRAWN'].includes(applicationDetail.status) }">{{ farmerStatusText(applicationDetail.status) }}</span></el-descriptions-item>
          <el-descriptions-item label="审核意见">{{ applicationDetail.reviewNote || '暂无' }}</el-descriptions-item>
        </el-descriptions>
        <div class="admin-application-images">
          <section v-for="group in applicationImageGroups" :key="group.key" class="admin-application-image-group">
            <p>{{ group.label }} <span>（{{ group.urls.length }} 张）</span></p>
            <div v-if="group.urls.length" class="admin-application-image-gallery">
              <el-image v-for="(url, index) in group.urls" :key="url" :src="url" fit="cover"
                :alt="group.label + '第' + (index + 1) + '张'" :preview-src-list="group.urls" :initial-index="index" preview-teleported>
                <template #error><span>图片加载失败</span></template>
              </el-image>
            </div>
            <span v-else class="admin-image-empty">未提供</span>
          </section>
        </div>
      </template>
    </el-dialog>
  </el-config-provider>
</template>
