/**
 * 当前用户的农户申请快照。正式状态和审核意见始终读取后端，不从浏览器缓存恢复。
 * 设置页与全站审核通知共用一次请求，避免一个页面更新后另一个页面仍显示旧结果。
 */
import { ref, watch } from 'vue';
import { farmerApi } from '../api/farmer.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser, restoreSession } from './session.js';

export const latestFarmerApplication = ref(null);
export const farmerApplicationLoading = ref(false);
export const farmerApplicationError = ref('');
// 旧后端没有此标记，必须先完成数据库升级和后端重启，才能提交多图申请。
export const farmerApplicationImageLimit = ref(0);
let requestVersion = 0;
let pendingRequest;

// 切换账号立即清空。旧账号的慢请求不能把审核原因带到新账号界面。
watch(() => currentUser.value?.id, () => {
  requestVersion++;
  pendingRequest = undefined;
  latestFarmerApplication.value = null;
  farmerApplicationLoading.value = false;
  farmerApplicationError.value = '';
  farmerApplicationImageLimit.value = 0;
}, { flush: 'sync' });

/** 提交成功后立即展示本次申请，尚未完成的旧 GET 不能覆盖新申请。 */
export function acceptFarmerApplication(ownerId, application) {
  if (currentUser.value?.id !== ownerId || (application?.userId != null && application.userId !== ownerId)) return;
  requestVersion++;
  pendingRequest = undefined;
  farmerApplicationLoading.value = false;
  farmerApplicationError.value = '';
  latestFarmerApplication.value = application;
}

/** 合并并发读取；后台检查失败时保留上次成功结果，并把错误交给设置页展示。 */
export function refreshFarmerApplication() {
  const ownerId = currentUser.value?.id;
  if (!ownerId) return Promise.resolve(null);
  if (pendingRequest) return pendingRequest;
  const version = ++requestVersion;
  farmerApplicationLoading.value = true;
  const request = farmerApi.application().then(async ({ application, maxImagesPerGroup }) => {
    if (version !== requestVersion || currentUser.value?.id !== ownerId) return null;
    if (application?.userId != null && application.userId !== ownerId) return null;
    // 通过、撤销和主动放弃后均向后端更新角色；异步完成后再次核对账号及请求版本。
    if (application && currentUser.value.farmerStatus !== application.status) {
      await restoreSession(true);
    }
    if (version !== requestVersion || currentUser.value?.id !== ownerId) return null;
    latestFarmerApplication.value = application || null;
    farmerApplicationImageLimit.value = Number(maxImagesPerGroup) || 0;
    farmerApplicationError.value = '';
    return application || null;
  }).catch(error => {
    if (version === requestVersion && currentUser.value?.id === ownerId) {
      farmerApplicationError.value = authErrorMessage(error);
    }
    throw error;
  }).finally(() => {
    if (version === requestVersion) {
      pendingRequest = undefined;
      farmerApplicationLoading.value = false;
    }
  });
  pendingRequest = request;
  return request;
}
