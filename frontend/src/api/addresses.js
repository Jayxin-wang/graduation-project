/** 收货地址接口：沿用 HttpOnly 登录 Cookie 和商城 CSRF 校验，不在浏览器保存地址。 */
import { http, writeRequest } from './auth.js';
// 旧版小程序曾用“未填写”补齐地区字段，不能把占位文字拼进订单地址。
export function addressRegion({ province, city, district }) {
  return [province, city, district].filter(part => part && part !== '未填写').join(' ');
}
export function fullAddress(address) {
  return [addressRegion(address), address.detailAddress].filter(Boolean).join(' ');
}
export const addressApi = {
  async list() { return (await http.get('/addresses')).data; },
  create: body => writeRequest('post', '/addresses', body),
  update: (id, body) => writeRequest('put', '/addresses/' + id, body),
  makeDefault: (id, ownerId) => writeRequest('patch', '/addresses/' + id + '/default', { expectedUserId: ownerId }),
  remove: (id, ownerId) => writeRequest('delete', '/addresses/' + id, { expectedUserId: ownerId })
};
/** 错误不冒充保存成功；本地数据库未升级时给出可执行的提示。 */
export function addressError(error) {
  if (error.response?.status === 404 && !error.response?.data?.message) return '收货地址服务尚未启用，请完成数据库升级并重启后端';
  if (typeof error.response?.data?.message === 'string') return error.response.data.message;
  if (error.response?.status === 401) return '登录已失效，请重新登录后再试';
  if (error.code === 'ECONNABORTED') return '请求超时，请检查网络后重试';
  return error.message && !error.response && !error.code ? error.message : '暂时无法连接收货地址服务，请稍后重试';
}
