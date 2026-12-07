<!-- 农户与管理员共用的评价详情：根据 mode 选用各自受权限保护的接口，默认保持农户行为。 -->
<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue';
import { ElMessage } from 'element-plus';
import { farmerApi } from '../api/farmer.js';
import { adminApi } from '../api/admin.js';
import { authErrorMessage } from '../api/auth.js';
import { currentUser } from '../stores/session.js';
import { currentAdmin } from '../stores/admin.js';
import { hasReviewRating, reviewScore, reviewStars } from '../utils/review-rating.js';

const props = defineProps({ modelValue: Boolean, comment: Object, mode: { type: String, default: 'farmer' }, replyLabel: { type: String, default: '我的回复' } });
const emit = defineEmits(['update:modelValue', 'saved']);
const opened = computed({ get: () => props.modelValue, set: value => emit('update:modelValue', value) });
const replyDraft = ref(''), saving = ref(false), errorText = ref('');
const activeIdentity = computed(() => props.mode === 'admin' ? currentAdmin.value : currentUser.value);
const expectedRole = computed(() => props.mode === 'admin' ? 'ADMIN' : 'FARMER');
const photos = computed(() => props.comment?.images || []);
const dimensions = [['productRating', '商品品质'], ['logisticsRating', '物流体验'], ['serviceRating', '商家服务']];
const time = value => value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '—';
let actorId = null, revision = 0, alive = true;

// 切换评论、账号或关闭窗口时使旧请求失效，防止回复串到其他评论或账号。
watch([() => props.modelValue, () => props.comment?.id, () => props.mode, () => activeIdentity.value?.id, () => activeIdentity.value?.role], () => {
  revision++;
  actorId = activeIdentity.value?.id;
  replyDraft.value = props.modelValue ? props.comment?.reply || '' : '';
  errorText.value = '';
  saving.value = false;
}, { immediate: true });
onBeforeUnmount(() => { alive = false; revision++; });

async function saveReply() {
  if (saving.value || !opened.value || !props.comment || actorId !== activeIdentity.value?.id || activeIdentity.value?.role !== expectedRole.value) return;
  const text = replyDraft.value.trim();
  if (!text || text.length > 500) { errorText.value = '请填写1至500字的回复内容'; return; }
  const task = ++revision, commentId = props.comment.id, accountId = actorId;
  const stillCurrent = () => alive && task === revision && opened.value && props.comment?.id === commentId && activeIdentity.value?.id === accountId && activeIdentity.value?.role === expectedRole.value;
  saving.value = true; errorText.value = '';
  try {
    const updated = props.mode === 'admin'
      ? await adminApi.replyComment(commentId, text)
      : await farmerApi.replyComment(commentId, text);
    if (!stillCurrent()) return;
    replyDraft.value = updated.reply;
    emit('saved', updated);
    ElMessage.success('评论回复已保存');
  } catch (error) {
    if (stillCurrent()) errorText.value = authErrorMessage(error);
  } finally {
    if (stillCurrent()) saving.value = false;
  }
}
</script>

<template>
  <el-drawer v-model="opened" title="评价详情" class="product-editor-drawer farmer-comment-drawer"
    direction="rtl" size="620px" append-to-body destroy-on-close
    :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving">
    <template #header="{ titleId }">
      <div class="farmer-comment-drawer-heading"><small>REVIEW DETAILS</small><h2 :id="titleId">评价详情</h2></div>
    </template>
    <template v-if="comment">
      <div class="farmer-comment-detail-product">
        <el-image :src="comment.image" fit="cover" :alt="comment.productName"><template #error><span class="farmer-comment-image-fallback">禾</span></template></el-image>
        <div><small>评价商品</small><h3>{{ comment.productName }}</h3></div>
      </div>

      <section class="farmer-comment-detail-section">
        <h3>买家评分</h3>
        <div class="farmer-comment-overall">
          <span>综合评分</span>
          <template v-if="hasReviewRating(comment.overallRating)">
            <el-rate :model-value="reviewStars(comment.overallRating)" disabled allow-half :aria-label="'综合评分 ' + reviewScore(comment.overallRating) + '分'" />
            <strong>{{ reviewScore(comment.overallRating) }}<small> / 5</small></strong>
          </template>
          <span v-else class="farmer-comment-muted">暂无评分</span>
        </div>
        <div v-for="[key, label] in dimensions" :key="key" class="farmer-comment-dimension">
          <span>{{ label }}</span>
          <template v-if="hasReviewRating(comment[key])"><el-rate :model-value="reviewStars(comment[key])" disabled allow-half :aria-label="label + ' ' + reviewScore(comment[key]) + '分'" /><b>{{ reviewScore(comment[key]) }} 分</b></template>
          <span v-else class="farmer-comment-muted">暂无评分</span>
        </div>
        <p class="farmer-comment-detail-hint">综合评分为商品、物流和商家服务三项评分的平均值。</p>
      </section>

      <section class="farmer-comment-detail-section">
        <h3>用户评论</h3>
        <div class="farmer-comment-author"><strong>{{ comment.buyerNickname }}</strong><time>{{ time(comment.createdAt) }}</time></div>
        <p class="farmer-comment-detail-content">{{ comment.content }}</p>
        <div v-if="photos.length" class="farmer-comment-detail-photos">
          <el-image v-for="(url, index) in photos" :key="url" :src="url" fit="cover" :alt="'买家返图 ' + (index + 1)"
            :preview-src-list="photos" :initial-index="index" :z-index="4000" preview-teleported />
        </div>
        <p v-else class="farmer-comment-detail-hint">买家未上传返图</p>
      </section>

      <section class="farmer-comment-detail-section farmer-comment-reply-section">
        <h3>{{ replyLabel }}</h3>
        <div v-if="comment.reply" class="farmer-comment-saved-reply"><p>{{ comment.reply }}</p><time>回复于 {{ time(comment.repliedAt) }}</time></div>
        <p v-else class="farmer-comment-detail-hint">暂未回复，可以在下方填写回复。</p>
        <el-form :disabled="saving" label-position="top" @submit.prevent="saveReply">
          <el-form-item label="回复内容"><el-input v-model="replyDraft" type="textarea" :rows="5" maxlength="500" show-word-limit
            aria-label="回复评论" placeholder="感谢买家的支持，或针对评价内容认真解答…" @input="errorText = ''" /></el-form-item>
        </el-form>
        <el-alert v-if="errorText" :title="errorText" type="error" :closable="false" show-icon />
        <p class="farmer-comment-detail-hint">保存后，回复会同步展示在商品详情页的对应评价下方。</p>
      </section>
    </template>
    <template #footer>
      <el-button :disabled="saving" @click="opened = false">关闭</el-button>
      <el-button type="primary" :loading="saving" :disabled="!replyDraft.trim() || !comment" @click="saveReply">{{ comment?.reply ? '保存回复' : '发布回复' }}</el-button>
    </template>
  </el-drawer>
</template>
