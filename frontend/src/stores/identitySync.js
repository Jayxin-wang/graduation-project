/**
 * 浏览器多标签页身份同步。
 *
 * 登录 Cookie 由浏览器自动共享，但 Vue 的 ref 状态只存在于当前标签页。
 * 因此一个标签页切换账号后，其他标签页需要重新向后端读取 /me，不能继续显示旧身份。
 * localStorage 这里只传递“身份已变化”的通知，不保存手机号、密码或登录 Cookie。
 */
import { currentUser, restoreSession, setCurrentUser } from './session.js';
import { currentAdmin, restoreAdmin, setCurrentAdmin } from './admin.js';

const SYNC_KEY = 'he-feng-ji-identity-sync';
let listening = false;
let syncing = false;
let rerunRequested = false;
let appRouter;

/** 通知其他标签页重新读取后端身份；当前标签页不会收到 storage 事件。 */
export function announceIdentityChange() {
  if (typeof window === 'undefined') return;
  try {
    const value = JSON.stringify({ at: Date.now(), id: Math.random().toString(36).slice(2) });
    window.localStorage.setItem(SYNC_KEY, value);
    window.localStorage.removeItem(SYNC_KEY);
  } catch {
    // 禁用 localStorage 时，当前标签页的登录流程仍然可以正常使用。
  }
}

/**
 * 重新读取两套后端身份并收敛为一个身份。
 * 正常情况下后端只会返回用户或管理员其中一个；用户优先规则用于兼容旧的双 Cookie 状态。
 */
async function refreshIdentity() {
  if (syncing) {
    rerunRequested = true;
    return;
  }
  syncing = true;
  try {
    do {
      rerunRequested = false;
      const [member, admin] = await Promise.allSettled([
        restoreSession(true),
        restoreAdmin(true)
      ]);

      // 网络错误不立即抹掉当前身份，避免短暂断网把已登录界面变成游客界面。
      // 接口明确返回 null 时，两个 store 已经在各自的 restore 方法中清空状态。
      if (member.status === 'fulfilled' && member.value && currentAdmin.value) {
        setCurrentAdmin(null);
      } else if (admin.status === 'fulfilled' && admin.value && currentUser.value) {
        setCurrentUser(null);
      }
    } while (rerunRequested);

    // 其他标签页切换/退出后，已打开的后台或个人中心也必须离开失效身份的页面。
    // 路由跳转放在两个查询结束后，避免把正在恢复中的身份误判成未登录。
    const route = appRouter?.currentRoute.value;
    if (route?.meta.requiresAdmin && !currentAdmin.value) {
      await appRouter.replace(currentUser.value
        ? { name: 'mall' }
        : { name: 'mall', query: { login: '1', redirect: route.fullPath } });
    } else if (route?.meta.requiresAuth && !currentUser.value) {
      await appRouter.replace(currentAdmin.value
        ? { name: 'mall' }
        : { name: 'mall', query: { login: '1', redirect: route.fullPath } });
    }
  } finally {
    syncing = false;
    // 路由跳转期间如果又收到账号变化通知，补做一轮读取，避免丢失最后一次切换。
    if (rerunRequested) refreshIdentity();
  }
}

/** 在应用入口安装一次监听，返回清理函数供测试或热更新使用。 */
export function startIdentitySync(router) {
  if (listening || typeof window === 'undefined') return () => {};
  listening = true;
  appRouter = router;
  const handleStorage = event => {
    if (event.key === SYNC_KEY && event.newValue) refreshIdentity();
  };
  // storage 负责即时同步；回到标签页时再验证一次，兼容暂停的后台页面或本地存储被禁用。
  const handleFocus = () => {
    if (document.visibilityState !== 'hidden') refreshIdentity();
  };
  const handleVisibility = () => {
    if (document.visibilityState === 'visible') refreshIdentity();
  };
  window.addEventListener('storage', handleStorage);
  window.addEventListener('focus', handleFocus);
  document.addEventListener('visibilitychange', handleVisibility);
  return () => {
    window.removeEventListener('storage', handleStorage);
    window.removeEventListener('focus', handleFocus);
    document.removeEventListener('visibilitychange', handleVisibility);
    appRouter = undefined;
    listening = false;
  };
}
