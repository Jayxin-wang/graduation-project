import { resetMiniPassword, sendMiniCode } from '../../services/auth';

let countdownTimer: ReturnType<typeof setInterval> | null = null;

Page({
  data: {
    phone: '', showPassword: false, submitting: '', error: '', sendingCode: false, countdown: 0
  },
  onLoad(options?: { phone?: string }) {
    if (options?.phone && /^1\d{10}$/.test(options.phone)) this.setData({ phone: options.phone });
  },
  onPhoneInput(event: WechatMiniprogram.Input) {
    this.setData({ phone: event.detail.value, error: '' });
  },
  togglePassword() {
    this.setData({ showPassword: !this.data.showPassword });
  },
  async sendCode() {
    if (this.data.sendingCode || this.data.countdown > 0) return;
    const phone = this.data.phone;
    if (!/^1\d{10}$/.test(phone)) { this.setData({ error: '请先输入正确的 11 位手机号' }); return; }
    this.setData({ sendingCode: true, error: '' });
    try {
      const response = await sendMiniCode(phone, 'RESET_PASSWORD');
      const seconds = Math.max(1, response.retryAfterSeconds || 60);
      this.setData({ sendingCode: false, countdown: seconds });
      this.startCountdown();
      if (response.developmentCode) {
        wx.showModal({ title: '开发环境验证码', content: `当前验证码：${response.developmentCode}`, showCancel: false });
      } else {
        wx.showToast({ title: '验证码已发送', icon: 'none' });
      }
    } catch (error) {
      this.setData({ sendingCode: false, error: error instanceof Error ? error.message : '验证码发送失败，请稍后重试' });
    }
  },
  startCountdown() {
    if (countdownTimer) clearInterval(countdownTimer);
    countdownTimer = setInterval(() => {
      const left = this.data.countdown - 1;
      if (left <= 0) {
        if (countdownTimer) clearInterval(countdownTimer);
        countdownTimer = null;
        this.setData({ countdown: 0 });
      } else this.setData({ countdown: left });
    }, 1000);
  },
  async submit(event: WechatMiniprogram.FormSubmit) {
    const { phone, password, code } = event.detail.value;
    if (!/^1\d{10}$/.test(phone)) { this.setData({ error: '请输入正确的 11 位手机号' }); return; }
    if (password.length < 8 || password.length > 64) { this.setData({ error: '新密码需为 8 至 64 位' }); return; }
    if (!/^\d{6}$/.test(code || '')) { this.setData({ error: '请输入 6 位验证码' }); return; }
    if (this.data.submitting) return;
    this.setData({ submitting: 'reset', error: '' });
    try {
      await resetMiniPassword(phone, password, code);
      this.setData({ submitting: '' });
      wx.showModal({ title: '密码已更新', content: '请使用新密码登录禾风集。', showCancel: false, confirmText: '去登录',
        success: () => wx.redirectTo({ url: `/pages/login/index?phone=${encodeURIComponent(phone)}` }) });
    } catch (error) {
      this.setData({ submitting: '', error: error instanceof Error ? error.message : '密码重置失败，请稍后重试' });
    }
  },
  backToLogin() {
    wx.navigateBack({ fail: () => wx.redirectTo({ url: '/pages/login/index' }) });
  },
  onUnload() {
    if (countdownTimer) clearInterval(countdownTimer);
    countdownTimer = null;
  }
});
