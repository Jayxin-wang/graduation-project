import { clearSession, getStoredUser, getToken, saveSession, Session, SessionUser } from '../stores/session';
import { ApiError, request } from './request';

type WechatStatus = { enabled: boolean; bound: boolean };
type MiniCodeResponse = { message: string; retryAfterSeconds: number; expiresInSeconds: number; developmentCode?: string | null };
export type MiniCodePurpose = 'LOGIN' | 'REGISTER' | 'RESET_PASSWORD';
export function wechatStatus(anonymous = false) {
  return request<WechatStatus>({ url: '/auth/mini-wechat', anonymous });
}

async function wechatCode() {
  try {
    const { code } = await wx.login({ timeout: 8000 });
    if (code) return code;
  } catch { /* 不展示微信接口返回的内部细节。 */ }
  throw new Error('未获取到微信登录凭证，请重试');
}

async function signIn(url: string, data: Record<string, unknown>) {
  const session = await request<Session>({ url, method: 'POST', data, anonymous: true });
  saveSession(session);
  return session.user;
}

export async function updateMiniProfile(input: {
  nickname: string; avatarUrl: string; gender: 'male' | 'female' | 'secret';
  birthday: string | null; region: string; signature: string;
}) {
  const user = getStoredUser();
  const token = getToken();
  if (!user || !token) throw new Error('登录状态已失效，请重新登录');
  const result = await request<{user: SessionUser}>({
    url: '/auth/mini-profile', method: 'PUT',
    data: { expectedUserId: Number(user.id), ...input, importLegacy: false }
  });
  if (token !== getToken()) throw new Error('登录状态已变更，请重试');
  saveSession({ token, user: result.user });
  return getStoredUser()!;
}

export function sendMiniCode(phone: string, purpose: MiniCodePurpose) {
  return request<MiniCodeResponse>({ url: '/auth/mini-codes', method: 'POST', data: { phone, purpose }, anonymous: true });
}

export function sendLoginCode(phone: string) { return sendMiniCode(phone, 'LOGIN'); }

export function loginWithPassword(phone: string, password: string, agreed: boolean, remember = false) {
  return signIn('/auth/mini-password', { phone, password, agreed, remember });
}

export function loginWithCode(phone: string, code: string, agreed: boolean, remember = false) {
  return signIn('/auth/mini-code', { phone, code, agreed, remember });
}

export function registerMiniAccount(phone: string, password: string, code: string, agreed: boolean) {
  return signIn('/auth/mini-register', { phone, password, code, agreed, remember: true });
}

export function resetMiniPassword(phone: string, password: string, code: string) {
  return request<{message: string}>({ url: '/auth/mini-reset-password', method: 'POST', data: { phone, password, code }, anonymous: true });
}

export async function loginWithWechat(agreed: boolean, remember = false) {
  return signIn('/auth/mini-login', { code: await wechatCode(), agreed, remember });
}

export async function changeWechatBinding(bind: boolean, password: string) {
  const token = getToken();
  const data = bind ? { password, code: await wechatCode() } : { password };
  if (!token || token !== getToken()) throw new Error('登录状态已变更，请重试');
  return request<WechatStatus>({ url: bind ? '/auth/mini-bind' : '/auth/mini-unbind', method: 'POST', data });
}

// 启动和「我的」同时校验时合并请求。退出或换号后丢弃前一个账号的迟到响应。
let checking: { token: string; task: Promise<SessionUser | null> } | null = null;
export function restoreSession(): Promise<SessionUser | null> {
  const token = getToken();
  if (!token) return Promise.resolve(null);
  if (checking?.token === token) return checking.task;
  const task = request<{user: SessionUser}>({ url: '/auth/mini-me' }).then(({ user }) => {
    if (token === getToken()) saveSession({ token, user });
    return getStoredUser();
  }).catch(error => {
    if (error instanceof ApiError && error.status === 401) return getStoredUser();
    throw error;
  }).finally(() => { if (checking?.token === token) checking = null; });
  checking = { token, task };
  return task;
}

export async function logout() {
  const token = getToken();
  const revoke = token && request({ url: '/auth/mini-logout', method: 'POST' });
  clearSession();
  try { await revoke; }
  catch (error) {
    if (!(error instanceof ApiError && error.status === 401)) {
      wx.showModal({ title: '已退出本机', content: '未能通知服务器撤销登录，原凭证将在过期后失效。', showCancel: false });
    }
  }
}

export function goLogin() {
  const url = '/pages/login/index';
  wx.navigateTo({
    url,
    fail: () => wx.redirectTo({
      url,
      fail: () => wx.showModal({
        title: '暂时无法打开登录页',
        content: '请在微信开发者工具中重新编译小程序后再试。',
        showCancel: false
      })
    })
  });
}
export function requireLogin() {
  if (getStoredUser()) return true;
  wx.showModal({ title: '请先登录', content: '登录禾风集账号后可继续操作。', confirmText: '去登录',
    success: ({ confirm }) => { if (confirm) goLogin(); } });
  return false;
}

export function requireFarmer() {
  if (getStoredUser()?.role === 'FARMER') return true;
  wx.switchTab({ url: '/pages/user/index' });
  return false;
}

export function requireBuyer() {
  if (!requireLogin()) return false;
  // Farmers retain buyer access after upgrading from a standard account.
  const role = getStoredUser()?.role;
  return role === 'USER' || role === 'FARMER';
}
