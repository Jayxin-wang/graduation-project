import { restoreSession } from './services/auth';
import { getStoredUser } from './stores/session';
import { syncAccountData, syncCatalog } from './stores/shop';

App<AppState>({
  globalData: {},
  onShow() {
    void syncCatalog();
    const previous = getStoredUser();
    restoreSession().then(user => {
      if (user) void syncAccountData();
      if (previous && (!user || previous.role !== user.role)) {
        wx.switchTab({ url: '/pages/user/index' });
      } else if (user && !previous) {
        const pages = getCurrentPages();
        const page = pages[pages.length - 1];
        if (page && ['pages/index/index', 'pages/cart/index', 'pages/orders/index', 'pages/assistant/index'].includes(page.route)) page.onShow?.();
      }
    }).catch(() => { /* 网络中断时允许游客浏览，在「我的」提供重新校验入口。 */ });
  }
});
