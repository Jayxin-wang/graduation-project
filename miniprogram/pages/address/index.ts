import { requireBuyer } from '../../services/auth';
import { Address, deleteRemoteAddress, loadRemoteAddresses, readShop, saveRemoteAddress, setRemoteAddressDefault } from '../../stores/shop';

function emptyAddress(): Address {
  return { id: '', receiver: '', phone: '', province: '', city: '', district: '', detail: '', isDefault: false, label: '' };
}

Page({
  data: { addresses: [] as Address[], selecting: false, selectedId: '', editing: false, busy: false, form: emptyAddress() },
  onLoad(options: { select?: string }) {
    this.setData({ selecting: options.select === '1' });
  },
  onShow() { return this.refresh(); },
  onPullDownRefresh() { return this.refresh().finally(() => wx.stopPullDownRefresh()); },
  showAddresses() {
    const addresses = readShop().addresses;
    this.setData({ addresses, selectedId: addresses.find(item => item.isDefault)?.id || addresses[0]?.id || '' });
  },
  async refresh() {
    if (this.data.busy || this.data.editing || !requireBuyer()) return;
    this.showAddresses();
    try { await loadRemoteAddresses(); this.showAddresses(); }
    catch { wx.showToast({ title: '地址同步失败，请下拉重试', icon: 'none' }); }
  },
  edit(event: TapEvent) {
    if (this.data.busy) return;
    const address = this.data.addresses.find(item => item.id === event.currentTarget.dataset.id);
    this.setData({ editing: true, form: address ? { ...address, detail: address.detailAddress || address.detail } : emptyAddress() });
  },
  cancel() { if (!this.data.busy) this.setData({ editing: false }); },
  input(event: InputEvent) { this.setData({ [`form.${event.currentTarget.dataset.field}`]: event.detail.value }); },
  onDefaultChange(event: WechatMiniprogram.CheckboxGroupChange) { this.setData({ 'form.isDefault': event.detail.value.includes('default') }); },
  async save() {
    if (!requireBuyer() || this.data.busy || !this.data.editing) return;
    const { id, receiver, phone, detail, isDefault } = this.data.form;
    if (!receiver.trim() || !detail.trim() || !/^1\d{10}$/.test(phone)) {
      wx.showToast({ title: '请填写收货人、11 位手机号和地址', icon: 'none' }); return;
    }
    const { province, city, district } = this.data.form;
    if (![province, city, district].every(value => value?.trim() && value.trim() !== '未填写')) {
      wx.showToast({ title: '请填写完整的省、市和区县', icon: 'none' }); return;
    }
    const shop = readShop();
    const address = {
      id: id || `address-${Date.now()}`, receiver: receiver.trim(), phone,
      detail: detail.trim(), isDefault: isDefault || !shop.addresses.length,
      province: province?.trim(), city: city?.trim(), district: district?.trim(), label: this.data.form.label || ''
    };
    this.setData({ busy: true });
    try {
      await saveRemoteAddress(address);
      const addresses = readShop().addresses;
      const saved = id ? addresses.find(item => item.id === id) : addresses.find(item =>
        !shop.addresses.some(previous => previous.id === item.id) && item.receiver === address.receiver && item.phone === phone && item.detailAddress === address.detail);
      if (!saved) throw new Error('地址列表已变化，请重新选择');
      this.showAddresses();
      this.setData({ editing: false });
      this.choose(saved.id);
    } catch (error) { wx.showToast({ title: error instanceof Error ? error.message : '保存失败，请重试', icon: 'none' }); }
    finally { this.setData({ busy: false }); }
  },
  async remove(event: TapEvent) {
    if (this.data.busy || !requireBuyer()) return;
    const id = event.currentTarget.dataset.id;
    this.setData({ busy: true });
    try {
      const confirm = await new Promise<boolean>(resolve => wx.showModal({ title: '删除地址', content: '确认删除这条收货地址吗？',
        success: result => resolve(result.confirm), fail: () => resolve(false) }));
      if (!confirm) return;
      await deleteRemoteAddress(id);
      this.showAddresses();
    } catch (error) { wx.showToast({ title: error instanceof Error ? error.message : '删除失败，请重试', icon: 'none' }); }
    finally { this.setData({ busy: false }); }
  },
  async select(event: TapEvent) {
    if (this.data.busy || !requireBuyer()) return;
    const id = event.currentTarget.dataset.id;
    if (this.data.selecting) { this.choose(id); return; }
    this.setData({ busy: true });
    try { await setRemoteAddressDefault(id); this.showAddresses(); }
    catch (error) { wx.showToast({ title: error instanceof Error ? error.message : '设置失败，请重试', icon: 'none' }); }
    finally { this.setData({ busy: false }); }
  },
  choose(id: string) {
    if (!this.data.selecting) return;
    this.getOpenerEventChannel().emit?.('selectedAddress', id);
    wx.navigateBack();
  }
});
