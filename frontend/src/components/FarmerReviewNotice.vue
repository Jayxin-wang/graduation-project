<!--
全站农户审核结果通知：登录后、切回页面时和可见页面每 15 秒检查一次。
只把“已阅读的结果编号”按账号保存到本机，审核状态/审核意见仍来自 MySQL。
即使关闭通知，设置页仍保留完整结果；新申请和新的审核结果会再次通知。
-->
<script setup>
import { h, onBeforeUnmount, onMounted, watch } from 'vue';
import { useRouter } from 'vue-router';
import { ElNotification } from 'element-plus';
import { currentUser } from '../stores/session.js';
import { latestFarmerApplication, refreshFarmerApplication } from '../stores/farmerApplication.js';
import { farmerResultTitle, farmerResultType } from '../utils/farmer-status.js';

const router = useRouter();
let activeNotice;
let timer;
const shown = new Set();
const storageKey = ownerId => 'he-feng-ji-farmer-review-seen:' + ownerId;
const resultKey = application => [application.id, application.status, application.reviewedAt || ''].join(':');

function seen(ownerId, key) {
  try { return localStorage.getItem(storageKey(ownerId)) === key; } catch { return false; }
}
function acknowledge(ownerId, key) {
  try { localStorage.setItem(storageKey(ownerId), key); } catch { /* 禁用存储时仍可正常收到通知。 */ }
}
function closeNotice(markRead = false) {
  if (!activeNotice) return;
  activeNotice.markRead = markRead;
  activeNotice.handle.close();
  activeNotice = undefined;
}
function check() {
  if (currentUser.value && document.visibilityState !== 'hidden') refreshFarmerApplication().catch(() => {});
}

watch(() => currentUser.value?.id, () => {
  closeNotice();
  shown.clear();
  check();
}, { immediate: true });

watch([() => currentUser.value?.id, latestFarmerApplication], ([ownerId, application]) => {
  if (!ownerId || !application || !['APPROVED', 'REJECTED', 'REVOKED'].includes(application.status)) {
    closeNotice();
    return;
  }
  const key = resultKey(application);
  if (seen(ownerId, key) || shown.has(ownerId + ':' + key)) return;
  closeNotice();
  shown.add(ownerId + ':' + key);
  const approved = application.status === 'APPROVED';
  const notice = { ownerId, key, markRead: true, handle: null };
  const details = approved
    ? '你的农户入驻申请已通过审核，可以进入农户管理面板。'
    : (application.status === 'REVOKED' ? '驳回原因：' : '审核意见：') + (application.reviewNote || '请补充申请资料后重新提交。');
  const openDetails = async () => {
    acknowledge(ownerId, key);
    closeNotice();
    if (currentUser.value?.id === ownerId) await router.push({ name: 'settings' });
  };
  // h() 将审核意见作为纯文本渲染，不能把管理员填写内容当成 HTML。
  notice.handle = ElNotification({
    title: farmerResultTitle(application.status),
    type: farmerResultType(application.status),
    duration: 0,
    customClass: 'farmer-review-notification',
    message: h('div', { class: 'farmer-review-message' }, [
      h('p', details),
      h('button', { type: 'button', onClick: openDetails }, approved ? '查看结果 / 进入管理面板 →' : '查看原因 / 重新申请 →')
    ]),
    onClose: () => {
      if (notice.markRead && currentUser.value?.id === ownerId) acknowledge(ownerId, key);
      if (activeNotice === notice) activeNotice = undefined;
    }
  });
  activeNotice = notice;
});

function handleReadInOtherTab(event) {
  if (activeNotice && event.key === storageKey(activeNotice.ownerId) && event.newValue === activeNotice.key) closeNotice();
}
onMounted(() => {
  timer = window.setInterval(check, 15000);
  window.addEventListener('focus', check);
  document.addEventListener('visibilitychange', check);
  window.addEventListener('storage', handleReadInOtherTab);
});
onBeforeUnmount(() => {
  window.clearInterval(timer);
  window.removeEventListener('focus', check);
  document.removeEventListener('visibilitychange', check);
  window.removeEventListener('storage', handleReadInOtherTab);
  closeNotice();
});
</script>

<template><span hidden aria-hidden="true"></span></template>

<style>
.farmer-review-notification { max-width: calc(100vw - 32px); }
.farmer-review-notification .el-notification__content { text-align: left; }
.farmer-review-message p { margin: 0 0 10px; line-height: 1.8; white-space: pre-wrap; overflow-wrap: anywhere; }
.farmer-review-message button { padding: 0; border: 0; background: transparent; color: #315e40; font-size: 12px; cursor: pointer; text-align: left; }
</style>
