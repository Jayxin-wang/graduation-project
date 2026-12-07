/** 农户与入驻申请接口：所有请求沿用 auth.js 的 Cookie、CSRF 和错误处理。 */
import { http, writeRequest } from './auth.js';

const get = async (path, params) => (await http.get(path, { params })).data;
export const farmerApi = {
  application: () => get('/account/farmer-application'),
  apply: body => writeRequest('post', '/account/farmer-application', body),
  // 后端会复核 expectedUserId、currentPassword 与放弃农户身份专用验证码。
  withdrawIdentity: body => writeRequest('post', '/account/farmer-application/withdraw', body),
  // 图片先通过 multipart 上传到后端，返回的相对地址再写入申请 JSON。
  uploadApplicationImage: file => {
    const formData = new FormData();
    formData.append('file', file);
    return writeRequest('post', '/account/farmer-application/images', formData);
  },
  // 商品图单独上传，不能复用私有的入驻证明图片。
  uploadProductImage: file => {
    const formData = new FormData();
    formData.append('file', file);
    return writeRequest('post', '/farmer/products/images', formData);
  },
  products: params => get('/farmer/products', params),
  createProduct: body => writeRequest('post', '/farmer/products', body),
  updateProduct: (id, body) => writeRequest('put', '/farmer/products/' + encodeURIComponent(id), body),
  publishProduct: (id, published) => writeRequest('patch', '/farmer/products/' + encodeURIComponent(id) + '/publication', { published }),
  orders: params => get('/farmer/orders/groups', params),
  shipOrder: (id, trackingNumber) => writeRequest('patch', '/farmer/orders/' + id + '/shipment-group', { trackingNumber }),
  shipItem: (id, trackingNumber) => writeRequest('patch', '/farmer/orders/' + id + '/shipment', { trackingNumber }),
  comments: params => get('/farmer/comments', params),
  replyComment: (id, reply) => writeRequest('put', '/farmer/comments/' + id + '/reply', { reply }),
  statistics: () => get('/farmer/statistics'),
  // 后端使用当前登录身份识别农户，不传入他人的用户编号。
  analytics: days => get('/farmer/analytics', { days }),
  profile: () => get('/farmer/profile'),
  updateProfile: body => writeRequest('put', '/farmer/profile', body)
};

// 兼容原有导入路径；买家订单独立放在 orders.js。
export { orderApi } from './orders.js';
