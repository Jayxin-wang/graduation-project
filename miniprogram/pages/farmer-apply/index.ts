import { requireLogin } from '../../services/auth';
import { getStoredUser, getToken } from '../../stores/session';
import { getFarmerApplication, submitFarmerApplication, uploadFarmerApplicationImage, loadFarmerPreviews, FarmerApplication } from '../../services/farmer-application';

type ImageGroup = 'identityImages' | 'baseImages';
Page({
  data: {
    user: null as ReturnType<typeof getStoredUser>, loading: true, saving: false, uploading: false,
    error: '', status: '', reviewNote: '', agreed: false, loadFailed: false,
    form: { applicantName: '', contactPhone: '', villageTown: '', baseName: '', baseAddress: '', productTypes: '', baseIntro: '', identityImages: [] as string[], baseImages: [] as string[], applicationNote: '' },
    previews: { identityImages: [] as string[], baseImages: [] as string[] },
    imageGroups: [
      { key: 'identityImages', title: '身份及经营材料证明', hint: '开发阶段可不填，可上传身份证明、营业执照或基地承包证明。', required: false },
      { key: 'baseImages', title: '基地实拍图片', hint: '至少添加 1 张基地环境、种养过程或农产品实拍图片。', required: true },
    ] as { key: ImageGroup; title: string; hint: string; required: boolean }[]
  },
  onLoad() { void this.load(); },
  onShow() {
    if (this.data.user && this.data.user.id !== getStoredUser()?.id) wx.switchTab({ url: '/pages/user/index' });
  },
  async load() {
    if (!requireLogin() || getStoredUser()?.role !== 'USER') { this.setData({ loading: false, loadFailed: true, error: '请使用普通用户账号申请' }); return; }
    const user = getStoredUser();
    const token = getToken();
    this.setData({ user, loading: true, error: '', loadFailed: false });
    try {
      const result = await getFarmerApplication();
      if (token !== getToken()) return;
      const app = result.application;
      const form = this.formFromApplication(app);
      const [identityImages, baseImages] = app?.status === 'PENDING' ? [[], []] : await Promise.all([
        loadFarmerPreviews(form.identityImages), loadFarmerPreviews(form.baseImages)
      ]);
      if (token !== getToken()) return;
      this.setData({ status: app?.status || '', reviewNote: app?.reviewNote || '', form, previews: { identityImages, baseImages } });
    } catch (error) {
      this.setData({ loadFailed: true, error: error instanceof Error ? error.message : '申请状态加载失败，请重试' });
    } finally { this.setData({ loading: false }); }
  },
  formFromApplication(app: FarmerApplication | null) {
    const user = getStoredUser();
    return {
      applicantName: app?.applicantName || user?.nickname || '', contactPhone: app?.contactPhone || user?.phone || '',
      villageTown: app?.villageTown || '', baseName: app?.baseName || '', baseAddress: app?.baseAddress || '',
      productTypes: app?.productTypes || '', baseIntro: app?.baseIntro || '',
      // 兼容 Web 端旧申请记录：历史运营材料也归入小程序的材料证明区域，重新申请时不会丢失。
      identityImages: [...new Set([...(app?.identityImages || []), ...(app?.operationImages || [])])],
      baseImages: app?.baseImages || [],
      applicationNote: app?.applicationNote || ''
    };
  },
  onInput(event: InputEvent) { this.setData({ ['form.' + event.currentTarget.dataset.field]: event.detail.value }); },
  onAgree(event: { detail: { value: string[] } }) { this.setData({ agreed: (event.detail.value || []).length > 0 }); },
  showAgreement() {
    wx.showModal({
      title: '禾风集农户入驻服务协议',
      content: '请确保你提交的姓名、联系电话、基地和农产品资料真实有效。入驻后请遵守平台商品发布、交易和售后管理规则。平台会根据审核结果决定是否开通农户经营权限。',
      showCancel: false,
      confirmText: '我已了解'
    });
  },
  async chooseImages(event: TapEvent) {
    if (this.data.saving || this.data.uploading) return;
    const token = getToken();
    const key = event.currentTarget.dataset.key as ImageGroup;
    const existing = this.data.form[key] as string[];
    if (existing.length >= 8) { wx.showToast({ title: '每类最多添加 8 张', icon: 'none' }); return; }
    wx.chooseMedia({ count: 8 - existing.length, mediaType: ['image'], sourceType: ['album', 'camera'], sizeType: ['compressed'],
      success: async result => {
        const paths = (result.tempFiles || []).map(file => file.tempFilePath).filter(Boolean);
        if (!paths.length || token !== getToken()) return;
        this.setData({ uploading: true, error: '' });
        try {
          const urls: string[] = [];
          for (const filePath of paths) {
            const uploaded = await uploadFarmerApplicationImage(filePath);
            if (token !== getToken()) return;
            urls.push(uploaded.url);
          }
          this.setData({ ['form.' + key]: [...existing, ...urls], ['previews.' + key]: [...(this.data.previews[key] as string[]), ...paths] });
        } catch (error) {
          this.setData({ error: error instanceof Error ? error.message : '图片上传失败，请重试' });
        } finally { this.setData({ uploading: false }); }
      },
      fail: result => { if (!result.errMsg?.toLowerCase().includes('cancel')) wx.showToast({ title: '无法打开图片选择器，请检查授权', icon: 'none' }); }
    });
  },
  removeImage(event: TapEvent) {
    if (this.data.saving || this.data.uploading) return;
    const key = event.currentTarget.dataset.key as ImageGroup;
    const index = Number(event.currentTarget.dataset.index);
    const values = [...(this.data.form[key] as string[])];
    const previews = [...(this.data.previews[key] as string[])];
    values.splice(index, 1);
    previews.splice(index, 1);
    this.setData({ ['form.' + key]: values, ['previews.' + key]: previews });
  },
  async submit() {
    if (this.data.saving || this.data.uploading || this.data.loading || this.data.loadFailed || this.data.status === 'PENDING') return;
    const token = getToken();
    if (!token || this.data.user?.id !== getStoredUser()?.id) { wx.switchTab({ url: '/pages/user/index' }); return; }
    const { form } = this.data;
    const required: Array<[keyof typeof form, string]> = [['applicantName', '申请人姓名'], ['contactPhone', '联系电话'], ['villageTown', '所在村镇'], ['baseName', '种植基地名称'], ['baseAddress', '基地地址'], ['productTypes', '农产品类型'], ['baseIntro', '基地简介'], ['applicationNote', '申请说明']];
    const missing = required.find(([key]) => !String(form[key]).trim());
    if (missing) { this.setData({ error: '请填写' + missing[1] }); return; }
    if (!/^1\d{10}$/.test(form.contactPhone.trim())) { this.setData({ error: '请输入正确的 11 位手机号' }); return; }
    if (!form.baseImages.length) { this.setData({ error: '请至少添加 1 张基地实拍图片' }); return; }
    if (form.baseImages.length > 8 || form.identityImages.length > 8) { this.setData({ error: '每类图片最多 8 张' }); return; }
    if (!this.data.agreed) { this.setData({ error: '请先阅读并同意农户入驻服务协议' }); return; }
    this.setData({ saving: true, error: '' });
    try {
      const result = await submitFarmerApplication({ ...form, agreed: true });
      if (token !== getToken()) return;
      this.setData({ status: result.application?.status || 'PENDING', reviewNote: result.application?.reviewNote || '' });
      wx.showToast({ title: '申请已提交' });
      setTimeout(() => wx.navigateBack(), 500);
    } catch (error) {
      this.setData({ error: error instanceof Error ? error.message : '提交失败，请重试' });
    } finally { this.setData({ saving: false }); }
  },
  goBack() { wx.navigateBack(); }
});
