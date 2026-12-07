<!--
  小禾苗：商品咨询、真实推荐卡片和筛选条件。
  只负责展示对话和调用后端，不在前端保存 DeepSeek 密钥，购物袋写入复用现有登录、库存和账号隔离流程，AI 不代替用户执行操作。
-->
<script setup>
import { computed, nextTick, onBeforeUnmount, onDeactivated, ref, watch } from 'vue';
import { RouterLink } from 'vue-router';
import { aiApi } from '../api/ai.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser } from '../stores/session.js';
import { addCartItem, isOwnProduct, cart, loadCart, cartError, flushCart } from '../stores/cart.js';
import { products, loadCatalog, catalogError } from '../stores/catalog.js';
import AiProductFilters from './AiProductFilters.vue';
import { ElMessage } from 'element-plus';

const props = defineProps({
  product: { type: Object, default: null },
  suggestions: { type: Array, default: null }
});
const emit = defineEmits(['login-required']);
const open = ref(false);
const filtersOpen = ref(false);
const filterForm = ref(null);
const activeFilters = ref(null);
const addingId = ref('');
let requestGeneration = 0, requestController;
const money = value => Number(value || 0).toFixed(2);
const input = ref('');
const loading = ref(false);
const panel = ref(null);
const fontSize = ref('medium');
const resizing = ref(false);
const panelWidth = ref(420);
const panelHeight = ref(620);
const DEFAULT_PANEL_WIDTH = 420;
const DEFAULT_PANEL_HEIGHT = 620;
let resizeState = null;
const messages = ref([
  { role: 'assistant', content: '你好，我是小禾苗。可以帮你了解商品分类、产地溯源，也可以按你的口味给出选购建议。' }
]);
const messageList = ref(null);
const defaultSuggestions = ['帮我推荐适合煲汤的食材', '这个平台的商品怎么查看溯源？', '我想买清甜多汁的水果'];
const suggestions = computed(() => props.suggestions?.length ? props.suggestions : props.product
  ? ['查看这件商品的产地溯源', '介绍这个商品的生产方式', '这个商品应该怎样保存？', '有哪些配送说明？', '大家对这个商品的评价怎么样？', '推荐几款同类商品'] : defaultSuggestions);
const userAvatar = computed(() => currentUser.value?.avatarUrl || '');
const userNickname = computed(() => currentUser.value?.nickname || '我');
const panelStyle = computed(() => ({
  width: `${panelWidth.value}px`,
  height: `${panelHeight.value}px`
}));

function scrollMessages() {
  nextTick(() => {
    if (messageList.value) messageList.value.scrollTop = messageList.value.scrollHeight;
  });
}

function toggle() {
  open.value = !open.value;
  if (open.value) scrollMessages();
}

// 切换商品、账号或离开页面时取消旧请求，防止旧商品回复混入新的对话。
function cancelRequest() {
  requestGeneration += 1;
  requestController?.abort();
  loading.value = false;
}
async function send(value = input.value) {
  const message = String(value || '').trim();
  if (!message || loading.value) return;
  const generation = ++requestGeneration;
  requestController = new AbortController();
  messages.value.push({ role: 'user', content: message });
  input.value = '';
  loading.value = true;
  scrollMessages();
  try {
    const result = await aiApi.chat({ message, productId: props.product?.id || null,
      filters: activeFilters.value,
      history: messages.value.slice(-7, -1).map(item => ({ role: item.role, content: item.content.slice(-1800) }))
    }, { signal: requestController.signal });
    if (generation !== requestGeneration) return;
    messages.value.push({ role: 'assistant', content: result.message || '小禾苗暂时没有返回内容。',
      recommendations: result.recommendations || [], filters: result.filters || [],
      matchCount: result.matchCount, recommendationRequested: result.recommendationRequested });
  } catch (error) {
    if (generation === requestGeneration && error.code !== 'ERR_CANCELED') {
      messages.value.push({ role: 'assistant', content: authErrorMessage(error) });
    }
  } finally {
    if (generation === requestGeneration) { loading.value = false; scrollMessages(); }
  }
}
function applyFilters(filters) {
  if (filters.minPrice != null && filters.maxPrice != null && filters.minPrice > filters.maxPrice) {
    ElMessage.warning('最低价格不能高于最高价格'); return;
  }
  activeFilters.value = filters;
  filtersOpen.value = false;
  send('请按筛选条件推荐商品');
}
function ask(question) {
  open.value = true;
  filtersOpen.value = false;
  activeFilters.value = null;
  filterForm.value?.reset();
  send(question);
}
defineExpose({ ask });

