/** 买家订单接口：金额及状态变化全部以服务器响应为准。 */
import { http, writeRequest } from './auth.js';
export const orderApi = {
  capabilities: async () => (await http.get('/orders/capabilities')).data,
  counts: async () => (await http.get('/orders/counts')).data,
  list: async params => (await http.get('/orders', { params })).data,
  detail: async id => (await http.get('/orders/' + id)).data,
  create: body => writeRequest('post', '/orders', body),
  pay: (id, ownerId) => writeRequest('post', '/orders/' + id + '/pay', { expectedUserId: ownerId }),
  cancel: (id, ownerId) => writeRequest('post', '/orders/' + id + '/cancel', { expectedUserId: ownerId }),
  updateAddress: (id, ownerId, address) => writeRequest('put', '/orders/' + id + '/address', { ...address, expectedUserId: ownerId }),
  remove: (id, ownerId) => writeRequest('delete', '/orders/' + id, { expectedUserId: ownerId }),
  afterSale: async id => (await http.get('/orders/' + id + '/after-sale')).data,
  receive: (id, ownerId, itemIds) => writeRequest('post', '/orders/' + id + '/receipt', { expectedUserId: ownerId, itemIds })
};
