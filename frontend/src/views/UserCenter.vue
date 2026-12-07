<!--
独立个人中心页面，由 router 的 /account 路由加载，进入前需通过登录校验。
上方展示用户资料，下方根据 tab 查询参数切换收藏、购物袋、订单和收货地址。
不要把本地展示资料当作登录凭证；登录身份始终来自后端。
-->
<script setup>
import { computed, ref, onMounted } from 'vue';
import { loadCatalog } from '../stores/catalog.js';
onMounted(loadCatalog);
import { RouterLink, useRoute } from 'vue-router';
import AccountMenu from '../components/AccountMenu.vue';
import AccountIcon from '../components/AccountIcon.vue';
import AccountFavorites from '../components/AccountFavorites.vue';
import AccountBag from '../components/AccountBag.vue';
import AccountOrders from '../components/AccountOrders.vue';
import { useOrderCounts } from '../composables/useOrderCounts.js';
import AccountAddresses from '../components/AccountAddresses.vue';
import ProfileEditor from '../components/ProfileEditor.vue';
import { displayUser as user } from '../stores/profile.js';
import { cartCount } from '../stores/cart.js';
import { favoritesCount } from '../stores/favorites.js';
import { ageFromBirthday } from '../utils/profile-meta.js';
import { isCertifiedFarmer } from '../utils/farmer-status.js';

const route = useRoute();
const { counts: orderCounts, failed: orderCountsFailed, refresh: refreshOrderCounts } = useOrderCounts();
// 弹窗编辑状态与图片预览状态分开，点击头像只预览，点击铅笔才编辑。
const editorOpen = ref(false);
const previewAvatarUrl = ref('');
// 未指定栏目时默认显示收藏；所有快捷入口都在个人中心内切换内容。
const activeTab = computed(() => ['favorites', 'bag', 'orders', 'addresses'].includes(route.query.tab) ? route.query.tab : 'favorites');
// 入口跟随后端返回的认证状态变化；普通用户、待审核和已失去身份的账号不显示。
const isFarmer = computed(() => isCertifiedFarmer(user.value));
const nickname = computed(() => user.value?.nickname || '禾风集用户');
const tabTitle = computed(() => ({ favorites: '我的收藏', bag: '购物袋', orders: '我的订单', addresses: '收货地址' })[activeTab.value]);
const gender = computed(() => ['male', 'female'].includes(user.value?.gender) ? user.value.gender : 'secret');
const genderLabel = computed(() => ({ male: '男', female: '女', secret: '性别保密' })[gender.value]);
// 年龄由生日计算，不额外保存年龄，以免生日过后数据过期。
const age = computed(() => ageFromBirthday(user.value?.birthday));
/** 三个快捷卡片共用订单区域起点，避免栏目内容高度不同导致滚动位置忽上忽下。 */
function contentLink(tab = 'favorites') {
  return { name: 'account', query: tab === 'favorites' ? {} : { tab }, hash: '#account-sections' };
}
// 五个分类映射数据库订单；待评价对应已收货，退款/售后合并取消和模拟退款。
const orderStatuses = [
  { key: 'unpaid', label: '待付款', icon: 'unpaid', empty: '暂无待付款订单', tip: '还没有等待付款的订单，去挑选喜欢的时令好物吧。' },
  { key: 'unshipped', label: '待发货', icon: 'unshipped', empty: '暂无待发货订单', tip: '待发货的订单会显示在这里。' },
  { key: 'unreceived', label: '待收货', icon: 'unreceived', empty: '暂无待收货订单', tip: '发货后的订单会显示在这里，方便查看收货进度。' },
  { key: 'unreviewed', label: '待评价', icon: 'unreviewed' },
  { key: 'afterSale', label: '退款/售后', icon: 'afterSale' }
];
const currentOrderStatus = computed(() => orderStatuses.find(item => item.key === ({ completed: 'unreviewed', cancelled: 'afterSale' }[route.query.status] || route.query.status)));
const activeOrderKey = computed(() => currentOrderStatus.value?.key || 'all');
/** 在 query 中保存订单状态，刷新或复制链接仍可回到同一订单栏目。 */
function orderLink(status = 'all') {
  return { name: 'account', query: { tab: 'orders', ...(status === 'all' ? {} : { status }) }, hash: '#account-sections' };
}
function previewAvatar() {
  if (user.value?.avatarUrl) previewAvatarUrl.value = user.value.avatarUrl;
}
// 顺序按截图调整为：收藏、购物袋、收货地址。
const shortcuts = computed(() => [
  { label: '我的收藏', description: favoritesCount.value ? '已收藏 ' + favoritesCount.value + ' 件好物' : '留住喜欢的时令好物', to: contentLink('favorites'), icon: 'heart', tab: 'favorites' },
  { label: '购物袋', description: cartCount.value ? '已放入 ' + cartCount.value + ' 件好物' : '挑选的好物，都在这里', to: contentLink('bag'), icon: 'bag', tab: 'bag' },
  { label: '收货地址', description: '为每一份新鲜安排去处', to: contentLink('addresses'), icon: 'address', tab: 'addresses' }
]);
</script>

