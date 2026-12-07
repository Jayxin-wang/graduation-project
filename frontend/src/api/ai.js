/** 小禾苗接口：浏览器只请求本项目后端，不直接接触 DeepSeek API Key。 */
import { http } from './auth.js';

export const aiApi = {
  async chat(body, options = {}) {
    // AI 回复时间比普通接口长；保留同一 CSRF 与 Cookie 流程，单独延长等待时间。
    const { data: csrf } = await http.get('/auth/csrf');
    const { data } = await http.post('/ai/chat', body, {
      timeout: 60000,
      signal: options.signal,
      headers: { 'X-XSRF-TOKEN': csrf.token }
    });
    return { ...data, recommendations: Array.isArray(data.recommendations) ? data.recommendations : [] };
  }
};
