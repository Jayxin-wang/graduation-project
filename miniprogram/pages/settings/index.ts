import { changeWechatBinding, logout, requireLogin, wechatStatus } from '../../services/auth';
import { getStoredUser, SessionUser } from '../../stores/session';
import { resetShop } from '../../stores/shop';
import { getFarmerApplication, FarmerApplicationStatus } from '../../services/farmer-application';

Page({
  data: { user: null as SessionUser | null, enabled: false, bound: false, checking: true, failed: false, editing: false, busy: false, error: '', farmerStatus: '' as FarmerApplicationStatus | '', farmerLoading: false },
  onShow() { return this.refresh(); },
  async refresh() {
    this.setData({ user: getStoredUser(), farmerStatus: '', farmerLoading: false });
    if (!getStoredUser()) { wx.switchTab({ url: '/pages/user/index' }); return; }
    if (getStoredUser()?.role === 'USER') void this.refreshFarmerApplication();
    if (this.data.busy) return;
    this.setData({ checking: true, failed: false });
    try {
      const { enabled, bound } = await wechatStatus();
      this.setData({ enabled, bound, checking: false });
    } catch {
      this.setData({ checking: false, failed: true });
      if (!getStoredUser()) wx.switchTab({ url: '/pages/user/index' });
    }
  },
  async refreshFarmerApplication() {
    if (!getStoredUser() || getStoredUser()?.role !== 'USER') return;
    this.setData({ farmerLoading: true });
    try {
      const result = await getFarmerApplication();
      this.setData({ farmerStatus: result.application?.status || '' });
    } catch {
      // 申请状态不是设置页的阻断条件，网络异常时保留入口并允许稍后重试。
    } finally { this.setData({ farmerLoading: false }); }
  },
  openFarmerApply() {
    const user = this.data.user || getStoredUser();
    if (!user) {
      requireLogin();
      return;
    }
    if (user.role !== 'USER') {
      wx.showToast({ title: '当前账号无法申请', icon: 'none' });
      return;
    }
    const url = '/pages/farmer-apply/index';
    wx.navigateTo({
      url,
      fail: (navigateError) => {
        console.warn('[settings] navigateTo farmer apply failed', navigateError);
        wx.redirectTo({
          url,
          fail: (redirectError) => {
            console.warn('[settings] redirectTo farmer apply failed', redirectError);
            // redirectTo 也失败时用 reLaunch 清空页面栈再打开申请页。
            wx.reLaunch({
              url,
              fail: (relaunchError) => {
                console.error('[settings] all farmer apply navigation methods failed', {
                  navigateError, redirectError, relaunchError
                });
                const details = [navigateError, redirectError, relaunchError]
                  .map((item: { errMsg?: string }) => item?.errMsg || '未知错误')
                  .join('；');
                wx.showModal({
                  title: '申请页面暂时打不开',
                  content: '跳转错误：' + details,
                  showCancel: false
                });
              }
            });
          }
        });
      }
    });
  },
  editProfile() { wx.navigateTo({ url: '/pages/profile-edit/index' }); },
  openSecurity() { wx.navigateTo({ url: '/pages/account-security/index' }); },
  toggleBinding() {
    if (this.data.busy || this.data.checking) return;
    if (this.data.failed) return this.refresh();
    if (this.data.enabled) this.setData({ editing: !this.data.editing, error: '' });
  },
  async saveBinding(event: WechatMiniprogram.FormSubmit) {
    if (!this.data.editing || this.data.busy || this.data.checking || this.data.failed) return;
    const password = event.detail.value.password;
    if (!password) { this.setData({ error: '请填写当前账号密码' }); return; }
    this.setData({ busy: true, error: '' });
    try {
      const { bound } = await changeWechatBinding(!this.data.bound, password);
      this.setData({ bound, editing: false });
      wx.showToast({ title: bound ? '已绑定微信' : '已解除绑定' });
    } catch (error) {
      if (!getStoredUser()) { wx.switchTab({ url: '/pages/user/index' }); return; }
      this.setData({ error: error instanceof Error ? error.message : '操作失败，请重试' });
    } finally { this.setData({ busy: false }); }
  },
  clearCache() {
    wx.showModal({
      title: '重置本机数据', content: '仅清理当前账号的购物车、收藏和地址缓存，不删除服务器上的数据和订单，保留登录状态。',
      confirmText: '重置', success: ({ confirm }) => {
        if (!confirm || !getStoredUser()) return;
        resetShop();
        wx.showToast({ title: '已重置' });
      }
    });
  },
  logout() {
    if (this.data.busy) return;
    const result = logout();
    wx.switchTab({ url: '/pages/user/index' });
    return result;
  },
  about() { wx.showModal({ title: '关于禾风集', content: '从田间，到餐桌。\n账号、商品和订单与网页版共用，模拟支付不会扣款。', showCancel: false }); }
});
