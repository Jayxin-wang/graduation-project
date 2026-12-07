<!--
商品详情初稿：/products/:id 中的 id 对应 catalog 中的商品编号。
页面直接复用商品目录、收藏与购物袋 store，不另存一份账号或购物数据。
阅读顺序：商品及图集计算 → 登录与购买事件 → 页头 / 商品主区 / 详情 / 推荐。
-->
<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { RouterLink, useRoute, useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import AccountMenu from '../components/AccountMenu.vue';
import AccountIcon from '../components/AccountIcon.vue';
import ProductReviews from '../components/ProductReviews.vue';
import ShoppingBagDrawer from '../components/ShoppingBagDrawer.vue';
import ProductProvenance from '../components/ProductProvenance.vue';
import { products, siteContent, catalogError, catalogLoading, loadCatalog } from '../stores/catalog.js';
import { currentUser, restoreSession } from '../stores/session.js';
import { currentAdmin } from '../stores/admin.js';
import { favorites, favoritesLoading, favoritesError, toggleFavorite } from '../stores/favorites.js';
import { cart, cartCount, cartLoading, cartError, addCartItem, isOwnProduct, flushCart } from '../stores/cart.js';
import { authErrorMessage } from '../api/auth.js';
import AiAssistant from '../components/AiAssistant.vue';

const route = useRoute();
const router = useRouter();
const initializing = ref(true);
const selectedImage = ref(0);
const quantity = ref(1);
const activeTab = ref('description');
const aiAssistant = ref(null);
function askProduct(question) { aiAssistant.value?.ask(question); }
function openProvenance() {
  activeTab.value = 'provenance';
  document.querySelector('.detail-content')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
}
const reviewCount = ref(null);
const adding = ref(false);
const bagOpen = ref(false), floatVisible = ref(false);

// 切换推荐商品时路由会复用组件，因此商品必须通过 computed 跟随 id 更新。
const product = computed(() => products.find(item => item.id === String(route.params.id)));
const imageList = computed(() => {
  const item = product.value;
  if (!item) return [];
  const extras = Array.isArray(item.images) ? item.images : [];
  // 封面放在第一张，去掉空地址与重复图片；只有一张时就只显示一张。
  return [...new Set([item.image, ...extras].filter(url => typeof url === 'string' && url.trim()))];
});
const mainImage = computed(() => imageList.value[selectedImage.value] || imageList.value[0]);
const priceText = value => Number(value || 0).toFixed(2);
// 已售来自后端订单汇总；旧后端没有这个字段时显示横线，不能误显示为零销量。
const salesQuantity = computed(() => Number.isSafeInteger(product.value?.salesQuantity) && product.value.salesQuantity >= 0 ? product.value.salesQuantity : null);
const salesText = computed(() => {
  const count = salesQuantity.value;
  if (count == null) return '—';
  if (count === 0) return '0';
  // 大于一万时向下截取一位小数，不因四舍五入夸大实际数量。
  if (count >= 10000) return (Math.floor(count / 1000) / 10).toFixed(1).replace(/\.0$/, '') + '万+';
  return count + '+';
});
const specification = computed(() => product.value?.unit?.replace(/^\s*[/／]\s*/, '').trim() || '以商品说明为准');
const stock = computed(() => Number.isSafeInteger(product.value?.stock) && product.value.stock >= 0 ? product.value.stock : null);
const inBag = computed(() => cart.value[product.value?.id] || 0);
const ownProduct = computed(() => Boolean(product.value && isOwnProduct(product.value.id)));
const isFavorite = computed(() => favorites.value.has(product.value?.id));
// 同时考虑库存和购物袋已有数量；999 是现有购物袋接口的单商品数量上限。
const remaining = computed(() => Math.max(0, Math.min(stock.value ?? 999, 999) - inBag.value));
const quantityLimit = computed(() => Math.max(1, remaining.value));
const purchaseWarning = computed(() => {
  if (catalogError.value) return '商品服务暂时无法连接，恢复连接后可加入购物袋。';
  if (cartError.value) return '购物袋同步失败，请刷新页面重试，避免覆盖已有商品。';
  if (ownProduct.value) return '这是您发布的商品，农户不能购买自家商品。';
  if (stock.value === 0) return '这份好物暂时缺货，欢迎稍后再来看看。';
  if (!remaining.value) return '购物袋中该商品已达到当前库存或数量上限。';
  return '';
});
const purchaseDisabled = computed(() => initializing.value || catalogLoading.value || cartLoading.value || adding.value || Boolean(purchaseWarning.value));
const productFacts = computed(() => product.value ? [
  { label: '商品名称', value: product.value.name },
  { label: '商品分类', value: product.value.category },
  { label: '商品产地', value: product.value.origin },
  { label: '销售规格', value: specification.value },
  { label: '商品来源', value: product.value.ownerId != null ? '入驻农户' : '平台选品' },
  { label: '当前库存', value: stock.value == null ? '以结算时校验为准' : `${stock.value} 份` }
] : []);
const relatedProducts = computed(() => {
  if (!product.value) return [];
  const others = products.filter(item => item.id !== product.value.id);
  return [...others.filter(item => item.category === product.value.category), ...others.filter(item => item.category !== product.value.category)].slice(0, 4);
});

watch(() => route.params.id, () => {
  selectedImage.value = 0;
  quantity.value = 1;
  activeTab.value = 'description';
  bagOpen.value = false;
});
watch(quantityLimit, limit => { quantity.value = Math.min(quantity.value || 1, limit); });
watch(() => imageList.value.join('\n'), () => { selectedImage.value = 0; });
watch(favoritesError, error => { if (error) ElMessage.error(error); });

// 页面刷新时重新读取目录及 Cookie 身份；首次加载期间先显示骨架，避免误报商品不存在。
onMounted(async () => {
  updateFloatingActions();
  window.addEventListener('scroll', updateFloatingActions, { passive: true });
  try { await Promise.all([loadCatalog(), restoreSession().catch(() => null)]); }
  finally { initializing.value = false; }
});

// 与商城首页一致：向下浏览超过320px显示浮球；离开详情页时清理监听。
function updateFloatingActions() { floatVisible.value = window.scrollY > 320; }
function scrollToTop() { window.scrollTo({ top: 0, behavior: 'smooth' }); }
onBeforeUnmount(() => window.removeEventListener('scroll', updateFloatingActions));
watch(() => currentUser.value?.id, () => { bagOpen.value = false; });

/** 登录表单仍由商城统一管理，普通用户登录后返回本商品，避免重复开发登录窗口。 */
function goLogin() {
  router.push({ name: 'mall', query: { login: '1', redirect: route.fullPath } });
}
function requireLogin() {
  if (currentUser.value) return true;
  ElMessage.warning(currentAdmin.value ? '请使用普通用户账号登录后购物' : '请先登录或注册后使用此功能');
  goLogin();
  return false;
}
function openBag() {
  if (requireLogin()) bagOpen.value = true;
}
function openFavorites() {
  if (requireLogin()) router.push({ name: 'mall', query: { favorites: '1' }, hash: '#products' });
}
function favoriteProduct() {
  if (!requireLogin() || !product.value || favoritesLoading.value) return;
  toggleFavorite(product.value.id);
}

/** 一次保存所选数量，并等待后台确认后再提示成功；仍复用原来的账号隔离和默认勾选规则。 */
async function addToBag() {
  if (!requireLogin() || !product.value || purchaseDisabled.value) return;
  const id = product.value.id;
  const ownerId = currentUser.value.id;
  const amount = Number(quantity.value);
  if (!Number.isSafeInteger(amount) || amount < 1 || amount > remaining.value) {
    ElMessage.warning('请选择库存范围内的商品数量');
    return;
  }
  adding.value = true;
  try {
    if (!addCartItem(id, amount)) return;
    await flushCart();
    if (currentUser.value?.id === ownerId && product.value?.id === id) ElMessage.success(`已将 ${amount} 份商品加入购物袋`);
  } catch (error) {
    ElMessage.error(authErrorMessage(error));
  } finally {
    adding.value = false;
  }
}
</script>

<template>
  <div class="detail-page">
    <div class="announcement"><span class="announcement-mark"></span><p>{{ siteContent.announcement }}</p></div>
    <header class="site-header detail-header">
      <RouterLink class="brand" :to="{ name: 'mall' }" aria-label="禾风集商城首页">
        <span class="brand-symbol" aria-hidden="true"><svg viewBox="0 0 40 40" fill="none"><path d="M20 34V15m0 8c-7 0-11-4-11-10 6 0 10 3 11 8m0-2c0-7 4-12 11-13 0 7-4 12-11 13Zm-7 15c1-5 4-8 7-10 3 2 6 5 7 10" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" /></svg></span>
        <span class="brand-name">禾风集<span>HE FENG JI</span></span>
      </RouterLink>
      <p class="detail-header-caption">顺时而食，寻味田野</p>
      <div class="header-actions">
        <button class="header-icon" type="button" @click="openFavorites"><AccountIcon name="heart" /><span>收藏</span></button>
        <button class="header-icon" type="button" @click="openBag">
          <span class="bag-icon-wrap"><AccountIcon name="bag" /><span class="bag-count">{{ cartCount }}</span></span><span>购物袋</span>
        </button>
        <AccountMenu @login="goLogin" />
      </div>
    </header>
    <div class="detail-nav">
      <div class="detail-nav-inner"><RouterLink :to="{ name: 'mall' }">商城首页</RouterLink><span class="detail-current">商品详情</span><RouterLink class="detail-back" :to="{ name: 'mall', hash: '#products' }">继续挑选 <span aria-hidden="true">↗</span></RouterLink></div>
    </div>

    <main class="detail-container">
      <nav class="detail-breadcrumb" aria-label="当前位置">
        <RouterLink :to="{ name: 'mall' }">首页</RouterLink><span aria-hidden="true">/</span>
        <span>{{ product?.category || '田野好物' }}</span><span aria-hidden="true">/</span><span aria-current="page">{{ product?.name || '商品详情' }}</span>
      </nav>
      <div v-if="catalogError" class="detail-service-notice" role="status">
        <span>{{ catalogError }}</span><el-button text :loading="catalogLoading" @click="loadCatalog">重新连接</el-button>
      </div>

      <section v-if="initializing" class="detail-loading" aria-label="正在加载商品">
        <el-skeleton :rows="10" animated />
      </section>
      <section v-else-if="!product" class="detail-missing">
        <AccountIcon name="bag" /><h1>{{ catalogError ? '暂时无法获取这份好物' : '这份好物暂时不在架上' }}</h1>
        <p>{{ catalogError ? '请重新连接商品服务后再试。' : '商品可能已下架或链接已失效，去商城看看其他好物吧。' }}</p>
        <el-button type="primary" @click="router.push({ name: 'mall', hash: '#products' })">返回商城</el-button>
      </section>
      <template v-else>
        <!-- 商品主区：左图右文；手机屏幕下按图集、信息、购买操作的顺序纵向排列。 -->
        <section class="detail-overview" aria-labelledby="detail-title">
          <div class="detail-gallery">
            <div class="detail-main-image">
              <el-image v-if="mainImage" :src="mainImage" :alt="product.name" fit="cover" :preview-src-list="imageList" :initial-index="selectedImage" preview-teleported>
                <template #error><div class="detail-image-error"><AccountIcon name="photo" /><span>商品图片暂时无法显示</span></div></template>
              </el-image>
              <div v-else class="detail-image-error"><AccountIcon name="photo" /><span>暂无商品图片</span></div>
              <span v-if="product.badge" class="detail-photo-badge">{{ product.badge }}</span>
              <span v-if="imageList.length" class="detail-image-count">{{ selectedImage + 1 }} / {{ imageList.length }}</span>
            </div>
            <div class="detail-gallery-bottom"><span>商品图集 · 点击大图预览</span><span>{{ imageList.length }} 张图片</span></div>
            <div v-if="imageList.length" class="detail-thumbnails" aria-label="选择商品图片">
              <button v-for="(image, index) in imageList" :key="image" type="button" :class="{ 'is-active': selectedImage === index }" :aria-label="`查看第 ${index + 1} 张商品图片`" :aria-pressed="selectedImage === index" @click="selectedImage = index">
                <el-image :src="image" :alt="`${product.name}图片${index + 1}`" fit="cover"><template #error><AccountIcon name="photo" /></template></el-image>
              </button>
            </div>
          </div>

          <div class="detail-purchase">
            <div class="detail-eyebrow"><span></span>田野好物 <small>FIELD SELECTION</small></div>
            <p class="detail-origin"><AccountIcon name="address" />{{ product.origin }}</p>
            <div class="detail-title-row">
              <span v-if="product.badge" class="detail-title-badge">{{ product.badge }}</span>
              <h1 id="detail-title">{{ product.name }}</h1>
            </div>
            <p class="detail-subtitle">{{ product.description }}</p>
            <div class="detail-tags"><span>{{ product.category }}</span><span v-if="product.badge">{{ product.badge }}</span><span>{{ product.ownerId != null ? '农户商品' : '平台选品' }}</span></div>
            <div class="detail-price-panel">
              <span class="detail-price-caption">商品价格</span>
              <div class="detail-price"><span>¥</span><strong>{{ priceText(product.price) }}</strong><small>{{ product.unit }}</small></div>
              <div class="detail-price-bottom">
                <p>按所选数量计算，实际库存将在提交订单时校验</p>
                <span class="detail-sales" :title="salesQuantity == null ? '销量数据暂未获取' : '累计已售 ' + salesQuantity + ' 份；统计已付款、已发货、已完成的订单，扣除退款'">
                  已售 <strong>{{ salesText }}</strong>
                </span>
              </div>
            </div>
            <dl class="detail-brief">
              <div><dt>产地</dt><dd>{{ product.origin }}</dd></div>
              <div><dt>库存</dt><dd :class="{ 'is-sold-out': stock === 0 }">{{ stock == null ? '以结算时校验为准' : `${stock} 份可售` }}</dd></div>
            </dl>
            <div class="detail-quantity-row">
              <span>购买数量</span>
              <el-input-number v-model="quantity" :min="1" :max="quantityLimit" :step="1" step-strictly :precision="0" :disabled="purchaseDisabled" aria-label="购买数量" />
              <small v-if="inBag">购物袋已有 {{ inBag }} 份</small>
            </div>
            <p v-if="purchaseWarning" class="detail-purchase-warning" role="status">{{ purchaseWarning }}</p>
            <div class="detail-purchase-actions">
              <el-button class="detail-add-button" type="primary" :disabled="purchaseDisabled" :loading="adding" @click="addToBag"><AccountIcon name="bag" />{{ ownProduct ? '自家商品不可购买' : stock === 0 ? '暂时缺货' : '加入购物袋' }}</el-button>
              <el-button class="detail-favorite-button" :class="{ 'is-favorite': isFavorite }" :disabled="initializing || favoritesLoading" :aria-pressed="isFavorite" @click="favoriteProduct"><AccountIcon name="heart" />{{ isFavorite ? '已收藏' : '收藏好物' }}</el-button>
            </div>
            <p class="detail-bag-hint"><button type="button" @click="openBag"><AccountIcon name="bag" />前往购物袋结算 <span aria-hidden="true">→</span></button><span>新加入的商品默认勾选</span></p>
            <div class="detail-demo-note"><AccountIcon name="shield" /><p>毕设演示商城：下单与支付为模拟流程，不产生真实扣款与发货。</p></div>
          </div>
        </section>

        <ProductProvenance v-if="product.provenance" :provenance="product.provenance" :origin="product.origin" :category="product.category" compact @details="openProvenance" />

        <section class="detail-ai-entry" aria-label="小禾苗商品咨询">
          <div><span>禾</span><div><h3>关于这份好物，问问小禾苗</h3><p>结合当前商品资料与产地溯源，为你解答</p></div></div>
          <div class="detail-ai-questions">
            <button type="button" @click="askProduct('介绍一下这个商品的产地溯源')">了解产地溯源 ↗</button>
            <button type="button" @click="askProduct('这个商品应该怎样保存？')">怎样保存 ↗</button>
            <button type="button" @click="askProduct('推荐几款同类商品')">推荐同类好物 ↗</button>
          </div>
        </section>
        <!-- 详情选项卡不编造销量、评价或资质；只展示现有接口提供的信息。 -->
        <section class="detail-content" aria-label="商品详细信息">
          <el-tabs v-model="activeTab">
            <el-tab-pane label="商品详情" name="description">
              <div class="detail-story-layout">
                <article class="detail-story">
                  <span class="detail-section-kicker">ABOUT THIS PRODUCT</span><h2>一份好物，一处来处</h2>
                  <p class="detail-story-origin"><AccountIcon name="address" />{{ product.origin }}</p>
                  <p class="detail-story-copy">{{ product.description || '商家暂未填写商品介绍。' }}</p>
                  <div v-for="(image, index) in imageList" :key="image" class="detail-story-photo">
                    <el-image :src="image" :alt="`${product.name}展示图${index + 1}`" fit="contain" loading="lazy" :preview-src-list="imageList" :initial-index="index" preview-teleported><template #error><div class="detail-image-error"><AccountIcon name="photo" /><span>图片暂时无法显示</span></div></template></el-image>
                  </div>
                </article>
                <aside class="detail-facts-card"><span class="detail-section-kicker">PRODUCT PROFILE</span><h3>好物小档案</h3><dl><div v-for="fact in productFacts" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div></dl><p>信息来自商品发布资料。</p></aside>
              </div>
            </el-tab-pane>
            <el-tab-pane label="产地溯源" name="provenance"><ProductProvenance :provenance="product.provenance" :origin="product.origin" :category="product.category" /></el-tab-pane>
            <el-tab-pane label="商品参数" name="specifications"><dl class="detail-spec-table"><div v-for="fact in productFacts" :key="fact.label"><dt>{{ fact.label }}</dt><dd>{{ fact.value }}</dd></div></dl></el-tab-pane>
            <el-tab-pane :label='reviewCount == null ? &quot;商品评价&quot; : &quot;商品评价（&quot; + reviewCount + &quot;）&quot;' name='reviews'>
              <ProductReviews :product-id='product.id' @count='reviewCount = $event' />
            </el-tab-pane>
            <el-tab-pane label="购买须知" name="notice">
              <div class="detail-notice-copy"><h2>挑选前，先了解这些</h2><ol><li>价格与规格以上方商品信息为准；购物袋中可以调整数量、取消勾选或删除商品。</li><li>收藏和购物袋需要登录，数据按当前账号分别保存。</li><li>库存和商品状态以后台下单校验结果为准，农户账号不能购买自家商品。</li><li>本平台为毕业设计演示系统，订单、支付与物流仅用于功能演示。</li></ol></div>
            </el-tab-pane>
          </el-tabs>
        </section>

        <section v-if="relatedProducts.length" class="detail-related" aria-labelledby="detail-related-title">
          <div class="detail-related-heading"><div><span class="detail-section-kicker">MORE FROM THE FIELDS</span><h2 id="detail-related-title">再逛逛田野好物</h2></div><RouterLink :to="{ name: 'mall', hash: '#products' }">查看全部 <span aria-hidden="true">→</span></RouterLink></div>
          <div class="detail-related-grid"><RouterLink v-for="item in relatedProducts" :key="item.id" class="detail-related-card" :to="{ name: 'product-detail', params: { id: item.id } }"><el-image :src="item.image" :alt="item.name" fit="cover" loading="lazy"><template #error><div class="detail-image-error"><AccountIcon name="photo" /></div></template></el-image><div><span>{{ item.origin }}</span><h3>{{ item.name }}</h3><p><strong>¥{{ priceText(item.price) }}</strong><small>{{ item.unit }}</small></p></div></RouterLink></div>
        </section>
      </template>
    </main>
    <footer class="detail-footer"><RouterLink class="detail-footer-brand" :to="{ name: 'mall' }">禾风集</RouterLink><span>顺时而食 · 把田野的好时节带回家</span><small>毕业设计演示项目 · 非商业交易平台</small></footer>
    <!-- 悬浮入口与页头、结算提示共用 openBag，原地打开购物袋，不切换页面。 -->
    <AiAssistant ref="aiAssistant" :product="product" @login-required="requireLogin" />
    <div v-if="floatVisible" class="floating-actions visible detail-floating-actions" aria-label="商品详情快捷操作">
      <button class="floating-action floating-top" type="button" aria-label="回到顶部" title="回到顶部" @click="scrollToTop"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 3h14M12 20V7m-6 6 6-6 6 6" /></svg></button>
      <button class="floating-action floating-cart" type="button" aria-label="打开购物袋" title="打开购物袋" @click="openBag"><AccountIcon name="bag" /><b v-if="cartCount" class="floating-cart-count">{{ cartCount > 99 ? '99+' : cartCount }}</b></button>
    </div>
    <ShoppingBagDrawer v-model="bagOpen" />
  </div>
</template>

<style scoped src="../styles/product-detail.css"></style>
