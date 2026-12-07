/** 商品与首页配置：后台保存到 MySQL，商城在进入/返回时从公开目录接口更新。 */
import { reactive, ref } from 'vue';
import { http } from '../api/auth.js';
import { products as demoProducts } from '../data/products.js';
// 保留同一数组引用，商城、收藏、购物袋的响应式计算能一起更新。
export const products = reactive(demoProducts.map(product => ({ ...product })));
export const siteContent = reactive({
  announcement: '顺时而食 · 把田野的好时节带回家',
  heroTitle: '把田野的\n好时节，带回家。',
  heroSubtitle: '顺着时令去耕种，跟着节气去采摘。\n每一口新鲜，都有它自己的来处。'
});
export const catalogError = ref('');
export const catalogLoading = ref(false);
let pending;
export function loadCatalog() {
  if (pending) return pending;
  catalogLoading.value = true;
  pending = http.get('/catalog').then(({ data }) => {
    if (!Array.isArray(data.products) || !data.content) throw new Error('Invalid catalog');
    products.splice(0, products.length, ...data.products);
    Object.assign(siteContent, data.content);
    catalogError.value = '';
  }).catch(() => {
    // 后端未启动时仍可预览原商城，明确提示当前使用已缓存/演示内容。
    catalogError.value = '商品服务暂时无法连接，当前展示已缓存或本地演示内容。';
  }).finally(() => { catalogLoading.value = false; pending = undefined; });
  return pending;
}

