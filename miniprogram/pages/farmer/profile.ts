import { requireFarmer } from '../../services/auth';
import { getStoredUser, getToken, saveSession } from '../../stores/session';
import { farmerApi, FarmerProfile } from '../../services/farmer';
import { loadFarmerPreviews, uploadFarmerApplicationImage } from '../../services/farmer-application';

function emptyForm() {
  return { applicantName: '', contactPhone: '', villageTown: '', baseName: '', baseAddress: '', productTypes: '',
    baseIntro: '', applicationNote: '', baseImages: [] as string[] };
}

Page({
  data: {
    form: emptyForm(),
    imageUrls: [] as string[], loading: false, saving: false, dirty: false, error: ''
  },
  ownerId: '',
  onShow() {
    if (this.ownerId && this.ownerId !== getStoredUser()?.id) {
      this.setData({ form: emptyForm(), imageUrls: [], dirty: false, error: '账号已切换，请重新打开农户资料' });
      wx.switchTab({ url: '/pages/user/index' });
      return;
    }
    if (!requireFarmer()) return;
    // 选择图片会触发 onShow，同一账号返回时不能覆盖未保存的输入。
    if (!this.data.dirty) void this.refresh();
  },
  async onPullDownRefresh() {
    try {
      if (this.data.saving || this.data.loading) return;
      if (this.data.dirty) {
        const discard = await new Promise<boolean>(resolve => wx.showModal({
          title: '放弃未保存的修改？', content: '刷新会重新读取农户资料，当前修改将丢失。',
          confirmText: '确认刷新', cancelText: '继续编辑',
          success: result => resolve(result.confirm), fail: () => resolve(false)
        }));
        if (!discard) return;
      }
      await this.refresh();
    } finally { wx.stopPullDownRefresh(); }
  },
  async refresh() {
    if (!requireFarmer() || this.data.saving || this.data.loading) return;
    const token = getToken();
    this.ownerId = getStoredUser()!.id;
    this.setData({ loading: true, error: '' });
    try {
      const profile = await farmerApi.profile();
      if (token !== getToken()) return;
      const baseImages = profile.baseImages || [];
      const imageUrls = await loadFarmerPreviews(baseImages);
      if (token === getToken()) this.setData({ form: { ...profile, baseImages }, imageUrls, dirty: false });
    } catch (error) {
      this.setData({ error: (error as Error).message || '资料加载失败，请重试' });
    } finally { this.setData({ loading: false }); }
  },
  onInput(event: InputEvent) {
    this.setData({ ['form.' + event.currentTarget.dataset.field]: event.detail.value, dirty: true });
  },
  chooseImages() {
    if (this.data.saving || this.data.loading || !requireFarmer() || this.ownerId !== getStoredUser()?.id) return;
    const token = getToken();
    const remaining = 8 - this.data.form.baseImages.length;
    if (remaining <= 0) return;
    this.setData({ saving: true });
    wx.chooseMedia({ count: remaining, mediaType: ['image'], sourceType: ['album', 'camera'], sizeType: ['compressed'],
      success: async result => {
        try {
          for (const { tempFilePath } of result.tempFiles) {
            if (token !== getToken()) return;
            const { url } = await uploadFarmerApplicationImage(tempFilePath);
            if (token !== getToken()) return;
            this.setData({ 'form.baseImages': [...this.data.form.baseImages, url],
              imageUrls: [...this.data.imageUrls, tempFilePath], dirty: true });
          }
          wx.showToast({ title: '图片已上传，请保存资料', icon: 'none' });
        } catch (error) {
          wx.showToast({ title: (error as Error).message || '图片上传失败', icon: 'none' });
        } finally { this.setData({ saving: false }); }
      },
      fail: result => {
        this.setData({ saving: false });
        if (!result.errMsg?.toLowerCase().includes('cancel')) wx.showToast({ title: '无法打开图片选择器，请检查授权', icon: 'none' });
      }
    });
  },
  removeImage(event: TapEvent) {
    if (this.data.saving || this.data.loading) return;
    const index = Number(event.currentTarget.dataset.index);
    this.setData({ 'form.baseImages': this.data.form.baseImages.filter((_, i) => i !== index),
      imageUrls: this.data.imageUrls.filter((_, i) => i !== index), dirty: true });
  },
  async saveProfile() {
    if (!requireFarmer() || this.data.saving || this.data.loading || this.ownerId !== getStoredUser()?.id) return;
    const form = this.data.form as FarmerProfile;
    if (!form.applicantName.trim() || !/^1\d{10}$/.test(form.contactPhone) || !form.villageTown.trim() ||
        !form.baseName.trim() || !form.baseAddress.trim() || !form.productTypes.trim() || !form.baseIntro.trim() || !form.baseImages.length) {
      wx.showToast({ title: '请完整填写资料并保留至少一张基地图片', icon: 'none' }); return;
    }
    const token = getToken();
    this.setData({ saving: true });
    try {
      const result = await farmerApi.updateProfile({ ...form, baseImages: [...form.baseImages] });
      if (token !== getToken() || String(result.user.id) !== this.ownerId) return;
      saveSession({ token, user: result.user });
      this.setData({ form: result.profile, dirty: false });
      wx.showToast({ title: '资料已同步', icon: 'success' });
    } catch (error) {
      wx.showModal({ title: '保存失败', content: (error as Error).message || '请稍后重试', showCancel: false });
    } finally { this.setData({ saving: false }); }
  },
  retry() { void this.refresh(); }
});