async function addRecommendation(product) {
  if (addingId.value) return;
  if (!currentUser.value) { open.value = false; emit('login-required'); return; }
  const ownerId = currentUser.value.id;
  addingId.value = product.id;
  try {
    // 推荐卡片可能已过时；先更新目录、读取购物袋并等待前序写入，再校验和保存。
    await Promise.all([loadCatalog(), loadCart()]);
    if (currentUser.value?.id !== ownerId) return;
    if (catalogError.value || cartError.value) throw new Error(catalogError.value || cartError.value);
    await flushCart();
    const current = products.find(item => item.id === product.id);
    if (!current) throw new Error('这件商品已下架，请重新查询');
    if (isOwnProduct(product.id)) throw new Error('农户不能购买自己的商品');
    if (Number(current.stock) <= (cart.value[product.id] || 0)) throw new Error('库存不足，或购物袋中该商品已达到库存上限');
    if ((cart.value[product.id] || 0) >= 999) throw new Error('购物袋中该商品已达到数量上限');
    if (!addCartItem(product.id)) throw new Error('商品暂时无法加入购物袋，请稍后重试');
    await flushCart();
    if (currentUser.value?.id === ownerId) ElMessage.success('已加入购物袋');
  } catch (error) {
    if (currentUser.value?.id === ownerId) ElMessage.error(authErrorMessage(error));
  } finally { addingId.value = ''; }
}

function handleKeydown(event) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault();
    send();
  }
}

function clamp(value, min, max) {
  return Math.min(Math.max(value, min), max);
}

function startResize(event) {
  if (!panel.value) return;
  event.preventDefault();
  resizeState = {
    startX: event.clientX,
    startY: event.clientY,
    startWidth: panel.value.getBoundingClientRect().width,
    startHeight: panel.value.getBoundingClientRect().height
  };
  resizing.value = true;
  window.addEventListener('pointermove', resizePanel);
  window.addEventListener('pointerup', stopResize);
  window.addEventListener('pointercancel', stopResize);
}

function resizePanel(event) {
  if (!resizeState) return;
  event.preventDefault();
  const maxWidth = Math.max(320, Math.min(780, window.innerWidth - 32));
  const maxHeight = Math.max(380, window.innerHeight - 100);
  const minWidth = Math.min(320, maxWidth);
  const minHeight = Math.min(380, maxHeight);

  // 右上角是缩放点：向右加宽，向上加高，窗口左下位置保持不变。
  panelWidth.value = clamp(
    resizeState.startWidth + event.clientX - resizeState.startX,
    minWidth,
    maxWidth
  );
  panelHeight.value = clamp(
    resizeState.startHeight + resizeState.startY - event.clientY,
    minHeight,
    maxHeight
  );
}

function stopResize() {
  if (!resizeState) return;
  resizeState = null;
  resizing.value = false;
  window.removeEventListener('pointermove', resizePanel);
  window.removeEventListener('pointerup', stopResize);
  window.removeEventListener('pointercancel', stopResize);
}

function restorePanel() {
  panelWidth.value = DEFAULT_PANEL_WIDTH;
  panelHeight.value = DEFAULT_PANEL_HEIGHT;
}

onBeforeUnmount(() => { cancelRequest(); stopResize(); });
onDeactivated(() => { cancelRequest(); stopResize(); open.value = false; });

watch([() => props.product?.id, () => currentUser.value?.id], () => {
  cancelRequest();
  filterForm.value?.reset();
  activeFilters.value = null;
  messages.value = [{ role: 'assistant', content: props.product
    ? '我正在看“' + props.product.name + '”。可以问我产地溯源、商品参数、公开评价，或让我推荐同类好物。'
    : '你好，我是小禾苗。可以按分类、预算和产地帮你挑选好物，也可以介绍商品的溯源资料。' }];
  scrollMessages();
}, { immediate: true });
</script>

