import { apiAssetUrl } from './config';
import { buildTrace } from '../data/product-provenance';
import { request } from './request';
import { getStoredUser } from '../stores/session';
import { syncedCatalog } from '../stores/shop';

export const ratings = [null, 3, 4, 4.5];
export const sorts = ['featured', 'priceAsc', 'priceDesc', 'rating'];
export function emptyFilters() {
  return { category: '', origin: '', keyword: '', minPrice: '', maxPrice: '', trace: 0, rating: 0, sort: 0, favoritesOnly: false };
}
export type FilterForm = ReturnType<typeof emptyFilters>;

function price(text: string) {
  if (!text.trim()) return null;
  if (!/^\d{1,8}(\.\d{1,2})?$/.test(text.trim())) throw new Error('请填写有效价格，最多两位小数');
  return Number(text);
}

export function toFilters(form: FilterForm) {
  const minPrice = price(form.minPrice);
  const maxPrice = price(form.maxPrice);
  if (minPrice !== null && maxPrice !== null && minPrice > maxPrice) throw new Error('最低价格不能高于最高价格');
  return {
    category: form.category, origin: form.origin.trim(), keyword: form.keyword.trim(), minPrice, maxPrice,
    withProvenance: [null, true, false][form.trace], minRating: ratings[form.rating],
    sort: sorts[form.sort], favoritesOnly: form.favoritesOnly
  };
}

type Recommendation = {
  id: string; name: string; category: string; origin: string; price: number; unit: string;
  image: string; stock: number; rating: number | null; reviewCount: number; hasProvenance: boolean; reason: string;
};
type Answer = {
  message: string; configured: boolean; recommendations: Recommendation[]; filters: string[];
  matchCount: number; recommendationRequested: boolean;
};
type Turn = { role: 'user' | 'assistant'; content: string };
export type ChatMessage = Turn & {
  id: number; cards?: ReturnType<typeof productCards>; labels?: string[]; count?: number;
};

// 模型的文字只按纯文本展示；商品链接、价格和加购 ID 仅使用服务端返回的结构化卡片。
function productCards(items: Recommendation[]) {
  const user = getStoredUser();
  const own = user?.role === 'FARMER' && items.length ? syncedCatalog().filter(item => item.ownerId === user.id).map(item => item.id) : [];
  return items.map(item => ({
    ...item, image: apiAssetUrl(item.image), price: Number(item.price).toFixed(2),
    unit: (item.unit || '').replace(/^\s*[/／]\s*/, ''), rating: item.rating == null ? '' : Number(item.rating).toFixed(1),
    unavailable: own.includes(item.id) ? '自家商品' : item.stock <= 0 ? '已售罄' : ''
  }));
}

// 未启用模型时只展示已知的商城资料和操作指引，不生成保存方式或买家评价。
function catalogAnswer(result: Answer, message: string, productId: string | null) {
  if (!productId && /怎么查看溯源|如何查看溯源/.test(message)) {
    return '点开商品详情，选择「产地溯源」就能查看农户填写的生产资料和实拍图。未填写的商品只展示已有的产地信息。';
  }
  if (result.recommendationRequested) {
    return result.matchCount ? '以下是商城里符合条件的好物，点开卡片可以查看详情。' : result.message;
  }
  if (productId && /溯源|产地|生产方式/.test(message)) {
    const product = syncedCatalog().find(item => item.id === productId);
    if (product) {
      const trace = buildTrace(product.category, product.origin, product.provenance);
      const facts = trace ? trace.facts.map(item => `${item.label}：${item.value}`) : [`产地：${product.origin || '未填写'}`, '农户暂未填写溯源资料。'];
      if (trace?.production) facts.push(`生产过程：${trace.production}`);
      return ['商品详情 · ' + product.name, ...facts].join('\n');
    }
    return '暂时没有同步到这件商品的溯源资料，请返回商品详情刷新后再试。';
  }
  return 'AI 问答暂未连接，你仍可以通过「筛选好物」查找商城商品。';
}

export async function chat(message: string, previous: Turn[], productId: string | null, filters: FilterForm | null,
                           onTask: (task: WechatMiniprogram.RequestTask) => void): Promise<Omit<ChatMessage, 'id'> & { configured: boolean }> {
  const history = previous.slice(-6).map(({ role, content }) => ({ role, content: content.slice(-1800) }));
  const result = await request<Answer>({
    url: '/ai/mini-chat', method: 'POST', timeout: 60000, anonymous: !getStoredUser(), onTask,
    data: { message, history, productId, filters: filters ? toFilters(filters) : null }
  });
  const content = result.configured ? result.message || '小禾苗暂时没有返回内容。' : catalogAnswer(result, message, productId);
  return {
    configured: result.configured, role: 'assistant', content, cards: productCards(result.recommendations || []), labels: result.filters || [],
    ...(result.recommendationRequested ? { count: result.matchCount } : {})
  };
}
