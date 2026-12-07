/** 收货评价接口：公开查询无需登录；写操作复用 Cookie + CSRF 校验。 */
import { http, writeRequest } from './auth.js';
const itemPath = (orderId, itemId) => `/orders/${orderId}/items/${itemId}`;
export const reviewApi = {
  list: async (productId, params = {}) => (await http.get(`/products/${encodeURIComponent(productId)}/reviews`, { params })).data,
  own: async orderId => (await http.get(`/orders/${orderId}/reviews`)).data,
  submit: (orderId, itemId, body) => writeRequest('post', itemPath(orderId, itemId) + '/review', body),
  upload: (orderId, itemId, ownerId, file) => {
    const form = new FormData(); form.append('file', file);
    return writeRequest('post', itemPath(orderId, itemId) + `/review-images?expectedUserId=${ownerId}`, form);
  },
  removeImage: (orderId, itemId, ownerId, url) => writeRequest('delete', itemPath(orderId, itemId) + `/review-images?expectedUserId=${ownerId}&url=${encodeURIComponent(url)}`)
};