<template>
  <div class="user-center-page">
    <div class="center-announcement">顺时而食 · 把田野的好时节带回家</div>
    <header class="center-header">
      <!-- 品牌区域仅用于展示；返回商城使用右侧的“继续逛商城”入口。 -->
      <div class="brand">
        <span class="brand-symbol" aria-hidden="true"><svg viewBox="0 0 40 40" fill="none"><path d="M20 34V15m0 8c-7 0-11-4-11-10 6 0 10 3 11 8m0-2c0-7 4-12 11-13 0 7-4 12-11 13Zm-7 15c1-5 4-8 7-10 3 2 6 5 7 10" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" /></svg></span>
        <span class="brand-name">禾风集<span>HE FENG JI</span></span>
      </div>
      <div class="center-header-actions">
        <RouterLink :to="{ name: 'mall' }" class="center-back">继续逛商城 <span aria-hidden="true">↗</span></RouterLink>
        <RouterLink :to="{ name: 'settings' }" class="center-back">设置</RouterLink>
        <AccountMenu />
      </div>
    </header>

    <main class="center-main">
      <nav class="center-breadcrumb" aria-label="面包屑导航">
        <RouterLink :to="{ name: 'mall' }">商城首页</RouterLink><span aria-hidden="true">/</span>
        <RouterLink v-if="activeTab !== 'favorites'" :to="{ name: 'account' }">个人中心</RouterLink>
        <span v-else>个人中心</span>
        <template v-if="activeTab !== 'favorites'"><span aria-hidden="true">/</span><span>{{ tabTitle }}</span></template>
      </nav>
      <div class="center-title"><div><p>MY ACCOUNT</p><h1>个人中心</h1></div><span>让每一份新鲜，都有归处。</span></div>

      <!-- 欢迎区展示简要资料；下方统一内容卡片默认显示收藏。 -->
      <section class="center-content" :aria-label="tabTitle">
        <div class="center-welcome" :class="{ 'has-farmer-entry': isFarmer }">
          <button type="button" class="center-welcome-avatar" aria-label="放大预览头像" :disabled="!user?.avatarUrl" :title="user?.avatarUrl ? '放大预览头像' : '尚未设置头像'" @click="previewAvatar">
            <el-avatar :size="96" :src="user?.avatarUrl || undefined">{{ nickname.slice(0, 1) }}</el-avatar>
          </button>
          <div class="center-welcome-info">
            <p class="center-welcome-kicker">WELCOME BACK</p>
            <div class="center-welcome-name">
              <h2>{{ nickname }}</h2>
              <button type="button" class="center-edit-button" aria-label="编辑个人资料" title="编辑个人资料" @click="editorOpen = true">
                <svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="m15 5 4 4M4 20l4.8-1L20 7.8a2.8 2.8 0 0 0-4-4L4.8 15 4 20Z" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" /></svg>
              </button>
            </div>
            <!-- 简要资料放在昵称和签名之间；性别配色为男蓝、女粉。 -->
            <div class="center-profile-tags" aria-label="个人资料标签">
              <span class="center-gender-tag" :class="'is-' + gender"><span v-if="gender !== 'secret'" aria-hidden="true">{{ gender === 'male' ? '♂' : '♀' }}</span>{{ genderLabel }}</span>
              <span class="center-age-tag">{{ age !== null ? age + '岁' : '年龄未设置' }}</span>
              <span class="center-region-tag" :title="user?.region || '地区未设置'"><AccountIcon name="address" />{{ user?.region || '地区未设置' }}</span>
            </div>
            <p class="center-welcome-copy">{{ user?.signature || '今天，也为生活添一份新鲜。' }}</p>
            <RouterLink :to="{ name: 'mall' }" class="center-welcome-link">去逛当季好物 <span aria-hidden="true">→</span></RouterLink>
          </div>
          <!-- 认证农户可从个人主页返回经营面板；路由和后端仍会再次校验农户权限。 -->
          <RouterLink v-if="isFarmer" :to="{ name: 'farmer' }" class="center-farmer-entry">
            <svg viewBox="0 0 24 24" fill="none" aria-hidden="true"><path d="M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z" stroke="currentColor" stroke-width="1.5" stroke-linejoin="round" /></svg>
            进入农户管理 <span aria-hidden="true">↗</span>
          </RouterLink>
          <span class="center-welcome-flower" aria-hidden="true">✳</span>
        </div>

        <!-- 共同滚动起点：订单、三个快捷入口和下方内容一起定位，并为短栏目补足可滚动高度。 -->
        <div id="account-sections" class="center-account-sections">
          <section class="center-orders-card" aria-labelledby="center-orders-title">
            <div class="center-card-heading">
              <h2 id="center-orders-title"><AccountIcon name="orders" />我的订单</h2>
              <RouterLink :to="orderLink()" class="center-orders-all">查看全部订单 <span aria-hidden="true">↗</span></RouterLink>
            </div>
            <button v-if="orderCountsFailed" type="button" class="center-order-count-retry" @click="refreshOrderCounts">订单数量更新失败，点击重试</button>
            <nav class="center-order-statuses" aria-label="我的订单状态">
              <RouterLink v-for="status in orderStatuses" :key="status.key" :to="orderLink(status.key)"
                :class="{ 'is-active': activeTab === 'orders' && activeOrderKey === status.key }"
                :aria-current="activeTab === 'orders' && activeOrderKey === status.key ? 'page' : undefined">
                <span class="center-order-status-icon">
                  <AccountIcon :name="status.icon" />
                  <b v-if="orderCounts[status.key] > 0" class="center-order-count" :data-count-status="status.key" :aria-label="orderCounts[status.key] + '笔' + status.label + '订单'">{{ orderCounts[status.key] > 99 ? '99+' : orderCounts[status.key] }}</b>
                </span>
                <span>{{ status.label }}</span>
              </RouterLink>
            </nav>
          </section>
  
          <nav class="center-shortcuts" aria-label="个人中心快捷入口">
            <RouterLink v-for="item in shortcuts" :key="item.tab" :to="item.to" :data-shortcut="item.tab"
              :class="{ 'is-active': activeTab === item.tab }" :aria-current="activeTab === item.tab ? 'page' : undefined">
              <span class="center-shortcut-icon" aria-hidden="true"><AccountIcon :name="item.icon" /></span>
              <div><strong>{{ item.label }}<b v-if="item.tab === 'bag' && cartCount" class="center-bag-count">{{ cartCount > 99 ? '99+' : cartCount }}</b></strong><small>{{ item.description }}</small></div>
              <span class="center-shortcut-arrow" aria-hidden="true">↗</span>
            </RouterLink>
          </nav>
  
          <!-- 统一内容卡片：收藏、购物袋、订单和地址均在此切换，不跳回商城。 -->
          <section id="account-content" class="center-feature-card center-content-panel" aria-labelledby="account-content-title">
            <div class="center-card-heading">
              <h2 id="account-content-title">{{ tabTitle }}</h2>
              <div class="center-panel-actions">
                <span v-if="activeTab === 'favorites'" class="center-panel-count">共 {{ favoritesCount }} 件收藏</span>
                <span v-if="activeTab === 'bag'" class="center-panel-count">共 {{ cartCount }} 件好物</span>
                <RouterLink v-if="activeTab !== 'favorites'" :to="contentLink()" class="center-return-favorites">返回我的收藏 <span aria-hidden="true">↗</span></RouterLink>
              </div>
            </div>
            <AccountFavorites v-if="activeTab === 'favorites'" />
            <AccountBag v-else-if="activeTab === 'bag'" />
            <div v-else-if="activeTab === 'orders'" id="account-orders">
              <nav class="center-order-filters" aria-label="订单分类">
                <RouterLink :to="orderLink()" :class="{ 'is-active': activeOrderKey === 'all' }" :aria-current="activeOrderKey === 'all' ? 'page' : undefined">全部订单</RouterLink>
                <RouterLink v-for="status in orderStatuses" :key="status.key" :to="orderLink(status.key)"
                  :class="{ 'is-active': activeOrderKey === status.key }" :aria-current="activeOrderKey === status.key ? 'page' : undefined">{{ status.label }}</RouterLink>
              </nav>
              <AccountOrders :filter="activeOrderKey" />
            </div>
            <AccountAddresses v-else-if="activeTab === 'addresses'" />
          </section>
        </div>
      </section>
    </main>
    <footer class="center-footer">禾风集 <span>·</span> 顺时而食，向新而生</footer>
    <ProfileEditor v-model="editorOpen" />
    <!-- 图片查看器支持缩放、旋转与 Esc 关闭，不会触发资料编辑。 -->
    <el-image-viewer v-if="previewAvatarUrl" :url-list="[previewAvatarUrl]" :infinite="false"
      :z-index="3500" teleported hide-on-click-modal @close="previewAvatarUrl = ''" />
  </div>
