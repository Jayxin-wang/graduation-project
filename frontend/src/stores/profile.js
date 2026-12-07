/**
 * 个人资料共享状态：正式资料统一读取后端返回的 currentUser，保存通过 PUT /api/auth/profile。
 * localStorage 仅用于读取旧版资料并导入一次；服务器已经保存过资料后，旧本地内容不再覆盖它。
 * 头像菜单与个人中心共用 displayUser，因此保存成功会同时更新两处显示。
 */
import { computed, ref, watch } from 'vue';
import { currentUser, setCurrentUser } from './session.js';
import { authApi, authErrorMessage } from '../api/auth.js';
import { announceIdentityChange } from './identitySync.js';

const legacyProfile = ref({});
const attemptedImports = new Set();
export const profileMigrationError = ref('');
const storageKey = id => 'he-feng-ji-profile:' + id;

/** 只读取旧版编辑字段，不从浏览器存储恢复账号、手机号、登录凭证或权限。 */
function readLegacyProfile(id) {
  if (id == null) return {};
  try {
    const value = JSON.parse(localStorage.getItem(storageKey(id)) || '{}');
    if (!value || typeof value !== 'object' || Array.isArray(value)) return {};
    const result = {};
    for (const key of ['nickname', 'avatarUrl', 'gender', 'birthday', 'region', 'signature']) {
      if (typeof value[key] === 'string') result[key] = value[key];
    }
    return result;
  } catch { return {}; }
}

export const hasLegacyProfile = computed(() => !!currentUser.value && !currentUser.value.profileUpdatedAt
  && Object.keys(legacyProfile.value).length > 0);

// 迁移前暂时保留原有外观；服务端资料一经保存，始终以数据库返回值为准。
export const displayUser = computed(() => currentUser.value ? {
  ...currentUser.value,
  ...(hasLegacyProfile.value ? legacyProfile.value : {})
} : null);

/** 统一组装白名单。空生日传 null，配合 Java LocalDate / MySQL DATE。 */
function bodyFor(ownerId, values, importLegacy) {
  return {
    expectedUserId: ownerId,
    nickname: values.nickname.trim(),
    avatarUrl: values.avatarUrl || '',
    gender: values.gender || 'secret',
    birthday: values.birthday || null,
    region: (values.region || '').trim(),
    signature: (values.signature || '').trim(),
    importLegacy
  };
}

/**
 * 响应返回后再次核对账号，避免保存期间切换登录导致旧账号的资料出现在新账号界面。
 * 若另一条更新请求已返回更晚的资料，较旧的响应不覆盖它。
 */
function applySavedProfile(ownerId, user) {
  if (currentUser.value?.id !== ownerId) return false;
  const currentTime = currentUser.value.profileUpdatedAt || '';
  if (!currentTime || !user.profileUpdatedAt || Date.parse(user.profileUpdatedAt) >= Date.parse(currentTime)) setCurrentUser(user);
  profileMigrationError.value = '';
  announceIdentityChange();
  return true;
}

/** 等待服务器提交成功后才更新显示；失败保留弹窗草稿，也不伪造“已保存”。 */
export async function saveProfile(ownerId, values) {
  if (ownerId == null || currentUser.value?.id !== ownerId) {
    throw new Error('登录状态已变化，请重新打开资料编辑窗口');
  }
  const { user } = await authApi.updateProfile(bodyFor(ownerId, values, false));
  if (!applySavedProfile(ownerId, user)) {
    throw new Error('资料已保存到原账号，但当前登录账号已变化，请重新打开个人中心');
  }
}

/**
 * 登录后自动衔接旧版浏览器资料。后端也检查 profileUpdatedAt，并锁住当前用户行：
 * 其他浏览器已经保存过资料时，旧缓存只能读取最新结果，不能再覆盖数据库。
 * 原 localStorage 记录保留为迁移备份；后续显示和保存均不再依赖它。
 */
watch(() => [currentUser.value?.id, currentUser.value?.profileUpdatedAt], async ([id, updatedAt], previous) => {
  if (id !== previous?.[0]) {
    legacyProfile.value = readLegacyProfile(id);
    profileMigrationError.value = '';
  }
  // 新后端明确返回 null 才执行导入；旧后端缺少字段时不发起不存在的接口请求。
  if (id == null || updatedAt !== null || !hasLegacyProfile.value || attemptedImports.has(id)) return;
  attemptedImports.add(id);
  const values = { ...currentUser.value, ...legacyProfile.value };
  try {
    const { user } = await authApi.updateProfile(bodyFor(id, values, true));
    applySavedProfile(id, user);
  } catch (error) {
    if (currentUser.value?.id === id) {
      profileMigrationError.value = authErrorMessage(error);
    }
  }
}, { immediate: true, flush: 'sync' });
