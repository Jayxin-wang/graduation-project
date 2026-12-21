<!--
  农户管理面板：认证农户登录后进入 /farmer。
  所有数据都来自后端 farmerApi；页面只负责展示和提交表单，权限由 Spring Security 再次校验。
-->
<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue';
import { RouterLink, useRoute, useRouter } from 'vue-router';
import { ElMessage, ElMessageBox } from 'element-plus';
import zhCn from 'element-plus/es/locale/lang/zh-cn';
import { farmerApi } from '../api/farmer.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser, setCurrentUser, restoreSession } from '../stores/session.js';
import { announceIdentityChange } from '../stores/identitySync.js';
import AccountIcon from '../components/AccountIcon.vue';
import OrderInterventionRecords from '../components/OrderInterventionRecords.vue';
import { orderRevision } from '../stores/checkout.js';
import '../styles/orders.css';
import AccountMenu from '../components/AccountMenu.vue';
import OverviewAnalytics from '../components/OverviewAnalytics.vue';
import FarmerApplicationImage from '../components/FarmerApplicationImage.vue';
import FarmerCommentDrawer from '../components/FarmerCommentDrawer.vue';
import ProductProvenanceForm from '../components/ProductProvenanceForm.vue';
import { emptyProvenance, serializeProvenance, profileFor, provenanceVersion } from '../utils/product-provenance.js';
import { hasReviewRating, reviewScore, reviewStars } from '../utils/review-rating.js';
import '../styles/farmer.css';
import '../styles/product-editor.css';
import '../styles/farmer-comments.css';

