/**
 * 路由表：商城 / 与个人中心 /account；使用 hash 模式，浏览器地址中包含 #。
 * beforeEach 是页面访问检查，后端接口自身的鉴权仍由 Spring Security 负责。
 */
import { createRouter, createWebHashHistory } from 'vue-router';
import Mall from '../views/Mall.vue';
import ProductDetail from '../views/ProductDetail.vue';
import Admin from '../views/Admin.vue';
import { restoreAdmin, setCurrentAdmin } from '../stores/admin.js';
import UserCenter from '../views/UserCenter.vue';
import Settings from '../views/Settings.vue';
import Farmer from '../views/Farmer.vue';
import { restoreSession, setCurrentUser } from '../stores/session.js';

const router = createRouter({
  // 使用 # 路由，独立页面刷新时无需另外配置服务器的页面重定向。
  history: createWebHashHistory(),
  routes: [
    { path: '/', name: 'mall', component: Mall, meta: { title: '禾风集 · 把田野的好时节带回家' } },
    // 商品详情对游客开放；收藏和加入购物袋仍需登录。
    { path: '/products/:id', name: 'product-detail', component: ProductDetail, meta: { title: '商品详情 · 禾风集' } },
    { path: '/admin', name: 'admin', component: Admin, meta: { requiresAdmin: true, title: '管理工作台 · 禾风集' } },
    { path: '/account', name: 'account', component: UserCenter, meta: { requiresAuth: true, title: '个人中心 · 禾风集' } },
    { path: '/settings', name: 'settings', component: Settings, meta: { requiresAuth: true, title: '设置 · 禾风集' } },
    { path: '/farmer', name: 'farmer', component: Farmer, meta: { requiresFarmer: true, title: '农户管理 · 禾风集' } },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ],
  // 历史导航优先恢复位置；个人中心栏目统一对齐订单区域，不受下方内容长短影响。
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition;
    // 兼容已有菜单和旧链接中的 #account-content；三个快捷入口现在使用 #account-sections。
    // 同一次切换立即定位，避免平滑滚动途中内容变短造成页面回弹或停在不同高度。
    if (to.name === 'account' && ['#account-sections', '#account-content'].includes(to.hash)) {
      return { el: '#account-sections', top: 16, behavior: 'instant' };
    }
    if (to.name === 'mall' && to.hash === '#products') {
      const products = document.getElementById('products');
      if (products) {
        const top = Number.parseFloat(getComputedStyle(products).scrollMarginTop);
        return { el: products, top, behavior: 'smooth' };
      }
    }
    if (to.hash) return { el: to.hash, behavior: 'smooth' };
    if (to.path !== from.path) return { top: 0, behavior: 'instant' };
    return false;
  }
});

// 直接打开个人中心也要先向后端确认身份；未登录时回到商城登录。
router.beforeEach(async (to, from) => {
  if (to.meta.requiresAdmin) {
    try { if (await restoreAdmin(to.path !== from.path)) return true; }
    catch { setCurrentAdmin(null); }
    return { name: 'mall', query: { login: '1', redirect: to.fullPath } };
  }
  if (to.meta.requiresFarmer) {
    try {
      const user = await restoreSession(to.path !== from.path);
      if (user?.role === 'FARMER' && user?.farmerStatus === 'APPROVED') return true;
      if (user) return { name: 'settings' };
    } catch { setCurrentUser(null); }
    return { name: 'mall', query: { login: '1', redirect: to.fullPath } };
  }
  if (!to.meta.requiresAuth) return true;
  try {
    const user = await restoreSession(to.path !== from.path);
    if (user) return true;
  } catch {
    setCurrentUser(null);
    // 后端暂时不可用时仍可进入商城，登录提交会显示具体连接错误。
  }
  return { name: 'mall', query: { login: '1', redirect: to.fullPath } };
});

router.afterEach(to => { document.title = to.meta.title || '禾风集'; });
export default router;
