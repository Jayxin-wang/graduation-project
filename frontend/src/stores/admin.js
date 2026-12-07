/** 管理员身份与普通用户独立存储，但同一浏览器的有效身份由登录流程保持互斥。 */
import { ref } from 'vue';
import { adminApi } from '../api/admin.js';

export const currentAdmin = ref(null);
let ready = false;
let pending;
let version = 0;
let generation = 0;

/** 管理员登录、退出或普通用户切换时统一更新后台身份。 */
export function setCurrentAdmin(admin) {
  version += 1;
  ready = true;
  currentAdmin.value = admin;
}

/** 刷新页面或多标签页切换账号时，从后端重新确认管理员 Cookie。 */
export function restoreAdmin(force = false) {
  if (!force && ready) return Promise.resolve(currentAdmin.value);
  // 强制刷新允许替换旧请求，避免切换账号时复用切换前的结果。
  if (!pending || force) {
    const started = version;
    const requestGeneration = ++generation;
    let request;
    request = adminApi.me().then(admin => {
      if (started === version && requestGeneration === generation) {
        currentAdmin.value = admin;
        ready = true;
      }
      return currentAdmin.value;
    }).finally(() => {
      if (pending === request) pending = undefined;
    });
    pending = request;
  }
  return pending;
}

/** 后端成功撤销管理员及普通用户凭证后才清除本地后台身份。 */
export async function logoutAdmin() {
  await adminApi.logout();
  setCurrentAdmin(null);
}
