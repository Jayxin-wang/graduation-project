import { deleteAccount, changeLoginPassword, changeLoginPhone, sendSecurityCode, updateBoundEmail } from '../../services/account-security';
import { clearSession, getStoredUser, getToken, saveSession, SessionUser } from '../../stores/session';
import { resetShop } from '../../stores/shop';

type SecurityAction = 'phone' | 'password' | 'email' | 'delete';
type SecurityForm = {
  currentPassword: string; newPhone: string; newPassword: string; confirmPassword: string;
  email: string; code: string; confirmed: boolean;
};
type CooldownPage = { setData(value: any): void };
const cooldownTimers = new WeakMap<object, ReturnType<typeof setInterval>>();
function stopCooldown(page: object) {
  const timer = cooldownTimers.get(page);
  if (timer) clearInterval(timer);
  cooldownTimers.delete(page);
}
function startCooldown(page: CooldownPage, seconds: number) {
  stopCooldown(page);
  let remaining = Math.max(0, Math.ceil(seconds));
  page.setData({ cooldown: remaining });
  if (!remaining) return;
  const timer = setInterval(() => {
    remaining -= 1;
    page.setData({ cooldown: Math.max(0, remaining) });
    if (remaining <= 0) stopCooldown(page);
  }, 1000);
  cooldownTimers.set(page, timer);
}
function maskedPhone(phone?: string) {
  return phone?.replace(/^(\d{3})\d{4}(\d{4})$/, '$1****$2') || '未同步';
}
function maskedEmail(email?: string | null) {
  if (!email) return '尚未绑定';
  const [name, domain] = email.split('@');
  if (!domain) return '已绑定';
  const visible = name.length <= 2 ? name.slice(0, 1) : name.slice(0, 2);
  return `${visible}***@${domain}`;
}
function makeRows(user: SessionUser) {
  return [
    { key: 'phone', icon: 'security-phone', title: '登录手机号', value: maskedPhone(user.phone), hint: '更换手机号后，使用新号码登录', action: '修改', danger: false },
    { key: 'password', icon: 'security-lock', title: '登录密码', value: '已设置', hint: '定期更换密码，让账号多一份安心', action: '修改', danger: false },
    { key: 'email', icon: 'security-mail', title: '邮箱绑定', value: maskedEmail(user.email), hint: '验证邮箱后保存到你的账号', action: user.email ? '更换' : '去绑定', danger: false },
    { key: 'delete', icon: 'security-trash', title: '注销账号', value: '', hint: '永久删除账号及相关个人数据，请谨慎操作', action: '申请注销', danger: true }
  ];
}const emptyForm = (): SecurityForm => ({
  currentPassword: '', newPhone: '', newPassword: '', confirmPassword: '', email: '', code: '', confirmed: false
});
const actionText: Record<SecurityAction, {title: string; hint: string}> = {
  phone: { title: '修改登录手机号', hint: '验证新手机号后更换登录账号，原有资料会继续保留。' },
  password: { title: '修改登录密码', hint: '修改后，所有设备都需要使用新密码重新登录。' },
  email: { title: '绑定邮箱', hint: '验证邮箱后保存到账号，邮箱暂不作为登录账号。' },
  delete: { title: '注销账号', hint: '注销后账号及关联个人数据将永久删除，无法恢复。' }
};

