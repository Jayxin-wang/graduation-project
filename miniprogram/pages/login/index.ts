import { loginWithCode, loginWithPassword, loginWithWechat, sendLoginCode, wechatStatus } from '../../services/auth';

let countdownTimer: ReturnType<typeof setInterval> | null = null;

Page({
  data: {
    agreed: false, rememberMe: false, phone: '', loginMode: 'password', showPassword: false,
    wechatEnabled: false, submitting: '', error: '', sendingCode: false, countdown: 0
  },
  async onLoad(options?: { phone?: string }) {
    if (options?.phone && /^1\d{10}$/.test(options.phone)) this.setData({ phone: options.phone });
    try {
      const { enabled } = await wechatStatus(true);
      this.setData({ wechatEnabled: enabled });
    } catch { /* 微信配置查询失败时，仍可使用商城账号登录。 */ }
  },
  onAgreement(event: WechatMiniprogram.CheckboxGroupChange) {
    this.setData({ agreed: event.detail.value.includes('agree'), error: '' });
  },
  onRemember(event: WechatMiniprogram.CheckboxGroupChange) {
    this.setData({ rememberMe: event.detail.value.includes('remember') });
  },
  onPhoneInput(event: WechatMiniprogram.Input) {
    this.setData({ phone: event.detail.value, error: '' });
  },
  switchMode(event: WechatMiniprogram.BaseEvent) {
    const mode = (event.currentTarget as { dataset?: { mode?: string } }).dataset?.mode;
    if (mode !== 'password' && mode !== 'code') return;
    this.setData({ loginMode: mode, error: '', showPassword: false });
  },
  togglePassword() {
    this.setData({ showPassword: !this.data.showPassword });
  },
  goForgot() {
    wx.navigateTo({ url: `/pages/forgot-password/index${this.data.phone ? `?phone=${encodeURIComponent(this.data.phone)}` : ''}` });
  },
  goRegister() {
    wx.navigateTo({ url: `/pages/register/index${this.data.phone ? `?phone=${encodeURIComponent(this.data.phone)}` : ''}` });
  },
  async sendCode(event?: WechatMiniprogram.BaseEvent) {
    if (this.data.sendingCode || this.data.countdown > 0) return;
    const phone = this.data.phone;
    if (!/^1\d{10}$/.test(phone)) { this.setData({ error: '请先输入正确的 11 位手机号' }); return; }
    this.setData({ sendingCode: true, error: '' });
    try {
      const response = await sendLoginCode(phone);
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
  terms() {
    wx.showModal({ title: '禾风集用户协议', showCancel: false, confirmText: '知道了',
      content: '请使用本人的禾风集商城账号，妥善保管密码，不得冒用他人身份或发布虚假、侵权信息。只有已通过审核的农户可进入农户工作台。\n\n禾风集是毕业设计项目，商品和订单仅供模拟体验，不产生真实支付和发货。' });
  },
  privacy() {
    wx.showModal({ title: '禾风集隐私政策', showCancel: false, confirmText: '知道了',
      content: '手机号、密码和验证码提交给禾风集后端验证。小程序在本机保存登录凭证，用于恢复账号昵称和身份，不保存密码。退出时清除本机凭证。\n\n主动绑定微信后，后端保存微信标识摘要用于快捷登录，可在账号设置中解绑。个人资料、地址、收藏、购物车和订单会与禾风集网页版账号同步，请使用真实且安全的账号资料。' });
  },
  submitLogin(event: WechatMiniprogram.FormSubmit) {
    const { phone, password } = event.detail.value;
    if (!/^1\d{10}$/.test(phone)) { this.setData({ error: '请输入正确的 11 位手机号' }); return; }
    if (this.data.loginMode === 'code') {
      const code = event.detail.value.code || '';
      if (!/^\d{6}$/.test(code)) { this.setData({ error: '请输入 6 位验证码' }); return; }
      return this.signIn('code', () => loginWithCode(phone, code, this.data.agreed, this.data.rememberMe));
    }
    if (!password) { this.setData({ error: '请输入商城账号密码' }); return; }
    return this.signIn('password', () => loginWithPassword(phone, password, this.data.agreed, this.data.rememberMe));
  },
  submitPassword(event: WechatMiniprogram.FormSubmit) {
    this.setData({ loginMode: 'password' });
    return this.submitLogin(event);
  },
  submitWechat() {
    if (this.data.wechatEnabled) return this.signIn('wechat', () => loginWithWechat(this.data.agreed, this.data.rememberMe));
  },
  async signIn(method: string, login: () => Promise<unknown>) {
    if (this.data.submitting) return;
    if (!this.data.agreed) { this.setData({ error: '请先阅读并同意用户协议和隐私政策' }); return; }
    this.setData({ submitting: method, error: '' });
    try {
      await login();
      wx.switchTab({ url: '/pages/user/index' });
    } catch (error) {
      this.setData({ submitting: '', error: error instanceof Error ? error.message : '登录失败，请稍后重试' });
    }
  },
  onUnload() {
    if (countdownTimer) clearInterval(countdownTimer);
    countdownTimer = null;
  }
});