<template>
  <div class="ai-assistant" :class="{ 'is-open': open, 'is-resizing': resizing }">
    <section
      v-if="open"
      ref="panel"
      class="ai-panel"
      :class="`font-${fontSize}`"
      :style="panelStyle"
      role="dialog"
      aria-label="小禾苗 AI 助手"
    >
      <button
        class="ai-resize-handle"
        type="button"
        title="拖动右上角调整窗口大小"
        aria-label="拖动右上角调整窗口大小"
        @pointerdown="startResize"
      ></button>
      <header class="ai-panel-header">
        <div class="ai-title-wrap">
          <span class="ai-mark" aria-hidden="true">禾</span>
          <div><strong>小禾苗</strong><small>禾风集 AI 助手</small></div>
        </div>
        <div class="ai-panel-actions">
          <label class="ai-font-control">
            <span class="sr-only">聊天字号</span>
            <select v-model="fontSize" aria-label="聊天字号" title="聊天字号">
              <option value="small">小</option>
              <option value="medium">中</option>
              <option value="large">大</option>
            </select>
          </label>
          <button class="ai-icon-button" type="button" title="还原窗口大小" aria-label="还原窗口大小" @click="restorePanel">↺</button>
          <button class="ai-icon-button" type="button" title="关闭小禾苗" aria-label="关闭小禾苗" @click="open = false">×</button>
        </div>
      </header>
      <div class="ai-context-bar">
        <span :title="product?.name">{{ product ? '正在咨询：' + product.name : '按你的心意，挑选田野好物' }}</span>
        <button type="button" :aria-expanded="filtersOpen" @click="filtersOpen = !filtersOpen">{{ filtersOpen ? '收起筛选' : '筛选好物' }}</button>
      </div>
      <AiProductFilters ref="filterForm" v-show="filtersOpen" :busy="loading" :logged-in="!!currentUser" @apply="applyFilters" @reset="activeFilters = null" />
      <div ref="messageList" class="ai-messages" aria-live="polite">
        <div v-for="(item, index) in messages" :key="`${index}-${item.role}`" class="ai-message" :class="`is-${item.role}`">
          <span v-if="item.role === 'assistant'" class="ai-message-mark" aria-hidden="true">禾</span>
          <div class="ai-message-body">
            <p>{{ item.content }}</p>
            <div v-if="item.filters?.length" class="ai-applied-filters" aria-label="已应用筛选条件"><span v-for="filter in item.filters" :key="filter">{{ filter }}</span></div>
            <small v-if="item.recommendationRequested" class="ai-result-count">{{ item.matchCount ? '共找到 ' + item.matchCount + ' 件好物' : '暂无符合条件的商品' }}</small>
            <div v-if="item.role === 'assistant' && item.recommendations?.length" class="ai-recommendations" aria-label="小禾苗推荐商品">
              <article v-for="product in item.recommendations" :key="product.id" class="ai-recommendation-card">
                <RouterLink class="ai-recommendation-main" :to="{ name: 'product-detail', params: { id: product.id } }" @click="open = false">
                  <el-image v-if="product.image" class="ai-recommendation-image" :src="product.image" :alt="product.name" fit="cover" lazy>
                    <template #error><span class="ai-recommendation-placeholder">禾</span></template>
                  </el-image>
                  <span v-else class="ai-recommendation-placeholder">禾</span>
                  <span class="ai-recommendation-copy">
                    <strong>{{ product.name }}</strong>
                    <small>{{ product.origin }} · {{ product.unit }}</small>
                    <b>¥{{ money(product.price) }}</b>
                    <small>{{ product.rating == null ? '暂无评分' : '★ ' + product.rating + ' · ' + product.reviewCount + ' 条评价' }}{{ product.hasProvenance ? ' · 有溯源' : '' }}</small>
                  </span>
                </RouterLink>
                <small class="ai-recommendation-reason">{{ product.reason }}</small>
                <div class="ai-card-actions">
                  <RouterLink :to="{ name: 'product-detail', params: { id: product.id } }" @click="open = false">查看详情 ↗</RouterLink>
                  <button type="button" :disabled="!!addingId || product.stock === 0 || isOwnProduct(product.id)" @click="addRecommendation(product)">{{ addingId === product.id ? '加入中…' : isOwnProduct(product.id) ? '自家商品' : product.stock === 0 ? '暂时缺货' : '加入购物袋' }}</button>
                </div>
              </article>
            </div>
          </div>
          <span v-if="item.role === 'user'" class="ai-user-avatar" :title="userNickname">
            <img v-if="userAvatar" :src="userAvatar" :alt="`${userNickname}头像`" />
            <span v-else>{{ userNickname.slice(0, 1) }}</span>
          </span>
        </div>
        <div v-if="loading" class="ai-message is-assistant"><span class="ai-message-mark" aria-hidden="true">禾</span><p class="ai-typing"><i></i><i></i><i></i></p></div>
      </div>
      <div v-if="!filtersOpen && (messages.length === 1 || product)" class="ai-suggestions" aria-label="快捷提问">
        <button v-for="item in suggestions" :key="item" type="button" :disabled="loading" @click="ask(item)">{{ item }}</button>
      </div>
      <form class="ai-composer" @submit.prevent="send()">
        <textarea v-model="input" rows="2" maxlength="600" placeholder="问问小禾苗…" aria-label="输入问题" @keydown="handleKeydown"></textarea>
        <button type="submit" :disabled="loading || !input.trim()" title="发送问题" aria-label="发送问题">↑</button>
      </form>
      <p class="ai-disclaimer">小禾苗只根据平台公开资料回答，具体商品信息以页面展示为准。</p>
    </section>
    <button class="ai-trigger" type="button" :aria-expanded="open" aria-label="打开小禾苗 AI 助手" @click="toggle">
      <span class="ai-trigger-mark" aria-hidden="true">禾</span><span>小禾苗</span>
    </button>
  </div>
</template>