Page({
  data: {
    user: null as SessionUser | null, phoneLabel: '未同步', emailLabel: '尚未绑定',
    rows: [] as ReturnType<typeof makeRows>,
    action: '' as SecurityAction | '', actionTitle: '', actionHint: '',
    form: emptyForm(), busy: false, sending: false, cooldown: 0,
    error: '', developmentCode: '', codeMessage: ''
  },
  onShow() {
    const user = getStoredUser();
    if (!user) { wx.redirectTo({ url: '/pages/login/index' }); return; }
    this.setData({ user, phoneLabel: maskedPhone(user.phone), emailLabel: maskedEmail(user.email), rows: makeRows(user) });
  },
  onUnload() { stopCooldown(this); },
  openAction(event: TapEvent) {
    const action = event.currentTarget.dataset.action as SecurityAction;
    if (!actionText[action] || this.data.busy || this.data.sending) return;
    stopCooldown(this);
    this.setData({ action, actionTitle: actionText[action].title, actionHint: actionText[action].hint, cooldown: 0,
      form: emptyForm(), error: '', developmentCode: '', codeMessage: '' });
  },
  closeAction() {
    if (this.data.busy || this.data.sending) return;
    this.setData({ action: '', form: emptyForm(), error: '', developmentCode: '', codeMessage: '' });
  },
  onInput(event: InputEvent) {
    const field = event.currentTarget.dataset.field as keyof SecurityForm;
    if (!['currentPassword', 'newPhone', 'newPassword', 'confirmPassword', 'email', 'code'].includes(field)) return;
    this.setData({ [`form.${field}`]: event.detail.value });
    if (this.data.error) this.setData({ error: '' });
  },
  onConfirmed(event: WechatMiniprogram.CheckboxGroupChange) {
    this.setData({ 'form.confirmed': event.detail.value.includes('confirmed') });
  },
  async sendCode() {
    const { action, form, user, sending, busy, cooldown } = this.data;
    if (!action || action === 'password' || !user || sending || busy || cooldown) return;
    if (!form.currentPassword) { this.setData({ error: '请输入当前登录密码' }); return; }
    const target = action === 'phone' ? form.newPhone.trim() : action === 'email' ? form.email.trim().toLowerCase() : '';
    if (action === 'phone') {
      if (!/^1\d{10}$/.test(target)) { this.setData({ error: '请输入正确的 11 位新手机号' }); return; }
      if (target === user.phone) { this.setData({ error: '新手机号与当前手机号相同' }); return; }
    }
    if (action === 'email') {
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(target)) { this.setData({ error: '请输入有效的邮箱地址' }); return; }
      if (target === user.email?.toLowerCase()) { this.setData({ error: '该邮箱已绑定' }); return; }
    }
    const id = Number(user.id);
    if (!Number.isSafeInteger(id) || id <= 0) { this.setData({ error: '账号信息无效，请重新登录' }); return; }
    const actionMap = { phone: 'CHANGE_PHONE', email: 'BIND_EMAIL', delete: 'DELETE_ACCOUNT' } as const;
    this.setData({ sending: true, error: '', developmentCode: '', codeMessage: '' });
    try {
      const result = await sendSecurityCode({ expectedUserId: id, currentPassword: form.currentPassword,
        action: actionMap[action], ...(target ? { target } : {}) });
      if (getStoredUser()?.id !== user.id) return;
      this.setData({ developmentCode: result.developmentCode || '',
        codeMessage: `${result.message}，验证码有效期 ${Math.ceil(result.expiresInSeconds / 60)} 分钟` });
      startCooldown(this, result.retryAfterSeconds);
    } catch (error) {
      if (!getStoredUser()) { wx.switchTab({ url: '/pages/user/index' }); return; }
      this.setData({ error: error instanceof Error ? error.message : '验证码发送失败，请重试' });
    } finally { this.setData({ sending: false }); }
  },
  submitAction() {
    const { action, form, user, busy, sending } = this.data;
    if (!action || !user || busy || sending) return;
    if (!form.currentPassword) { this.setData({ error: '请输入当前登录密码' }); return; }
    if (action === 'phone' && !/^1\d{10}$/.test(form.newPhone.trim())) { this.setData({ error: '请输入正确的 11 位新手机号' }); return; }
    if (action === 'password') {
      if (form.newPassword.length < 8 || form.newPassword.length > 64) { this.setData({ error: '新密码需为 8 至 64 位' }); return; }
      if (form.newPassword !== form.confirmPassword) { this.setData({ error: '两次输入的新密码不一致' }); return; }
    }
    if (action === 'email' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) { this.setData({ error: '请输入有效的邮箱地址' }); return; }
    if (action !== 'password' && !/^\d{6}$/.test(form.code)) { this.setData({ error: '请输入六位验证码' }); return; }
    if (action === 'delete' && !form.confirmed) { this.setData({ error: '请先确认了解账号注销后果' }); return; }
    if (action === 'delete') {
      wx.showModal({ title: '最后确认', content: '注销后账号、资料、地址及相关服务器数据将永久删除，无法恢复。确定注销吗？',
        confirmText: '确认注销', cancelText: '保留账号', confirmColor: '#b96b58',
        success: ({ confirm }) => { if (confirm) void this.performAction(); } });
      return;
    }
    void this.performAction();
  },
  async performAction() {
    const { action, form, user } = this.data;
    if (!action || !user || this.data.busy) return;
    const id = Number(user.id);
    if (!Number.isSafeInteger(id) || id <= 0) { this.setData({ error: '账号信息无效，请重新登录' }); return; }
    const token = getToken();
    this.setData({ busy: true, error: '' });
    try {
      if (action === 'phone') {
        await changeLoginPhone({ expectedUserId: id, currentPassword: form.currentPassword,
          newPhone: form.newPhone.trim(), code: form.code });
        this.finishSession('手机号已修改，请使用新号码登录');
      } else if (action === 'password') {
        await changeLoginPassword({ expectedUserId: id, currentPassword: form.currentPassword,
          newPassword: form.newPassword });
        this.finishSession('密码已修改，请使用新密码登录');
      } else if (action === 'email') {
        const result = await updateBoundEmail({ expectedUserId: id, currentPassword: form.currentPassword,
          email: form.email.trim().toLowerCase(), code: form.code });
        if (token !== getToken() || getStoredUser()?.id !== user.id) throw new Error('登录账号已变化，请重新操作');
        saveSession({ token, user: result.user });
        this.setData({ user: getStoredUser(), emailLabel: maskedEmail(result.user.email), rows: makeRows(result.user), action: '', form: emptyForm() });
        wx.showToast({ title: '邮箱已绑定' });
      } else {
        await deleteAccount({ expectedUserId: id, currentPassword: form.currentPassword, code: form.code, confirmed: true });
        resetShop();
        this.finishSession('账号已注销');
      }
    } catch (error) {
      if (!getStoredUser()) { wx.switchTab({ url: '/pages/user/index' }); return; }
      this.setData({ error: error instanceof Error ? error.message : '操作失败，请重试' });
    } finally { this.setData({ busy: false }); }
  },
  finishSession(message: string) {
    clearSession();
    this.setData({ action: '', form: emptyForm(), user: null });
    wx.showToast({ title: message, icon: 'none', duration: 2200 });
    setTimeout(() => wx.switchTab({ url: '/pages/user/index' }), 500);
  }
});
