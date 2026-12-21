import { categories } from '../../data/categories';
import { chat, ChatMessage, emptyFilters, FilterForm, toFilters } from '../../services/assistant';
import { goLogin, requireBuyer } from '../../services/auth';
import { openProductById } from '../../services/product-actions';
import { ApiError } from '../../services/request';
import { getStoredUser } from '../../stores/session';
import { addRecommendedToCart } from '../../stores/shop';

const suggestions = ['帮我推荐适合煲汤的食材', '这个平台的商品怎么查看溯源？', '我想买清甜多汁的水果'];
const productQuestions = ['查看这件商品的产地溯源', '介绍这个商品的生产方式', '这个商品应该怎样保存？', '有哪些配送说明？', '大家对这个商品的评价怎么样？', '推荐几款同类商品'];
function welcome(product: AssistantProduct | null): ChatMessage[] {
  return [{ id: 0, role: 'assistant', content: product
    ? `你好，我是小禾苗。关于「${product.name}」，你想了解产地溯源、保存方式，还是买家评价？`
    : '你好，我是小禾苗。可以按分类、预算和产地帮你挑选好物，也可以介绍商品的溯源资料。' }];
}
function toast(title: string) { wx.showToast({ title, icon: 'none' }); }

Page({
  data: {
    messages: welcome(null), product: null as AssistantProduct | null, suggestions,
    input: '', loading: false, error: '', loginNeeded: false, anchor: '', addingId: '',
    loggedIn: false, avatar: '', fonts: ['小', '中', '大'], font: 1, catalogOnly: false,
    sheet: false, draft: emptyFilters(), applied: null as FilterForm | null,
    categories: ['全部', ...categories], traceLabels: ['不限', '已填写', '未填写'],
    ratingLabels: ['不限', '3 星以上', '4 星以上', '4.5 星以上'], sortLabels: ['精选推荐', '价格从低到高', '价格从高到低', '评分优先']
  },
  owner: '', generation: 0, task: null as WechatMiniprogram.RequestTask | null,
  onShow() {
    const user = getStoredUser();
    const state = getApp<AppState>().globalData;
    const focus = state.assistantProduct;
    delete state.assistantProduct;
    if ((user?.id || '') !== this.owner || (focus && focus.id !== this.data.product?.id)) {
      this.owner = user?.id || '';
      this.startOver(focus || null);
    }
    this.setData({ loggedIn: !!user, avatar: user?.avatarUrl || '' });
  },
  onHide() { this.setData({ sheet: false }); },
  onUnload() { this.cancelRequest(); },
  cancelRequest() {
    this.generation++;
    this.task?.abort();
    this.task = null;
  },
  startOver(product: AssistantProduct | null) {
    this.cancelRequest();
    this.setData({
      product, messages: welcome(product), suggestions: product ? productQuestions : suggestions,
      input: '', loading: false, error: '', loginNeeded: false, anchor: '', sheet: false,
      draft: emptyFilters(), applied: null, addingId: ''
    });
  },
  resetChat() { this.startOver(this.data.product); },
  leaveProduct() { this.startOver(null); },
  setFont(event: WechatMiniprogram.PickerChange) { this.setData({ font: Number(event.detail.value) }); },
  typeQuestion(event: InputEvent) { this.setData({ input: event.detail.value }); },
  submit() { return this.send(this.data.input); },
  ask(event: TapEvent) {
    if (this.data.loading) return;
    this.clearFilters();
    return this.send(event.currentTarget.dataset.question);
  },
  retry() {
    const { messages, error } = this.data;
    if (error) return this.send(messages[messages.length - 1].content, true);
  },
  login: goLogin,
  sameAccount() {
    if ((getStoredUser()?.id || '') === this.owner) return true;
    this.onShow();
    return false;
  },
  async send(value: string, retry = false) {
    const message = value.trim();
    if (!this.sameAccount() || !message || this.data.loading) return;
    if (message.length > 600) { toast('问题不能超过 600 字'); return; }
    const generation = ++this.generation;
    const { messages, product, applied, error } = this.data;
    // 失败的问题可原样重试，但不把它或错误提示作为下一轮的对话历史。
    const previous = error ? messages.slice(0, -1) : messages;
    const question: ChatMessage = { id: generation * 2, role: 'user', content: message };
    const conversation = [...previous.slice(-39), question];
    this.setData({ messages: conversation, input: retry ? this.data.input : '', loading: true, error: '', loginNeeded: false, anchor: `msg-${question.id}` });
    try {
      const { configured, ...answer } = await chat(message, previous, product?.id || null, applied, task => { this.task = task; });
      if (generation !== this.generation || !this.sameAccount()) return;
      const id = question.id + 1;
      this.setData({ messages: [...conversation, { ...answer, id }], catalogOnly: !configured, loading: false, anchor: `msg-${id}` });
    } catch (err) {
      if (generation !== this.generation) return;
      if (!this.sameAccount()) { toast('登录状态已变更，请重新提问'); return; }
      const loginNeeded = err instanceof ApiError && err.status === 401;
      this.setData({ loading: false, error: err instanceof Error ? err.message : '连接失败，请重试', loginNeeded, anchor: 'chat-error' });
    } finally {
      if (this.generation === generation) this.task = null;
    }
  },
  openFilters() {
    if (!this.data.loading) this.setData({ sheet: true, draft: { ...(this.data.applied || emptyFilters()) } });
  },
  closeFilters() { this.setData({ sheet: false }); },
  clearFilters() { this.setData({ draft: emptyFilters(), applied: null }); },
  setCategory(event: TapEvent) {
    const category = event.currentTarget.dataset.category;
    this.setData({ 'draft.category': category === '全部' ? '' : category });
  },
  filterText(event: InputEvent) { this.setData({ [`draft.${event.currentTarget.dataset.field}`]: event.detail.value }); },
  filterChoice(event: TapEvent) {
    const { field, index } = event.currentTarget.dataset;
    this.setData({ [`draft.${field}`]: Number(index) });
  },
  toggleFavorites(event: WechatMiniprogram.SwitchChange) {
    this.setData({ 'draft.favoritesOnly': this.data.loggedIn && event.detail.value });
  },
  applyFilters() {
    if (this.data.loading || !this.sameAccount()) return;
    const { draft } = this.data;
    try { toFilters(draft); } catch (err) { toast(err instanceof Error ? err.message : '请检查价格'); return; }
    this.setData({ applied: { ...draft }, sheet: false });
    return this.send('请按筛选条件推荐商品');
  },
  openCard(event: TapEvent) { openProductById(event.currentTarget.dataset.id); },
  imageError(event: TapEvent) {
    const { message, card, id } = event.currentTarget.dataset;
    if (this.data.messages[Number(message)]?.cards?.[Number(card)]?.id === id) {
      this.setData({ [`messages[${message}].cards[${card}].image`]: '' });
    }
  },
  avatarError() { this.setData({ avatar: '' }); },
  async addCard(event: TapEvent) {
    if (this.data.addingId || !this.sameAccount() || !requireBuyer()) return;
    const owner = this.owner;
    const id = event.currentTarget.dataset.id;
    this.setData({ addingId: id });
    try {
      await addRecommendedToCart(id);
      if (owner === this.owner && this.sameAccount()) toast('已加入购物车');
    } catch (err) {
      if (owner === this.owner && this.sameAccount()) toast(err instanceof Error ? err.message : '加购失败，请重试');
    } finally {
      if (owner === this.owner) this.setData({ addingId: '' });
    }
  }
});
