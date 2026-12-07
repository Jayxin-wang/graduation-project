<!--
可复用的页头账户组件：游客显示登录按钮，普通用户显示头像和悬停菜单，管理员显示后台入口。
普通用户与管理员状态由后端互斥确认；点击头像进入对应页面，退出会同时清理两类旧凭证。
-->
<script setup>
import { computed, ref, watch, onMounted } from 'vue';
import { RouterLink, useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { authErrorMessage } from '../api/auth.js';
import { currentAdmin, restoreAdmin, setCurrentAdmin, logoutAdmin } from '../stores/admin.js';
import { setCurrentUser, logoutSession } from '../stores/session.js';
import { announceIdentityChange } from '../stores/identitySync.js';
import { displayUser as user } from '../stores/profile.js';
import { isCertifiedFarmer } from '../utils/farmer-status.js';

// 刷新商城或从后台返回时，重新确认当前浏览器是否仍有管理员凭证。
onMounted(() => { restoreAdmin().catch(() => {}); });

// farmer 外观沿用农户面板的横排头像与经营名称；默认外观继续供商城和个人中心使用。
defineProps({ variant: { type: String, default: 'default', validator: value => ['default', 'farmer'].includes(value) } });

// 登录表单由父页面 Mall 管理，此组件只发出 login 事件。
defineEmits(['login']);
const router = useRouter();
const menuVisible = ref(false);
const adminMenuVisible = ref(false);
const loggingOut = ref(false);
const avatarFailed = ref(false);
const nickname = computed(() => user.value?.nickname || '禾风集用户');
const isFarmer = computed(() => isCertifiedFarmer(user.value));
const farmerName = computed(() => user.value?.farmerName || nickname.value);
const maskedPhone = computed(() => user.value?.phone?.replace(/^(\d{3})\d{4}(\d{4})$/, '$1****$2') || '欢迎来到禾风集');
watch(() => user.value?.avatarUrl, () => { avatarFailed.value = false; });

/** 普通用户退出：后端会同时撤销普通用户和管理员 Cookie。 */
async function handleCommand(command) {
  if (command === 'logout') {
    if (loggingOut.value) return;
    loggingOut.value = true;
    try {
      await logoutSession();
      setCurrentAdmin(null);
      announceIdentityChange();
      ElMessage.success('已退出登录');
      await router.replace({ name: 'mall' });
    } catch (error) {
      ElMessage.error(authErrorMessage(error));
    } finally {
      loggingOut.value = false;
    }
    return;
  }
  if (command === 'farmer') {
    if (isFarmer.value) await router.push({ name: 'farmer' });
    return;
  }
  if (command === 'settings') { await router.push({ name: 'settings' }); return; }
  await router.push({ name: 'account', query: command === 'overview' ? {} : { tab: command }, hash: command === 'overview' ? '' : '#account-content' });
}

/** 管理员退出：清理管理员和可能遗留的普通用户状态。 */
async function handleAdminCommand(command) {
  if (command === 'admin') {
    await router.push({ name: 'admin' });
    return;
  }
  if (command !== 'logout' || loggingOut.value) return;
  loggingOut.value = true;
  try {
    await logoutAdmin();
    setCurrentUser(null);
    announceIdentityChange();
    ElMessage.success('已退出登录');
    await router.replace({ name: 'mall' });
  } catch (error) {
    ElMessage.error(authErrorMessage(error));
  } finally {
    loggingOut.value = false;
  }
}
</script>

<template>
  <div class="account-menu">
    <!-- 两种身份不能同时展示：普通用户永远不会看到管理员入口。 -->
    <!-- 游客仍然通过原有登录弹窗进入系统。 -->
    <button v-if="!user && !currentAdmin" class="header-icon account-trigger" type="button" aria-label="登录" @click="$emit('login')">
      <span class="account-avatar">
        <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8" r="3.2" /><path d="M5.5 20c.7-3.5 3-5.2 6.5-5.2s5.8 1.7 6.5 5.2" /></svg>
      </span>
      <span class="account-label">登录</span>
    </button>

    <!-- 普通用户：头像点击进入独立个人中心，下拉菜单保留订单等入口。 -->
    <el-dropdown v-else-if="user" trigger="hover" placement="bottom-end" :show-timeout="100" :hide-timeout="180"
      popper-class="account-dropdown" @command="handleCommand" @visible-change="menuVisible = $event">
      <RouterLink :to="{ name: 'account' }" class="header-icon account-trigger" :class="{ 'is-farmer': variant === 'farmer' }" aria-label="进入个人中心"
        aria-haspopup="menu" :aria-expanded="menuVisible">
        <span class="account-avatar is-user">
          <img v-if="user.avatarUrl && !avatarFailed" :src="user.avatarUrl" alt="我的头像" @error="avatarFailed = true" />
          <span v-else>{{ nickname.slice(0, 1) }}</span>
        </span>
        <span v-if="variant === 'farmer'" class="account-farmer-copy">
          <strong :title="farmerName">{{ farmerName }}</strong>
          <small>认证农户</small>
        </span>
        <span v-else class="account-label">{{ nickname }}</span>
      </RouterLink>
      <template #dropdown>
        <el-dropdown-menu>
          <li class="account-menu-summary" role="presentation">
            <strong>{{ nickname }}</strong><span>{{ maskedPhone }}</span>
          </li>
          <el-dropdown-item command="overview">个人中心 <span class="account-menu-arrow">↗</span></el-dropdown-item>
          <el-dropdown-item v-if="isFarmer" command="farmer">农户管理 <span class="account-menu-arrow">↗</span></el-dropdown-item>
          <el-dropdown-item command="orders">我的订单</el-dropdown-item>
          <el-dropdown-item command="favorites">我的收藏</el-dropdown-item>
          <el-dropdown-item command="addresses">收货地址</el-dropdown-item>
          <el-dropdown-item command="settings">设置</el-dropdown-item>
          <el-dropdown-item command="logout" divided :disabled="loggingOut">{{ loggingOut ? '正在退出…' : '退出登录' }}</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>

    <!-- 管理员：头像点击进入后台，菜单只保留后台入口和退出。 -->
    <el-dropdown v-else trigger="hover" placement="bottom-end" :show-timeout="100" :hide-timeout="180"
      popper-class="account-dropdown" @command="handleAdminCommand" @visible-change="adminMenuVisible = $event">
      <RouterLink :to="{ name: 'admin' }" class="header-icon account-trigger" aria-label="进入管理后台"
        aria-haspopup="menu" :aria-expanded="adminMenuVisible">
        <span class="account-avatar is-user">管</span>
        <span class="account-label">管理员</span>
      </RouterLink>
      <template #dropdown>
        <el-dropdown-menu>
          <li class="account-menu-summary" role="presentation">
            <strong>{{ currentAdmin?.nickname || '禾风集管理员' }}</strong><span>{{ currentAdmin?.username }}</span>
          </li>
          <el-dropdown-item command="admin">管理后台 <span class="account-menu-arrow">↗</span></el-dropdown-item>
          <el-dropdown-item command="logout" divided :disabled="loggingOut">{{ loggingOut ? '正在退出…' : '退出登录' }}</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </div>
</template>

<style scoped>
.account-menu { display: flex; align-items: center; gap: 15px; }
.account-trigger:focus-visible { outline: 2px solid var(--green); outline-offset: 5px; border-radius: 4px; }
.account-avatar { overflow: hidden; }
.account-avatar img { width: 100%; height: 100%; object-fit: cover; }
/* 共用同一套下拉交互，仅为农户面板切换页头排版。 */
.account-trigger.is-farmer { flex-direction: row; gap: 10px; min-width: 0; max-width: 240px; padding: 5px 8px; border-radius: 7px; text-align: left; }
.account-trigger.is-farmer:hover { background: #eff4e8; }
.is-farmer .account-avatar { flex-shrink: 0; width: 34px; height: 34px; }
.account-farmer-copy { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.account-farmer-copy strong { overflow: hidden; color: #36533a; font-size: 11px; font-weight: 500; line-height: 1.5; text-overflow: ellipsis; white-space: nowrap; }
.account-farmer-copy small { color: #9ca78f; font-size: 9px; line-height: 1.4; }
@media (max-width: 760px) {
  .account-trigger.is-farmer { gap: 0; padding: 3px; }
  .account-farmer-copy { display: none; }
}
</style>
<style>
/* 下拉菜单由 Element Plus 放在 body 下，使用独立类名控制它的样式。 */
.account-dropdown.el-popper { min-width: 200px; border-color: #e0e7da; border-radius: 10px; box-shadow: 0 10px 32px #223d2817; }
.account-dropdown .el-dropdown-menu { padding: 6px; border-radius: 10px; }
.account-menu-summary { display: flex; flex-direction: column; gap: 5px; padding: 12px 13px 14px; margin-bottom: 5px; border-bottom: 1px solid #edf0e8; }
.account-menu-summary strong { max-width: 175px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: #2c4d35; font-size: 14px; }
.account-menu-summary span { color: #92998a; font-size: 11px; }
.account-dropdown .el-dropdown-menu__item { min-height: 37px; padding: 0 13px; border-radius: 5px; color: #56604f; font-size: 12px; }
.account-dropdown .el-dropdown-menu__item:not(.is-disabled):hover,
.account-dropdown .el-dropdown-menu__item:not(.is-disabled):focus { color: #315e40; background: #eff4e9; }
.account-menu-arrow { margin-left: auto; color: #7d9174; }
</style>
