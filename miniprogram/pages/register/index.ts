import { registerMiniAccount, sendMiniCode } from '../../services/auth';

let countdownTimer: ReturnType<typeof setInterval> | null = null;

Page({
  data: {
    phone: '', agreed: false, showPassword: false, submitting: '', error: '',
    sendingCode: false, countdown: 0
  },
  onLoad(options?: { phone?: string }) {
    if (options?.phone && /^1\d{10}$/.test(options.phone)) this.setData({ phone: options.phone });
  },
  onPhoneInput(event: WechatMiniprogram.Input) {
    this.setData({ phone: event.detail.value, error: '' });
  },
  onAgreement(event: WechatMiniprogram.CheckboxGroupChange) {
    this.setData({ agreed: event.detail.value.includes('agree'), error: '' });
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
      const response = await sendMiniCode(phone, 'REGISTER');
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
      content: '请使用本人的禾风集商城账号，妥善保管密码，不得冒用他人身份或发布虚假、侵权信息。禾风集是毕业设计项目，商品和订单仅供模拟体验。' });
  },
  privacy() {
    wx.showModal({ title: '禾风集隐私政策', showCancel: false, confirmText: '知道了',
      content: '注册时提交的手机号用于创建禾风集账号，密码只在后端以加密摘要保存。个人资料、地址、收藏和购物车会与禾风集网页版同步。' });
  },
  async submit(event: WechatMiniprogram.FormSubmit) {
    const { phone, password, code } = event.detail.value;
    if (!/^1\d{10}$/.test(phone)) { this.setData({ error: '请输入正确的 11 位手机号' }); return; }
    if (password.length < 8 || password.length > 64) { this.setData({ error: '密码需为 8 至 64 位' }); return; }
    if (!/^\d{6}$/.test(code || '')) { this.setData({ error: '请输入 6 位验证码' }); return; }
    if (!this.data.agreed) { this.setData({ error: '请先阅读并同意用户协议和隐私政策' }); return; }
    if (this.data.submitting) return;
    this.setData({ submitting: 'register', error: '' });
    try {
      await registerMiniAccount(phone, password, code, this.data.agreed);
      wx.showToast({ title: '注册成功' });
      wx.switchTab({ url: '/pages/user/index' });
    } catch (error) {
      this.setData({ submitting: '', error: error instanceof Error ? error.message : '注册失败，请稍后重试' });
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
