import { API_BASE_URL, apiAssetUrl } from '../services/config';

export type UserRole = 'USER' | 'FARMER';
export type SessionUser = {
  id: string; phone?: string; nickname: string; avatarUrl?: string | null;
  gender?: 'male' | 'female' | 'secret' | string; birthday?: string | null;
  region?: string; signature?: string; email?: string | null; profileUpdatedAt?: string | null;
  role: UserRole; farmerStatus?: string; farmerName?: string; farmerContact?: string; farmerIntro?: string;
};
export type Session = { token: string; user: SessionUser };

// 只持久化凭证。冷启动后先由服务端校验，不能用缓存的角色直接进入农户工作台。
const key = `hefengji:mini-token:${API_BASE_URL}`;
let verifiedUser: SessionUser | null = null;
export function getStoredUser() { return verifiedUser; }
export function getToken(): string {
  const token = wx.getStorageSync(key);
  return typeof token === 'string' && /^[A-Za-z0-9_-]{43}$/.test(token) ? token : '';
}
export function saveSession({ token, user }: Session) {
  if (!/^[A-Za-z0-9_-]{43}$/.test(token) || !user?.id || !user.nickname || !['USER', 'FARMER'].includes(user.role)) {
    throw new Error('账号信息无效，请重新登录');
  }
  wx.setStorageSync(key, token);
  verifiedUser = { ...user, id: String(user.id), avatarUrl: apiAssetUrl(user.avatarUrl) || null };
}
export function clearSession() {
  verifiedUser = null;
  wx.removeStorageSync(key);
}
