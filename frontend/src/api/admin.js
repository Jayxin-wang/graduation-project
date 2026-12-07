/** 管理员 API：普通用户登录 Cookie 无法通过这些接口的 ROLE_ADMIN 校验。 */
import { http, writeRequest } from './auth.js';
const get = async (path, params) => (await http.get('/admin' + path, { params })).data;
export const adminApi = {
  login: body => writeRequest('post', '/admin/login', body),
  async me() {
    try { return (await get('/me')).admin; }
    catch (error) { if ([401, 403].includes(error.response?.status)) return null; throw error; }
  },
  logout: () => writeRequest('post', '/admin/logout'),
  overview: () => get('/overview'),
  // 最近 7/30 天的全平台汇总，仅管理员可以读取。
  analytics: days => get('/analytics', { days }),
  orders: params => get('/orders', params),
  interveneOrder: (id, adminId, reason) => writeRequest('post', '/admin/orders/' + id + '/intervention', { expectedAdminId: adminId, reason }),
  shipOrder: (id, trackingNumber) => writeRequest('post', '/admin/orders/' + id + '/shipment', { trackingNumber }),
  shipItem: (id, trackingNumber) => writeRequest('patch', '/admin/orders/items/' + id + '/shipment', { trackingNumber }),
  products: params => get('/products', params),
  uploadProductImage: file => {
    const formData = new FormData();
    formData.append('file', file);
    return writeRequest('post', '/admin/products/images', formData);
  },
  createProduct: body => writeRequest('post', '/admin/products', body),
  updateProduct: (id, body) => writeRequest('put', '/admin/products/' + encodeURIComponent(id), body),
  publishProduct: (id, published) => writeRequest('patch', '/admin/products/' + encodeURIComponent(id) + '/publication', { published }),
  // 审核结果与驳回原因一起保存；published 在此接口只表示审核是否通过。
  approveProduct: (id, approved, note = '') => writeRequest('patch', '/admin/products/' + encodeURIComponent(id) + '/approval', { published: approved, note }),
  deleteProduct: id => writeRequest('delete', '/admin/products/' + encodeURIComponent(id)),
  members: params => get('/members', params),
  revokeFarmerIdentity: (id, note) => writeRequest('patch', '/admin/members/' + encodeURIComponent(id) + '/farmer-status', { note }),
  content: () => get('/content'),
  saveContent: body => writeRequest('put', '/admin/content', body),
  farmerApplications: params => get('/farmer-applications', params),
  // 管理员分页查看全平台评论；回复复用原评价记录，会同步到农户端和商品详情页。
  comments: params => get('/comments', params),
  replyComment: (id, reply) => writeRequest('put', '/admin/comments/' + encodeURIComponent(id) + '/reply', { reply }),
  reviewFarmerApplication: (id, approved, note = '') => writeRequest('patch', '/admin/farmer-applications/' + id, { approved, note })
};

