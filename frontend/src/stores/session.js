/**
 * 登录状态中心：currentUser=null 表示游客；身份只从后端的登录响应或 /auth/me 获取。
 * sessionReady 避免重复恢复，restoreRequest 合并并发查询，sessionVersion 防止旧请求覆盖新身份。
 */
import { ref } from 'vue';
import { authApi } from '../api/auth.js';

// 商城、头像菜单和个人中心共用同一份登录状态，身份仍由后端确认。
export const currentUser = ref(null);
const sessionReady = ref(false);
let restoreRequest;
let sessionVersion = 0;
let restoreGeneration = 0;

/** 登录/注册成功或退出时统一调用；同步通知商城、菜单及收藏/购物袋状态。 */
export function setCurrentUser(user) {
  sessionVersion += 1;
  currentUser.value = user;
  sessionReady.value = true;
}

// 刷新页面时向后端恢复身份；多个组件同时查询时只发送一次请求。
export function restoreSession(force = false) {
  if (!force && sessionReady.value) return Promise.resolve(currentUser.value);
  // 强制刷新时允许替换正在进行的旧请求，保证多标签页切换账号后读取的是最新 Cookie。
  if (!restoreRequest || force) {
    const version = sessionVersion;
    const generation = ++restoreGeneration;
    let request;
    request = authApi.me().then(user => {
      // 登录/退出或另一轮强制刷新后，旧响应不能覆盖最新身份。
      if (version === sessionVersion && generation === restoreGeneration) {
        currentUser.value = user;
        sessionReady.value = true;
      }
      return currentUser.value;
    }).finally(() => {
      if (restoreRequest === request) restoreRequest = undefined;
    });
    restoreRequest = request;
  }
  return restoreRequest;
}

/** 后端成功撤销登录凭证后才清除前端身份，避免退出失败却显示已退出。 */
export async function logoutSession() {
  await authApi.logout();
  setCurrentUser(null);
}
