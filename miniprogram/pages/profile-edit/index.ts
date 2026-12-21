import { updateMiniProfile } from '../../services/auth';
import { API_BASE_URL } from '../../services/config';
import { getStoredUser, SessionUser } from '../../stores/session';

type Gender = 'male' | 'female' | 'secret';
const genderValues: Gender[] = ['secret', 'male', 'female'];
const genderLabels = ['保密', '男', '女'];

function todayText() {
  const date = new Date();
  const pad = (value: number) => String(value).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

function storedAvatarUrl(value?: string | null) {
  if (!value) return '';
  const origin = API_BASE_URL.replace(/\/api\/?$/, '');
  return value.startsWith(`${origin}/api/`) ? value.slice(origin.length) : value;
}

function getImageInfo(src: string) {
  return new Promise<WechatMiniprogram.GetImageInfoSuccessCallbackResult>((resolve, reject) =>
    wx.getImageInfo({ src, success: resolve, fail: reject }));
}

function compressImage(src: string, width: number, height: number, quality: number) {
  return new Promise<string>((resolve, reject) => wx.compressImage({
    src, compressedWidth: width, compressedHeight: height, quality,
    success: result => resolve(result.tempFilePath), fail: reject
  }));
}

function readBase64(filePath: string) {
  return new Promise<string>((resolve, reject) => wx.getFileSystemManager().readFile({
    filePath, encoding: 'base64',
    success: result => typeof result.data === 'string' ? resolve(result.data) : reject(new Error('无法读取头像图片')),
    fail: reject
  }));
}

async function prepareAvatar(src: string) {
  const info = await getImageInfo(src);
  if (!['jpeg', 'png'].includes(info.type)) throw new Error('头像请选择 JPG 或 PNG 图片');
  const scale = Math.min(1, 1024 / info.width, 1024 / info.height);
  const width = Math.max(1, Math.round(info.width * scale));
  const height = Math.max(1, Math.round(info.height * scale));
  for (const quality of [75, 55, 40]) {
    const path = await compressImage(src, width, height, quality);
    const base64 = await readBase64(path);
    if (base64.length <= 340000) {
      const mime = base64.startsWith('/9j/') ? 'image/jpeg' : base64.startsWith('iVBOR') ? 'image/png' : '';
      if (!mime) throw new Error('图片格式暂不支持，请换一张 JPG 或 PNG 图片');
      return { path, value: `data:${mime};base64,${base64}` };
    }
  }
  throw new Error('头像图片仍然过大，请换一张较小的图片');
}

Page({
  data: {
    user: null as SessionUser | null,
    avatarPreview: '', avatarValue: '', today: todayText(),
    genderLabels, genderLabel: '保密', genderIndex: 0,
    form: { nickname: '', gender: 'secret' as Gender, birthday: '', region: '', signature: '' },
    busy: false, error: ''
  },
  onLoad() {
    const user = getStoredUser();
    if (!user) { wx.switchTab({ url: '/pages/user/index' }); return; }
    const genderIndex = Math.max(0, genderValues.indexOf((user.gender || 'secret') as Gender));
    this.setData({
      user, avatarPreview: user.avatarUrl || '', avatarValue: storedAvatarUrl(user.avatarUrl),
      genderIndex, genderLabel: genderLabels[genderIndex],
      form: {
        nickname: user.nickname || '', gender: genderValues[genderIndex], birthday: user.birthday || '',
        region: user.region || '', signature: user.signature || ''
      }
    });
  },
  onInput(event: InputEvent) {
    this.setData({ [`form.${event.currentTarget.dataset.field}`]: event.detail.value });
  },
  onGenderChange(event: WechatMiniprogram.PickerChange) {
    const index = Number(event.detail.value);
    if (!Number.isInteger(index) || !genderValues[index]) return;
    this.setData({ genderIndex: index, genderLabel: genderLabels[index], 'form.gender': genderValues[index] });
  },
  onBirthdayChange(event: WechatMiniprogram.PickerChange) { this.setData({ 'form.birthday': event.detail.value }); },
  chooseAvatar() {
    if (this.data.busy) return;
    wx.chooseMedia({
      count: 1, mediaType: ['image'], sourceType: ['album', 'camera'], sizeType: ['compressed'],
      success: async result => {
        const path = result.tempFiles[0]?.tempFilePath;
        if (!path) { wx.showToast({ title: '没有获取到图片，请重试', icon: 'none' }); return; }
        try {
          const image = await prepareAvatar(path);
          this.setData({ avatarPreview: image.path, avatarValue: image.value, error: '' });
        } catch (error) {
          wx.showToast({ title: error instanceof Error ? error.message : '头像处理失败，请重试', icon: 'none' });
        }
      },
      fail: result => {
        if (!result.errMsg?.toLowerCase().includes('cancel')) wx.showToast({ title: '无法打开图片选择器，请检查授权', icon: 'none' });
      }
    });
  },
  async saveProfile() {
    if (this.data.busy) return;
    const { user, form, avatarValue } = this.data;
    if (!user) { wx.switchTab({ url: '/pages/user/index' }); return; }
    const nickname = form.nickname.trim();
    if (!nickname) { this.setData({ error: '请填写昵称' }); return; }
    this.setData({ busy: true, error: '' });
    try {
      await updateMiniProfile({
        nickname, avatarUrl: avatarValue, gender: form.gender, birthday: form.birthday || null,
        region: form.region.trim(), signature: form.signature.trim()
      });
      wx.showToast({ title: '资料已保存' });
      setTimeout(() => wx.navigateBack(), 350);
    } catch (error) {
      this.setData({ error: error instanceof Error ? error.message : '保存失败，请重试' });
    } finally { this.setData({ busy: false }); }
  }
});