const route = useRoute();
const interventionOrder = ref(null);
watch([() => currentUser.value?.id, () => route.query.section], () => { interventionOrder.value = null; });
const router = useRouter();
const menu = [
  { key: 'overview', label: '经营概览', en: 'OVERVIEW', icon: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z' },
  { key: 'products', label: '农产品管理', en: 'PRODUCTS', icon: 'm3 7 9-4 9 4v11l-9 4-9-4V7Zm0 0 9 4 9-4M12 11v11' },
  { key: 'orders', label: '订单管理', en: 'ORDERS', icon: 'M4 4h16v16H4zM8 8h8M8 12h8M8 16h5' },
  { key: 'comments', label: '评论管理', en: 'COMMENTS', icon: 'M4 5h16v11H8l-4 4V5Zm4 5h8M8 13h5' },
  { key: 'profile', label: '农户资料', en: 'PROFILE', icon: 'M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8Zm-7 8a7 7 0 0 1 14 0' }
];
const categories = ['蔬菜', '水果', '粮油', '菌菇', '禽蛋鲜肉', '川海生鲜', '乳制鲜品', '清野芳集', '礼盒'];
const section = computed(() => menu.some(item => item.key === route.query.section) ? route.query.section : 'overview');
const currentMenu = computed(() => menu.find(item => item.key === section.value));
const rows = ref([]), total = ref(0), loading = ref(false), busy = ref(false), errorText = ref('');
const maxProductImages = ref(0), supportsProvenance = ref(false), backendProvenanceVersion = ref(0);
const stats = reactive({ productCount: 0, orderCount: 0, salesQuantity: 0, salesAmount: 0 });
const page = ref(1);
let panelLoadGeneration = 0, panelAlive = true;
// 每个待发货商品可单独发货；合并发货只接受本订单所有待发货商品的相同单号。
const trackingDrafts = reactive({});
function clearTrackingDrafts() { Object.keys(trackingDrafts).forEach(key => delete trackingDrafts[key]); }
function trackingDraft(item) { return trackingDrafts[item.itemId] || ''; }
function setTrackingDraft(item, value) { trackingDrafts[item.itemId] = value; }
// 刷新订单时只清理已发货/离开当前页的草稿，保留其他待发货商品已填写的单号。
function pruneTrackingDrafts() {
  const waitingIds = new Set(rows.value.flatMap(row => row.items.filter(item => item.status === 'PAID').map(item => String(item.itemId))));
  Object.keys(trackingDrafts).forEach(key => { if (!waitingIds.has(key)) delete trackingDrafts[key]; });
}
const time = value => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—';
const money = value => Number(value || 0).toFixed(2);
const statusText = value => ({ PENDING: '待审核', APPROVED: '审核通过', REJECTED: '未通过', UNPAID: '待付款', PARTIAL_SHIPPED: '部分发货', PAID: '待发货', SHIPPED: '已发货', COMPLETED: '已完成', CANCELLED: '已取消', REFUNDED: '已退款' }[value] || value || '—');
function link(key) { return { name: 'farmer', query: key === 'overview' ? {} : { section: key } }; }
function navigate(key) { page.value = 1; router.push(link(key)); }
function refreshInterventionOrders() { if (section.value === 'orders') void loadPanel(); }
function onOrderStorage(event) { if (event.key === 'he-feng-ji-orders-updated') refreshInterventionOrders(); }
watch(orderRevision, refreshInterventionOrders);
window.addEventListener('storage', onOrderStorage);
window.addEventListener('focus', refreshInterventionOrders);
onBeforeUnmount(() => window.removeEventListener('focus', refreshInterventionOrders));
onBeforeUnmount(() => { panelAlive = false; panelLoadGeneration++; farmerProfileGeneration++; window.removeEventListener('storage', onOrderStorage); });

async function loadPanel() {
  const generation = ++panelLoadGeneration;
  const requestedSection = section.value;
  const requestedPage = page.value;
  loading.value = true; errorText.value = '';
  try {
    if (requestedSection === 'overview') {
      const [summary, productPage] = await Promise.all([farmerApi.statistics(), farmerApi.products({ page: 0, size: 5 })]);
      if (generation !== panelLoadGeneration || requestedSection !== section.value) return;
      Object.assign(stats, summary); rows.value = productPage.items; maxProductImages.value = productPage.maxProductImages || 0; supportsProvenance.value = productPage.supportsProvenance === true; backendProvenanceVersion.value = productPage.provenanceVersion || 0;
    } else if (requestedSection === 'products') {
      const result = await farmerApi.products({ page: requestedPage - 1, size: 10 });
      if (generation !== panelLoadGeneration || requestedSection !== section.value) return;
      rows.value = result.items; total.value = result.total; maxProductImages.value = result.maxProductImages || 0; supportsProvenance.value = result.supportsProvenance === true; backendProvenanceVersion.value = result.provenanceVersion || 0;
    } else if (requestedSection === 'orders') {
      const result = await farmerApi.orders({ page: requestedPage - 1, size: 10 });
      if (generation !== panelLoadGeneration || requestedSection !== section.value) return;
      rows.value = result.items; total.value = result.total;
      pruneTrackingDrafts();
    } else if (requestedSection === 'comments') {
      const result = await farmerApi.comments({ page: requestedPage - 1, size: 10 });
      if (generation !== panelLoadGeneration || requestedSection !== section.value) return;
      rows.value = result.items; total.value = result.total;
    }
  } catch (error) {
    if (generation !== panelLoadGeneration || requestedSection !== section.value) return;
    if ([401, 403].includes(error.response?.status)) {
      const user = await restoreSession(true).catch(() => null);
      if (generation !== panelLoadGeneration || requestedSection !== section.value) return;
      await router.replace(user ? { name: 'settings' } : { name: 'mall', query: { login: '1', redirect: '/farmer' } });
    }
    else errorText.value = authErrorMessage(error);
  } finally {
    if (generation === panelLoadGeneration) loading.value = false;
  }
}

const productOpen = ref(false), saving = ref(false), editingId = ref(''), productFormRef = ref();
// 已保存的图片地址在 productForm.images 中；新选择的 File 暂存于此，点击提交后才上传。
const productFiles = ref([]), checkingProductImages = ref(false), productSaveText = ref('提交保存');
const productForm = reactive(emptyProduct());
const provenanceEnabled = ref(false), provenanceFormRef = ref(), checkingTraceImages = ref(false);
const checkingAnyImages = computed(() => checkingProductImages.value || checkingTraceImages.value);
// 记录打开表单时的账号和版本，异步上传期间切换账号或失去农户身份时停止继续提交。
let productOwnerId = null, productEditVersion = 0;
const productRules = {
  name: [{ required: true, whitespace: true, message: '请填写商品名称', trigger: 'blur' }], category: [{ required: true, message: '请选择分类', trigger: 'change' }],
  origin: [{ required: true, whitespace: true, message: '请填写产地', trigger: 'blur' }], description: [{ required: true, whitespace: true, message: '请填写商品简介', trigger: 'blur' }],
  price: [{ required: true, message: '请填写价格', trigger: 'change' }], unit: [{ required: true, whitespace: true, message: '请填写规格', trigger: 'blur' }],
  images: [{ required: true, validator: (rule, value, done) => {
    const count = productForm.images.length + productFiles.value.length;
    done(count >= 1 && count <= 8 ? undefined : new Error('请上传 1 至 8 张商品图片'));
  }, trigger: 'change' }],
  'provenance.villageTown': [{ validator: (rule, value, done) => done(!provenanceEnabled.value || value?.trim() ? undefined : new Error('请填写产地村镇')), trigger: 'blur' }],
  'provenance.baseName': [{ validator: (rule, value, done) => done(!provenanceEnabled.value || value?.trim() ? undefined : new Error('请填写基地名称')), trigger: 'blur' }],
  'provenance.expectedMarketDate': [{ validator: (rule, value, done) => done(!provenanceEnabled.value || !profileFor(productForm.category).planting || !value || !productForm.provenance.sowingDate || value >= productForm.provenance.sowingDate ? undefined : new Error('预计上市时间不能早于播种时间')), trigger: 'change' }],
  stock: [{ required: true, message: '请填写库存', trigger: 'change' }]
};
function emptyProduct() { return { name: '', category: '', origin: '', description: '', price: 0.01, unit: '/ 500g', badge: '', images: [], stock: 0, provenance: emptyProvenance() }; }
function editProduct(row) {
  if (saving.value || checkingAnyImages.value) return;
  productOwnerId = currentUser.value?.id;
  productEditVersion++;
  editingId.value = row?.id || '';
  productFiles.value = [];
  provenanceEnabled.value = Boolean(row?.provenance);
  // 旧商品只有一张外链图也照常回显，不强迫农户重新上传；新增图片一律从本地文件选择。
  const images = Array.isArray(row?.images) && row.images.length ? [...row.images] : row?.image ? [row.image] : [];
  Object.assign(productForm, row ? { name: row.name, category: row.category, origin: row.origin, description: row.description,
    price: Number(row.price), unit: row.unit, badge: row.badge, images, stock: row.stock, provenance: emptyProvenance(row.provenance, row.category) } : emptyProduct());
  productOpen.value = true;
}
function validateProductImages() { productFormRef.value?.validateField('images').catch(() => {}); }
function assertProductOwner(ownerId, version) {
  if (currentUser.value?.id !== ownerId || currentUser.value?.role !== 'FARMER' || currentUser.value?.farmerStatus !== 'APPROVED' || productEditVersion !== version) {
    throw new Error('当前账号或农户身份已变化，请重新打开商品编辑');
  }
}
async function saveProduct() {
  if (saving.value || checkingAnyImages.value) return;
  const ownerId = productOwnerId, version = productEditVersion;
  saving.value = true;
  try {
    assertProductOwner(ownerId, version);
    if (!(await productFormRef.value?.validate().catch(() => false))) return;
    // 防止旧后端忽略 images 数组，保存成功却只留下封面。
    if (maxProductImages.value !== 8) throw new Error('商品多图接口尚未启用，请先运行 Enable-FarmerProductImages.ps1 完成升级并重启后端');
    if (provenanceEnabled.value && !supportsProvenance.value) throw new Error('溯源接口尚未启用，请先运行 scripts/Enable-ProductProvenance.ps1 完成升级');
    if (provenanceEnabled.value && backendProvenanceVersion.value !== provenanceVersion) throw new Error('分类溯源后端尚未更新，请重启后端后刷新页面，避免专属字段丢失');
    while (productFiles.value.length) {
      assertProductOwner(ownerId, version);
      productSaveText.value = '正在上传图片（' + (productForm.images.length + 1) + '）…';
      const result = await farmerApi.uploadProductImage(productFiles.value[0]);
      assertProductOwner(ownerId, version);
      // 已成功上传的地址马上保留，失败重试只处理剩余文件，不会重复上传已完成的图片。
      productForm.images.push(result.url);
      productFiles.value = productFiles.value.slice(1);
    }
    if (provenanceEnabled.value) {
      await provenanceFormRef.value?.uploadPending(() => assertProductOwner(ownerId, version), text => { productSaveText.value = text; });
    }
    productSaveText.value = '正在保存…';
    assertProductOwner(ownerId, version);
    const body = { ...productForm, images: [...productForm.images], provenance: provenanceEnabled.value ? serializeProvenance(productForm.provenance, productForm.category) : null };
    const wasEditing = Boolean(editingId.value);
    const result = wasEditing ? await farmerApi.updateProduct(editingId.value, body) : await farmerApi.createProduct(body);
    assertProductOwner(ownerId, version);
    productOpen.value = false;
    await loadPanel();
    ElMessage.success(wasEditing ? '商品资料已保存，修改后需要重新审核' : '商品已提交，等待管理员审核');
    editingId.value = ''; return result;
  } catch (error) { ElMessage.error(error.isAxiosError ? authErrorMessage(error) : error.message); }
  finally { saving.value = false; productSaveText.value = '提交保存'; }
}
async function togglePublication(row) {
  try { await farmerApi.publishProduct(row.id, !row.published); await loadPanel(); ElMessage.success(row.published ? '商品已下架' : '商品已上架'); }
  catch (error) { ElMessage.error(authErrorMessage(error)); }
}
// 两种发货共用提交状态，避免重复点击；只有接口成功后才刷新订单。
async function submitShipment(request, successMessage) {
  const userId = currentUser.value?.id;
  const isCurrent = () => panelAlive && currentUser.value?.id === userId;
  busy.value = true;
  try {
    await request();
    if (!isCurrent()) return;
    await loadPanel();
    if (isCurrent()) ElMessage.success(successMessage);
  } catch (error) {
    if (isCurrent() && error !== 'cancel' && error !== 'close') ElMessage.error(authErrorMessage(error));
  } finally {
    if (isCurrent()) busy.value = false;
  }
}
async function shipItem(row, item) {
  if (busy.value || loading.value || !row.canShip || item.status !== 'PAID') return;
  const number = trackingDraft(item).trim();
  if (!number) return void ElMessage.warning('请填写该商品的物流单号');
  if (!/^[A-Za-z0-9-]{4,50}$/.test(number)) return void ElMessage.warning('物流单号需为4至50位字母、数字或连字符');
  // 只调用当前商品接口，不检查或提交其他输入框。
  await submitShipment(() => farmerApi.shipItem(item.itemId, number), '该商品已发货');
}
async function ship(row) {
  if (busy.value || loading.value || !row.canShip) return;
  const waiting = row.items.filter(item => item.status === 'PAID');
  if (!waiting.length) return;
  const numbers = waiting.map(item => trackingDraft(item).trim());
  if (numbers.some(value => !value)) return void ElMessage.warning('请为每个待发货商品填写物流单号');
  if (numbers.some(value => !/^[A-Za-z0-9-]{4,50}$/.test(value))) return void ElMessage.warning('物流单号需为4至50位字母、数字或连字符');
  if (new Set(numbers).size !== 1) return void ElMessage.warning('合并发货要求所有待发货商品的物流单号一致；不同单号请点击各商品旁的“发货”');
  // 仅发送一次本店合并发货请求，不再自动循环拆分发货。
  await submitShipment(() => farmerApi.shipOrder(row.orderId, numbers[0]), '本店 ' + waiting.length + ' 件商品已合并发货');
}
// 商品入口和右侧回复入口共用同一个详情抽屉，回复成功后原位更新列表。
const commentOpen = ref(false), selectedComment = ref(null);
function openComment(row) { selectedComment.value = row; commentOpen.value = true; }
function commentReplySaved(updated) {
  if (section.value !== 'comments' || selectedComment.value?.id !== updated.id) return;
  rows.value = rows.value.map(row => row.id === updated.id ? updated : row);
  selectedComment.value = updated;
}
watch([section, page, () => currentUser.value?.id, () => currentUser.value?.role, () => currentUser.value?.farmerStatus], () => {
  commentOpen.value = false; selectedComment.value = null;
});

const profileFormRef = ref(), profileSaving = ref(false), profileLoading = ref(false);
const checkingFarmerProfileImages = ref(false), farmerProfileFiles = ref([]);
const profileForm = reactive({ applicantName: '', contactPhone: '', villageTown: '', baseName: '', baseAddress: '', productTypes: '', baseIntro: '', applicationNote: '', baseImages: [] });
let farmerProfileGeneration = 0, farmerProfileLoadedFor = null;
const profileRules = {
  applicantName: [{ required: true, whitespace: true, message: '请填写申请人姓名', trigger: 'blur' }],
  contactPhone: [{ required: true, pattern: /^1[0-9]{10}$/, message: '请输入正确的手机号', trigger: 'blur' }],
  villageTown: [{ required: true, whitespace: true, message: '请填写所在村镇', trigger: 'blur' }],
  baseName: [{ required: true, whitespace: true, message: '请填写基地名称', trigger: 'blur' }],
  baseAddress: [{ required: true, whitespace: true, message: '请填写基地地址', trigger: 'blur' }],
  productTypes: [{ required: true, whitespace: true, message: '请填写农产品类型', trigger: 'blur' }],
  baseIntro: [{ required: true, whitespace: true, message: '请填写基地简介', trigger: 'blur' }],
  baseImages: [{ validator: (_rule, _value, done) => {
    const count = profileForm.baseImages.length + farmerProfileFiles.value.length;
    done(count >= 1 && count <= 8 ? undefined : new Error('请保留 1 至 8 张基地实拍图片'));
  }, trigger: 'change' }]
};
function validateFarmerProfileImages() { profileFormRef.value?.validateField('baseImages').catch(() => {}); }
async function loadFarmerProfile() {
  const ownerId = currentUser.value?.id;
  const generation = ++farmerProfileGeneration;
  if (!ownerId) return;
  if (farmerProfileLoadedFor !== ownerId) farmerProfileFiles.value = [];
  profileLoading.value = true;
  try {
    const profile = await farmerApi.profile();
    if (generation !== farmerProfileGeneration || currentUser.value?.id !== ownerId) return;
    Object.assign(profileForm, { ...profile, baseImages: [...(profile.baseImages || [])] });
    farmerProfileFiles.value = [];
    farmerProfileLoadedFor = ownerId;
  } catch (error) {
    if (generation === farmerProfileGeneration && currentUser.value?.id === ownerId) ElMessage.error(authErrorMessage(error));
  } finally {
    if (generation === farmerProfileGeneration) profileLoading.value = false;
  }
}
watch([section, () => currentUser.value?.id], ([activeSection, ownerId]) => {
  if (activeSection === 'profile' && ownerId && farmerProfileLoadedFor !== ownerId) void loadFarmerProfile();
}, { immediate: true });
async function saveProfile() {
  if (profileSaving.value || checkingFarmerProfileImages.value || !(await profileFormRef.value?.validate().catch(() => false))) return;
  const ownerId = currentUser.value?.id;
  const generation = farmerProfileGeneration;
  const isCurrentProfile = () => currentUser.value?.id === ownerId && generation === farmerProfileGeneration
    && currentUser.value?.role === 'FARMER' && currentUser.value?.farmerStatus === 'APPROVED';
  profileSaving.value = true;
  try {
    while (farmerProfileFiles.value.length) {
      if (!isCurrentProfile()) throw new Error('当前账号或农户身份已变化，请重新加载资料');
      const uploaded = await farmerApi.uploadApplicationImage(farmerProfileFiles.value[0]);
      if (!isCurrentProfile()) throw new Error('当前账号或农户身份已变化，请重新加载资料');
      profileForm.baseImages.push(uploaded.url);
      farmerProfileFiles.value = farmerProfileFiles.value.slice(1);
    }
    const result = await farmerApi.updateProfile({ ...profileForm, baseImages: [...profileForm.baseImages] });
    if (!isCurrentProfile()) throw new Error('当前账号或农户身份已变化，请重新加载资料');
    setCurrentUser(result.user);
    Object.assign(profileForm, { ...result.profile, baseImages: [...(result.profile.baseImages || [])] });
    farmerProfileLoadedFor = ownerId;
    announceIdentityChange();
    ElMessage.success('农户资料已更新');
  } catch (error) { ElMessage.error(authErrorMessage(error)); }
  finally { profileSaving.value = false; }
}

// 身份被后台撤销或在其他标签页主动放弃时，离开已失效的农户面板。
watch([() => currentUser.value?.id, () => currentUser.value?.role, () => currentUser.value?.farmerStatus], async ([id, role, status]) => {
  clearTrackingDrafts();
  if (role === 'FARMER' && status === 'APPROVED') return;
  productEditVersion++;
  productOpen.value = false;
  await router.replace(id ? { name: 'settings' } : { name: 'mall', query: { login: '1' } });
});
watch(section, () => { page.value = 1; rows.value = []; clearTrackingDrafts(); loadPanel(); }, { immediate: true });
</script>

<template>
  <el-config-provider :locale="zhCn">
    <div class="farmer-page">
      <aside class="farmer-sidebar">
        <RouterLink :to="link('overview')" class="farmer-brand"><span class="farmer-brand-mark">禾</span><span>禾风集<small>农户管理</small></span></RouterLink>
        <p class="farmer-nav-label">我的经营 <span>WORKSPACE</span></p>
        <nav class="farmer-nav" aria-label="农户管理栏目">
          <RouterLink v-for="item in menu" :key="item.key" :to="link(item.key)" :class="{ active: section === item.key }"><svg viewBox="0 0 24 24" fill="none"><path :d="item.icon" /></svg><span>{{ item.label }}</span><i v-if="section === item.key"></i></RouterLink>
        </nav>
        <div class="farmer-sidebar-bottom"><p>把土地的好收成，认真交到每一位顾客手中。</p><RouterLink :to="{ name: 'mall' }">返回商城 <span>↗</span></RouterLink></div>
      </aside>
      <main class="farmer-main">
        <header class="farmer-topbar">
          <div class="farmer-breadcrumb">农户管理 <span>/</span><strong>{{ currentMenu.label }}</strong></div>
          <div class="farmer-top-actions">
            <RouterLink :to="{ name: 'mall' }">商城首页 ↗</RouterLink>
            <!-- 头像点击进入个人主页；悬停、键盘和下拉功能复用商城的账户组件。 -->
            <AccountMenu variant="farmer" />
          </div>
        </header>
        <div class="farmer-workspace">
          <div class="farmer-page-title"><div><p>{{ currentMenu.en }}</p><h1>{{ currentMenu.label }}</h1></div><span>今天也把新鲜认真做好。</span></div>
          <div v-if="errorText" class="farmer-error" role="alert"><span>{{ errorText }}</span><el-button size="small" @click="loadPanel">重新加载</el-button></div>

          <template v-if="section === 'overview'">
            <section class="farmer-welcome" aria-label="经营提示">
              <div class="farmer-welcome-copy"><h2>欢迎回来，{{ currentUser?.farmerName || currentUser?.nickname }}</h2><p>查看商品表现，及时处理订单。</p></div>
              <el-button @click="navigate('products')">管理我的商品 <span aria-hidden="true">↗</span></el-button>
            </section>
            <section v-loading="loading" class="farmer-metrics"><article><span>商品总数</span><strong>{{ stats.productCount }}</strong><p>我的商品档案</p></article><article><span>有效订单</span><strong>{{ stats.orderCount }}</strong><p>含有效已付款商品的订单</p></article><article><span>累计销量</span><strong>{{ stats.salesQuantity }}</strong><p>已售商品件数</p></article><article><span>销售额</span><strong>¥{{ money(stats.salesAmount) }}</strong><p>有效订单商品金额 · 模拟支付</p></article></section>
            <OverviewAnalytics scope="farmer" :identity-id="currentUser?.id" @refresh="loadPanel" @auth-error="loadPanel" />
            <section class="farmer-card farmer-recent"><div class="farmer-card-head"><div><h2>我的商品</h2><p>新提交的商品需要管理员审核后才能上架</p></div><el-button link @click="navigate('products')">查看全部 ↗</el-button></div><el-table v-loading="loading" :data="rows" empty-text="还没有商品，先添加一件自家好物吧"><el-table-column label="商品" min-width="250"><template #default="{ row }"><div class="farmer-product-cell"><el-image :src="row.image" fit="cover"><template #error>禾</template></el-image><div><strong>{{ row.name }}</strong><small>{{ row.origin }} · 库存 {{ row.stock }}</small></div></div></template></el-table-column><el-table-column label="售价" width="110"><template #default="{ row }">¥{{ money(row.price) }}</template></el-table-column><el-table-column label="审核状态 / 意见" min-width="190"><template #default="{ row }"><el-tag size="small" :type="row.approvalStatus === 'APPROVED' ? 'success' : row.approvalStatus === 'REJECTED' ? 'danger' : 'warning'">{{ statusText(row.approvalStatus) }}</el-tag><p v-if="row.reviewNote" class="farmer-review-note">驳回原因：{{ row.reviewNote }}</p></template></el-table-column></el-table></section>
          </template>

          <section v-else-if="section === 'products'" class="farmer-card farmer-list-card"><div class="farmer-card-head"><div><h2>农产品管理 <span>{{ total }}</span></h2><p>编辑自家商品、维护库存，查看审核意见；审核通过后可自行上架</p></div><el-button type="primary" @click="editProduct()">＋ 新增商品</el-button></div><el-table v-loading="loading" :data="rows" empty-text="还没有商品"><el-table-column label="商品信息" min-width="240"><template #default="{ row }"><div class="farmer-product-cell"><el-image :src="row.image" fit="cover"><template #error>禾</template></el-image><div><strong>{{ row.name }}</strong><small>{{ row.origin }} · {{ row.unit }}</small></div></div></template></el-table-column><el-table-column label="库存" width="90" prop="stock" /><el-table-column label="价格" width="110"><template #default="{ row }">¥{{ money(row.price) }}</template></el-table-column><el-table-column label="审核 / 意见" min-width="190"><template #default="{ row }"><el-tag size="small" :type="row.approvalStatus === 'APPROVED' ? 'success' : row.approvalStatus === 'REJECTED' ? 'danger' : 'warning'">{{ statusText(row.approvalStatus) }}</el-tag><p v-if="row.reviewNote" class="farmer-review-note">驳回原因：{{ row.reviewNote }}</p></template></el-table-column><el-table-column label="前台状态" width="100"><template #default="{ row }">{{ row.published ? '已上架' : '已下架' }}</template></el-table-column><el-table-column label="操作" width="180" fixed="right"><template #default="{ row }"><el-button link type="primary" @click="editProduct(row)">编辑</el-button><el-button link :type="row.published ? 'warning' : 'success'" @click="togglePublication(row)">{{ row.published ? '下架' : '上架' }}</el-button></template></el-table-column></el-table><div class="farmer-pagination"><el-pagination v-model:current-page="page" background layout="prev, pager, next" :page-size="10" :total="total" @current-change="loadPanel" /></div></section>

          <section v-else-if="section === 'orders'" class="farmer-card farmer-list-card farmer-orders-card">
            <div class="farmer-card-head"><div><h2>订单管理 <span>{{ total }}</span></h2><p>订单按买家订单与本店商品自动分组；每件待发货商品可填写物流单号</p></div></div>
            <!-- 各列按内容收紧；操作列参与普通布局，避免固定列遮住状态。 -->
            <el-table class="farmer-orders-table" v-loading="loading" :data="rows" row-key="orderId" empty-text="暂时还没有产生订单">
              <el-table-column label="订单" width="90"><template #default="{ row }"><strong>#{{ row.orderId }}</strong><small class="farmer-table-sub">{{ time(row.createdAt) }}</small></template></el-table-column>
              <el-table-column label="商品（本店）" width="195"><template #default="{ row }"><div v-for="item in row.items" :key="item.itemId" class="farmer-order-line"><el-image :src="item.image || ''" fit="cover" class="farmer-order-image"><template #error><AccountIcon name="photo" /></template></el-image><div><strong>{{ item.productName }}</strong><small class="farmer-table-sub">¥{{ money(item.price) }} × {{ item.quantity }} · {{ statusText(item.status) }}</small><small v-if="item.trackingNumber" class="farmer-table-sub">物流：{{ item.trackingNumber }}</small></div></div></template></el-table-column>
              <el-table-column label="买家" width="105"><template #default="{ row }"><div>{{ row.buyerNickname }}</div><small class="farmer-table-sub">{{ row.buyerPhone }}</small></template></el-table-column>
              <el-table-column label="件数 / 金额" width="80"><template #default="{ row }">{{ row.totalQuantity }} 件<small class="farmer-table-sub">¥{{ money(row.amount) }}</small></template></el-table-column>
              <el-table-column label="收货信息" min-width="125"><template #default="{ row }"><div>{{ row.recipient }} {{ row.buyerPhone }}</div><small class="farmer-table-sub">{{ row.address }}</small></template></el-table-column>
              <el-table-column label="物流" min-width="120"><template #default="{ row }"><div v-for="shipment in row.shipments" :key="shipment.trackingNumber" class="farmer-shipment-line">{{ shipment.trackingNumber }}<small class="farmer-table-sub">{{ shipment.items.length }} 件 · {{ time(shipment.shippedAt) }}</small></div><small v-if="!row.shipments.length" class="farmer-table-sub">尚未填写物流</small></template></el-table-column>
              <el-table-column label="状态" width="70"><template #default="{ row }">{{ statusText(row.status) }}</template></el-table-column>
              <el-table-column label="操作" width="260">
                <template #default="{ row }">
                  <div v-if="row.canShip" class="farmer-shipment-actions">
                    <div class="farmer-shipment-inputs">
                      <div v-for="item in row.items.filter(item => item.status === 'PAID')" :key="item.itemId" class="farmer-shipment-input">
                        <el-input :model-value="trackingDraft(item)" size="small" placeholder="填写物流单号"
                          :aria-label="'商品 ' + item.productName + ' 的物流单号'" :disabled="busy || loading"
                          @update:model-value="setTrackingDraft(item, $event)">
                          <template #suffix>
                            <el-button link type="primary" size="small" class="shipment-item-button"
                              :aria-label="'发货商品 ' + item.productName" :disabled="busy || loading" @click="shipItem(row, item)">发货</el-button>
                          </template>
                        </el-input>
                      </div>
                    </div>
                    <el-button link type="primary" :disabled="busy || loading" @click="ship(row)">合并发货</el-button>
                  </div>
                  <el-button v-if="row.interventions?.length" link type="warning" @click="interventionOrder = row">介入记录</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div class="farmer-pagination"><el-pagination v-model:current-page="page" background layout="prev, pager, next" :page-size="10" :total="total" @current-change="loadPanel" /></div>
          </section>

          <section v-else-if="section === 'comments'" class="farmer-card farmer-list-card farmer-comments-card">
            <div class="farmer-card-head"><div><h2>评论管理 <span>{{ total }}</span></h2><p>查看顾客对你商品的评价并及时回复</p></div></div>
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
              <el-table-column label="我的回复" min-width="220">
                <template #default="{ row }"><span class="farmer-comment-preview" :class="{ 'farmer-no-reply': !row.reply }">{{ row.reply || '暂未回复' }}</span></template>
              </el-table-column>
              <el-table-column label="操作" width="110">
                <template #default="{ row }"><el-button link type="primary" @click="openComment(row)">{{ row.reply ? '修改回复' : '回复' }}</el-button></template>
              </el-table-column>
            </el-table>
            <div class="farmer-pagination"><el-pagination v-model:current-page="page" background layout="prev, pager, next" :page-size="10" :total="total" @current-change="loadPanel" /></div>
          </section>

          <section v-else class="farmer-card farmer-profile-card">
            <div class="farmer-card-head"><div><h2>农户资料</h2><p>完善经营者和基地信息，帮助顾客了解你的农产品</p></div></div>
            <el-form ref="profileFormRef" v-loading="profileLoading" :model="profileForm" :rules="profileRules"
              :disabled="profileSaving || profileLoading || checkingFarmerProfileImages" label-position="top"
              class="farmer-form farmer-profile-form" @submit.prevent="saveProfile">
              <div class="farmer-form-grid">
                <el-form-item label="申请人姓名" prop="applicantName"><el-input v-model="profileForm.applicantName" maxlength="80" placeholder="请填写经营者姓名" /></el-form-item>
                <el-form-item label="联系电话" prop="contactPhone"><el-input v-model="profileForm.contactPhone" maxlength="11" placeholder="用于买家和平台联系" /></el-form-item>
                <el-form-item label="所在村镇" prop="villageTown"><el-input v-model="profileForm.villageTown" maxlength="120" placeholder="例如：四川省成都市某某镇" /></el-form-item>
                <el-form-item label="基地名称" prop="baseName"><el-input v-model="profileForm.baseName" maxlength="120" placeholder="例如：王家生态农场" /></el-form-item>
              </div>
              <el-form-item label="基地地址" prop="baseAddress"><el-input v-model="profileForm.baseAddress" maxlength="200" placeholder="请填写基地详细地址" /></el-form-item>
              <el-form-item label="农产品类型" prop="productTypes"><el-input v-model="profileForm.productTypes" maxlength="200" placeholder="例如：蔬菜、水果、茶叶、蜂蜜" /></el-form-item>
              <el-form-item label="基地简介" prop="baseIntro"><el-input v-model="profileForm.baseIntro" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="介绍基地规模、种养方式、生产特色等" /></el-form-item>
              <el-form-item label="申请说明 / 经营说明"><el-input v-model="profileForm.applicationNote" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="补充经营理念、合作说明或其他需要展示的信息" /></el-form-item>
              <el-form-item label="基地实拍图片" prop="baseImages">
                <FarmerApplicationImage v-model="profileForm.baseImages" v-model:files="farmerProfileFiles"
                  label="基地实拍图片" :max="8" :disabled="profileSaving || profileLoading"
                  @checking="checkingFarmerProfileImages = $event" @change="validateFarmerProfileImages" />
                <p class="farmer-profile-image-tip">可添加 1 至 8 张基地环境、种养过程或农产品实拍图，不需要上传身份证明。</p>
              </el-form-item>
              <div class="farmer-profile-actions">
                <el-button type="primary" native-type="submit" :loading="profileSaving"
                  :disabled="profileLoading || checkingFarmerProfileImages">保存农户资料</el-button>
                <span v-if="profileForm.updatedAt">最近更新：{{ time(profileForm.updatedAt) }}</span>
              </div>
            </el-form>
          </section>
        </div>
      </main>
    </div>
    <!-- 农户新增和编辑共用右侧抽屉；沿用原字段、校验及提交后重新审核的流程。 -->
    <FarmerCommentDrawer v-model="commentOpen" :comment="selectedComment" @saved="commentReplySaved" />

    <el-drawer
      v-model="productOpen"
      :title="editingId ? '编辑农产品' : '新增农产品'"
      class="product-editor-drawer farmer-product-drawer"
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
      <el-form novalidate id="farmer-product-editor-form" ref="productFormRef" :model="productForm" :rules="productRules" :disabled="saving" label-position="top" @submit.prevent="saveProduct">
        <el-form-item label="商品名称" prop="name"><el-input v-model="productForm.name" maxlength="80" /></el-form-item>
        <div class="farmer-form-grid">
          <el-form-item label="商品分类" prop="category"><el-select v-model="productForm.category"><el-option v-for="name in categories" :key="name" :label="name" :value="name" /></el-select></el-form-item>
          <el-form-item label="产地" prop="origin"><el-input v-model="productForm.origin" maxlength="80" /></el-form-item>
        </div>
        <el-form-item label="商品简介" prop="description"><el-input v-model="productForm.description" type="textarea" :rows="2" maxlength="200" show-word-limit /></el-form-item>
        <div class="farmer-form-grid">
          <el-form-item label="价格（元）" prop="price"><el-input-number v-model="productForm.price" :min="0.01" :precision="2" controls-position="right" /></el-form-item>
          <el-form-item label="库存" prop="stock"><el-input-number v-model="productForm.stock" :min="0" :max="999999" :precision="0" controls-position="right" /></el-form-item>
        </div>
        <div class="farmer-form-grid">
          <el-form-item label="规格" prop="unit"><el-input v-model="productForm.unit" maxlength="30" placeholder="例如：/ 500g" /></el-form-item>
          <el-form-item label="角标"><el-input v-model="productForm.badge" maxlength="30" placeholder="例如：当季现摘" /></el-form-item>
        </div>
        <el-form-item label="商品图片" prop="images">
          <FarmerApplicationImage v-model="productForm.images" v-model:files="productFiles" label="商品图片" :max="8"
            :allow-links="false" show-cover :disabled="saving" @checking="checkingProductImages = $event" @change="validateProductImages" />
          <p class="farmer-product-image-tip">最多 8 张，支持 JPG、PNG，每张不超过 5MB；第一张作为商品封面。</p>
        </el-form-item>
        <!-- 溯源和商品同次提交、同次审核；关闭开关并保存会移除这件商品的溯源资料。 -->
        <section class="farmer-trace-editor">
          <header><div><h3>产地溯源</h3><p>让消费者了解这份农产品从哪里来</p></div><el-switch v-model="provenanceEnabled" active-text="填写溯源" :disabled="saving || checkingAnyImages" /></header>
          <ProductProvenanceForm v-if="provenanceEnabled" :key="productEditVersion" ref="provenanceFormRef" v-model="productForm.provenance" :category="productForm.category" :disabled="saving" @checking="checkingTraceImages = $event" />
          <p v-else class="farmer-product-image-tip">可选填。不填写不会影响商品提交；已有资料关闭后保存将移除溯源展示。</p>
          <p v-if="provenanceEnabled" class="farmer-product-image-tip">溯源信息会随商品提交管理员审核。审核通过并上架后，消费者可在商品详情页查看。</p>
        </section>
      </el-form>
      <!-- 抽屉底栏不随表单滚动；保存期间禁用关闭入口，避免重复提交或误关闭。 -->
      <template #footer>
        <div class="product-editor-actions">
          <el-button :disabled="saving || checkingAnyImages" @click="productOpen = false">取消</el-button>
          <el-button type="primary" native-type="submit" form="farmer-product-editor-form" :loading="saving" :disabled="checkingAnyImages">{{ productSaveText }}</el-button>
        </div>
      </template>
    </el-drawer>
    <el-drawer :model-value="Boolean(interventionOrder)" title="平台售后介入记录" size="560px" class="order-detail-drawer" append-to-body @update:model-value="value => { if (!value) interventionOrder = null; }">
      <template v-if="interventionOrder"><p class="order-intervention-order-id">订单 #{{ interventionOrder.orderId }}</p><OrderInterventionRecords :records="interventionOrder.interventions" /></template>
    </el-drawer>
  </el-config-provider>
</template>