</template>

<!-- scoped 样式只作用于个人中心组件；品牌色等变量沿用全站样式。 -->
<style scoped>
/* 个人中心整页保持商城的米白与草木绿，主内容改为无侧栏的单列布局。 */
.user-center-page { display: flex; flex-direction: column; min-height: 100vh; background: #f7f8f2; }
.center-announcement { padding: 10px 20px; color: #e8eddc; background: var(--green-dark); text-align: center; font-size: 11px; letter-spacing: 2px; }
.center-header { min-height: 89px; padding: 18px max(6.2%, calc((100vw - 1180px) / 2)); display: flex; align-items: center; justify-content: space-between; gap: 24px; border-bottom: 1px solid var(--line); background: #fcfcf8; }
.center-header-actions { display: flex; align-items: center; gap: 34px; }
.center-back { display: inline-flex; align-items: center; gap: 15px; color: #65725d; font-size: 12px; }
.center-back:hover { color: var(--green); }
.center-main { width: 100%; max-width: 1180px; flex: 1; margin: 0 auto; padding: 25px 24px 48px; }
.center-breadcrumb { display: flex; flex-wrap: wrap; gap: 12px; color: #8b9283; font-size: 11px; }
.center-breadcrumb a:hover { color: var(--green); }
.center-breadcrumb > span:last-child { color: #455a40; }
.center-title { display: flex; align-items: flex-end; justify-content: space-between; gap: 18px; margin: 27px 0; }
.center-title p { margin: 0 0 7px; color: #889a74; font-size: 9px; letter-spacing: 2.5px; }
.center-title h1 { margin: 0; color: #2b482f; font-size: 28px; font-weight: 600; letter-spacing: 2px; }
.center-title > span { padding-bottom: 3px; color: #8c9583; font-size: 12px; }
.center-content { min-width: 0; }
.user-center-page :deep(.el-avatar) { flex-shrink: 0; color: #42623b; border: 1px solid #d7e3ca; background: #edf2e4; font-size: 28px; font-family: var(--font); }

/* 欢迎区域：头像在最前，右侧紧接昵称与铅笔按钮。 */
.center-welcome { position: relative; display: flex; align-items: center; gap: 28px; overflow: hidden; min-height: 202px; padding: 30px 36px; border: 1px solid #dce6ce; border-radius: 10px; background: linear-gradient(110deg, #edf3e3, #f4f5e8); }
.center-welcome-avatar { position: relative; z-index: 1; flex-shrink: 0; display: flex; padding: 0; border: 0; border-radius: 50%; background: transparent; cursor: zoom-in; }
.center-welcome-avatar :deep(.el-avatar) { border: 5px solid #fbfcf4; background: #e2ebd4; font-size: 36px; box-shadow: 0 0 0 1px #d8e3c9; }
.center-welcome-avatar:not(:disabled):hover :deep(.el-avatar) { box-shadow: 0 0 0 2px #a8bc90; }
.center-welcome-info { position: relative; z-index: 1; flex: 1; min-width: 0; }
.center-welcome-kicker { margin: 0 0 11px; color: #819168; font-size: 9px; letter-spacing: 2px; }
.center-welcome-name { display: flex; align-items: center; gap: 10px; }
.center-welcome h2 { min-width: 0; margin: 0; color: #314e30; font-size: 25px; font-weight: 500; line-height: 1.5; overflow-wrap: anywhere; }
.center-edit-button { display: grid; place-items: center; flex-shrink: 0; width: 32px; height: 32px; padding: 6px; border: 1px solid transparent; border-radius: 50%; color: #6a825a; background: #ffffff80; cursor: pointer; transition: background .2s, border-color .2s; }
.center-edit-button svg { width: 17px; height: 17px; }
.center-edit-button:hover { border-color: #bfd0ab; color: #315e40; background: #fffef9; }
.center-edit-button:focus-visible, .center-welcome-avatar:focus-visible { outline: 2px solid #7a956b; outline-offset: 4px; }
.center-welcome-copy { max-width: 680px; margin: 8px 0 18px; color: #7c896d; font-size: 12px; line-height: 1.8; overflow-wrap: anywhere; }
.center-welcome-link { display: inline-flex; align-items: center; gap: 23px; color: #365e35; font-size: 11px; }
.center-welcome-link:hover { text-decoration: underline; }
.center-welcome-flower { position: absolute; right: 36px; top: 11px; color: #dde7c8; font-size: 174px; line-height: 1; transform: rotate(18deg); pointer-events: none; }

/* 农户专属入口放在欢迎卡片右下角，正文预留宽度，避免长签名遮挡按钮。 */
.center-welcome.has-farmer-entry .center-welcome-info { padding-right: 185px; }
.center-farmer-entry { position: absolute; z-index: 1; right: 30px; bottom: 24px; display: inline-flex; align-items: center; gap: 9px; min-height: 38px; padding: 0 15px; border: 1px solid #315e40; border-radius: 6px; background: #315e40; color: #fffef7; font-size: 12px; line-height: 1.4; transition: background .2s, box-shadow .2s; }
.center-farmer-entry svg { width: 16px; height: 16px; flex-shrink: 0; }
.center-farmer-entry > span { margin-left: 6px; }
.center-farmer-entry:hover { background: #254c33; box-shadow: 0 4px 12px #315e4020; }
.center-farmer-entry:focus-visible { outline: 2px solid #7a956b; outline-offset: 4px; }
/* 窄屏为按钮留出独立一行，保留头像、昵称和签名的阅读宽度。 */
@media (max-width: 760px) {
  .center-welcome.has-farmer-entry { padding-bottom: 82px; }
  .center-welcome.has-farmer-entry .center-welcome-info { padding-right: 0; }
  .center-farmer-entry { right: 22px; bottom: 20px; }
}
@media (max-width: 380px) { .center-farmer-entry { right: 16px; } }

/* 订单独占一行，五个状态等宽排列，点击后进入对应分类。 */
.center-account-sections { display: flex; flex-direction: column; margin-top: 18px; min-height: calc(100dvh - 16px - 48px - 64px); scroll-margin-top: 16px; }
/* 预留的 16px 是定位后的顶部留白，48px 是主区域底部间距，64px 是页脚高度。
   内容较少时由白色内容卡片填满剩余空间，防止浏览器在页底提前截断滚动。内容较多时正常向下延伸。 */
.center-orders-card { flex-shrink: 0; margin-top: 0; padding: 21px 28px 13px; border: 1px solid #e2e7d9; border-radius: 10px; background: #fffefa; }
.center-orders-card .center-card-heading { padding-bottom: 16px; }
.center-orders-card h2 { display: flex; align-items: center; gap: 10px; }
.center-orders-card h2 svg { width: 19px; height: 19px; color: #8b9f72; }
.center-orders-all { display: inline-flex; align-items: center; gap: 14px; color: #94a087; font-size: 11px; }
.center-orders-all:hover { color: #315e40; }
.center-order-statuses { display: grid; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; padding-top: 10px; }
.center-order-statuses > a { display: flex; align-items: center; justify-content: center; flex-direction: column; gap: 10px; min-width: 0; min-height: 88px; padding: 12px 8px; border-radius: 7px; color: #66785a; font-size: 12px; text-align: center; transition: background .2s, color .2s; }
.center-order-statuses > a:hover, .center-order-statuses > a.is-active { color: #315e40; background: #f0f5e9; }
.center-order-status-icon { position: relative; display: flex; color: #8da274; }
.center-order-count { position:absolute; top:-8px; left:calc(100% - 7px); min-width:19px; height:19px; padding:0 5px; box-sizing:border-box; display:inline-flex; align-items:center; justify-content:center; border:2px solid #fff; border-radius:12px; background:#df5853; color:#fff; font-size:10px; font-weight:600; line-height:1; white-space:nowrap; box-shadow:0 1px 3px #b54c4520; }
.center-order-count-retry { display:block; margin:8px 0 0 auto; padding:0; border:0; background:transparent; color:#a17c52; font:inherit; font-size:11px; cursor:pointer; }
.center-order-status-icon svg { width: 29px; height: 29px; }
.center-order-statuses > a.is-active .center-order-status-icon { color: #557b47; }
.center-order-filters { display: flex; gap: 25px; overflow-x: auto; margin-top: 15px; padding: 0 1px; border-bottom: 1px solid #edf0e6; }
.center-order-filters > a { flex-shrink: 0; padding: 12px 1px; border-bottom: 2px solid transparent; color: #9aa48e; font-size: 12px; white-space: nowrap; }
.center-order-filters > a.is-active { border-color: #557b47; color: #315e40; }
.center-order-filters > a:hover { color: #315e40; }
.center-order-results { scroll-margin-top: 24px; }
.center-empty-icon svg { width: 35px; height: 35px; }

/* 收藏、地址、购物袋三张卡片均分下一行。 */
.center-shortcuts { flex-shrink: 0; display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; margin: 18px 0; }
.center-shortcuts a { display: flex; align-items: center; gap: 15px; min-width: 0; padding: 23px 25px; border: 1px solid #e2e7d9; border-radius: 8px; background: #fffefa; transition: border-color .2s, box-shadow .2s; }
.center-shortcuts a:hover, .center-shortcuts a.is-active { border-color: #b7c9a4; box-shadow: 0 5px 16px #39572c0a; }
.center-shortcuts a.is-active { background: #f0f5e9; }
.center-shortcut-icon { display: flex; flex-shrink: 0; color: #8b9f72; }
.center-shortcut-icon svg { width: 27px; height: 27px; stroke: currentColor; stroke-width: 1.2; fill: none; }
.center-shortcuts a div { flex: 1; min-width: 0; }
.center-shortcuts strong { display: flex; align-items: center; gap: 7px; color: #45573e; font-size: 13px; font-weight: 500; }
.center-shortcuts small { display: block; margin-top: 7px; color: #99a08f; font-size: 10px; line-height: 1.5; }
.center-shortcut-arrow { color: #8a9978; font-size: 14px; }

/* 展示保存后的资料。所在地与收货地址为两个独立字段。 */
.center-feature-card { padding: 25px 30px; border: 1px solid #e2e7d9; border-radius: 10px; background: #fffefa; }
.center-card-heading { display: flex; align-items: center; justify-content: space-between; gap: 18px; padding-bottom: 19px; border-bottom: 1px solid #edf0e6; }
.center-card-heading h2 { margin: 0; color: #43563c; font-size: 15px; font-weight: 500; }
.center-card-heading > span { color: #a0a692; font-size: 10px; }
.center-welcome-avatar:disabled { cursor: default; }
.center-bag-count { display: inline-grid; place-items: center; min-width: 18px; height: 18px; padding: 0 4px; border-radius: 10px; background: #eaf1df; color: #73885d; font-size: 10px; font-weight: 500; }
.center-empty-state { display: flex; align-items: center; flex-direction: column; justify-content: center; min-height: 340px; padding: 45px 15px; text-align: center; }
.center-empty-icon { display: grid; place-items: center; width: 80px; height: 80px; margin-bottom: 22px; border-radius: 50%; background: #f0f4e9; color: #9eaf89; font-size: 35px; }
.center-empty-state h3 { margin: 0; color: #536348; font-size: 18px; font-weight: 500; }
.center-empty-state p { margin: 14px 0 27px; color: #98a18d; font-size: 12px; line-height: 1.8; }
.center-primary-link { display: inline-flex; align-items: center; gap: 28px; padding: 11px 22px; border-radius: 4px; color: #fcfdf8; background: var(--green); font-size: 12px; }
.center-primary-link:hover { background: var(--green-dark); }
.center-footer { min-height: 64px; padding: 23px; border-top: 1px solid #e5e9dc; color: #919c84; font-size: 11px; letter-spacing: 1px; text-align: center; }
.center-footer span { padding: 0 8px; }
@media (max-width: 850px) {
  .center-shortcuts { gap: 10px; }
  .center-shortcuts a { padding: 20px 15px; gap: 10px; }
  .center-shortcuts small { font-size: 9px; }
}
@media (max-width: 600px) {
  .center-header { padding: 18px 22px; }
  .center-header-actions { gap: 20px; }
  .center-back { gap: 7px; font-size: 11px; }
  .center-main { padding: 20px 16px 36px; }
  .center-title { margin: 24px 0; }
  .center-title h1 { font-size: 24px; }
  .center-title > span { display: none; }
  .center-welcome { gap: 18px; min-height: 185px; padding: 25px 22px; }
  .center-welcome-avatar :deep(.el-avatar) { width: 70px; height: 70px; --el-avatar-size: 70px; border-width: 4px; font-size: 28px; }
  .center-welcome h2 { font-size: 20px; }
  .center-welcome-name { align-items: flex-start; gap: 7px; }
  .center-edit-button { width: 27px; height: 27px; margin-top: 2px; padding: 5px; }
  .center-edit-button svg { width: 15px; height: 15px; }
  .center-welcome-copy { margin-bottom: 13px; font-size: 11px; }
  .center-welcome-flower { right: -25px; top: 25px; font-size: 150px; opacity: .55; }
  .center-account-sections { margin-top: 13px; min-height: calc(100dvh - 16px - 36px - 64px); }
  .center-orders-card { margin-top: 0; padding: 18px 14px 9px; }
  .center-orders-card .center-card-heading { padding: 0 3px 13px; }
  .center-orders-all { gap: 7px; font-size: 10px; }
  .center-order-statuses { gap: 3px; padding-top: 8px; }
  .center-order-statuses > a { min-height: 84px; padding: 10px 2px; gap: 9px; font-size: 10px; }
  .center-order-statuses > a > span:last-child { display: flex; align-items: flex-start; justify-content: center; min-height: 30px; line-height: 1.5; }
  .center-order-status-icon svg { width: 25px; height: 25px; }
  .center-order-filters { gap: 20px; }
  .center-order-filters > a { font-size: 11px; }
  .center-shortcuts { gap: 8px; margin: 13px 0; }
  .center-shortcuts a { flex-direction: column; align-items: flex-start; gap: 9px; padding: 15px 10px; }
  .center-shortcuts small { margin-top: 6px; }
  .center-shortcuts strong { font-size: 11px; }
  .center-shortcut-arrow { display: none; }
  .center-shortcut-icon svg { width: 23px; height: 23px; }
  .center-feature-card { padding: 23px 20px; }
  .center-empty-state { min-height: 300px; padding: 35px 0; }
  .center-empty-state h3 { font-size: 16px; }
}
@media (max-width: 380px) {
  .center-welcome { gap: 13px; padding: 23px 16px; }
  .center-welcome-avatar :deep(.el-avatar) { width: 58px; height: 58px; --el-avatar-size: 58px; font-size: 24px; }
  .center-welcome h2 { font-size: 18px; }
  .center-welcome-kicker { font-size: 8px; }
}

/* 昵称下方的资料标签，缺失资料时用温和的占位提示。 */
.center-profile-tags { display: flex; align-items: center; flex-wrap: wrap; gap: 7px; margin-top: 10px; }
.center-profile-tags > span { display: inline-flex; align-items: center; gap: 5px; min-height: 23px; max-width: 100%; padding: 3px 9px; border: 1px solid #dfe7d2; border-radius: 4px; color: #8b9a78; background: #f9fbf2c9; font-size: 10px; line-height: 1.5; }
.center-profile-tags .center-gender-tag.is-male { border-color: #d1e3ec; color: #5c91ae; background: #eef7fc; }
.center-profile-tags .center-gender-tag.is-female { border-color: #edd9e2; color: #b17c95; background: #fcf1f6; }
.center-gender-tag > span { font-size: 12px; line-height: 1; }
.center-region-tag svg { flex-shrink: 0; width: 12px; height: 12px; }
.center-profile-tags .center-region-tag { overflow-wrap: anywhere; }
.center-content-panel { flex: 1 0 auto; scroll-margin-top: 24px; }
.center-panel-actions { display: flex; align-items: center; flex-wrap: wrap; justify-content: flex-end; gap: 17px; }
.center-panel-count { color: #a0a692; font-size: 10px; }
.center-return-favorites { color: #7c9166; font-size: 11px; }
.center-return-favorites:hover { color: #315e40; }
.center-welcome-avatar:disabled { cursor: default; }
@media (max-width: 600px) {
  .center-profile-tags { gap: 5px; margin-top: 8px; }
  .center-profile-tags > span { min-height: 21px; padding: 2px 6px; font-size: 9px; }
  .center-panel-actions { gap: 6px 12px; }
  .center-return-favorites { font-size: 10px; }
}
@media (max-width: 380px) {
  .center-header { padding: 16px; gap: 12px; }
  .center-header-actions { gap: 12px; }
  .center-back { font-size: 10px; gap: 5px; }
}
</style>

