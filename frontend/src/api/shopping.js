/**
 * 收藏和购物袋接口。
 * GET 读取当前登录用户的数据；PUT 用当前用户的完整快照替换服务器数据。
 * 写请求统一复用 auth.js 的 CSRF 流程，不能直接用普通 axios PUT。
 */
import { http, writeRequest } from './auth.js';

export const shoppingApi = {
  async favorites() {
    const { data } = await http.get('/shopping/favorites');
    return data;
  },
  saveFavorites(body) {
    return writeRequest('put', '/shopping/favorites', body);
  },
  async cart() {
    const { data } = await http.get('/shopping/cart');
    return data;
  },
  saveCart(body) {
    return writeRequest('put', '/shopping/cart', body);
  }
};
