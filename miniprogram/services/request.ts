import { API_BASE_URL } from './config';
import { clearSession, getToken } from '../stores/session';

type RequestOptions = {
  url: string;
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  data?: Record<string, unknown>;
  anonymous?: boolean;
  timeout?: number;
  onTask?: (task: WechatMiniprogram.RequestTask) => void;
};

export class ApiError extends Error {
  constructor(message: string, readonly status: number) { super(message); }
}

export function uploadFile<T>(options: { url: string; filePath: string; name?: string }): Promise<T> {
  const local = /^http:\/\/127\.0\.0\.1:\d+\/api$/.test(API_BASE_URL);
  if (!API_BASE_URL.startsWith('https://') && !(local && wx.getDeviceInfo().platform === 'devtools')) {
    return Promise.reject(new Error('请为真机配置 HTTPS 接口地址'));
  }
  const token = getToken();
  return new Promise((resolve, reject) => {
    wx.uploadFile({
      url: API_BASE_URL + options.url,
      filePath: options.filePath,
      name: options.name || 'file',
      timeout: 20000,
      header: token ? { Authorization: 'Bearer ' + token } : {},
      success(result) {
        let data: unknown = result.data;
        try { data = JSON.parse(result.data); } catch { /* 后端错误也可能不是 JSON。 */ }
        if (result.statusCode >= 200 && result.statusCode < 300) { resolve(data as T); return; }
        if (result.statusCode === 401 && token && token === getToken()) clearSession();
        const message = (data as {message?: string} | null)?.message;
        reject(new ApiError(typeof message === 'string' ? message : '上传失败（' + result.statusCode + '）', result.statusCode));
      },
      fail: () => reject(new Error(local ? '无法连接禾风集，请检查后端服务和开发者工具的域名设置' : '无法连接禾风集，请检查网络后重试'))
    });
  });
}

export function request<T>(options: RequestOptions): Promise<T> {
  const local = /^http:\/\/127\.0\.0\.1:\d+\/api$/.test(API_BASE_URL);
  if (!API_BASE_URL.startsWith('https://') && !(local && wx.getDeviceInfo().platform === 'devtools')) {
    return Promise.reject(new Error('请为真机配置 HTTPS 接口地址'));
  }
  const token = options.anonymous ? '' : getToken();
  return new Promise((resolve, reject) => {
    const task = wx.request({
      url: API_BASE_URL + options.url,
      method: options.method || 'GET',
      data: options.data,
      timeout: options.timeout ?? 10000,
      header: token ? { Authorization: `Bearer ${token}` } : {},
      success({ statusCode, data }) {
        if (statusCode >= 200 && statusCode < 300) { resolve(data as T); return; }
        if (statusCode === 401 && token && token === getToken()) clearSession();
        const message = (data as {message?: string} | null)?.message;
        reject(new ApiError(typeof message === 'string' ? message : `请求失败（${statusCode}）`, statusCode));
      },
      fail: () => reject(new Error(local ? '无法连接禾风集，请检查后端服务和开发者工具的域名设置' : '无法连接禾风集，请检查网络后重试'))
    });
    options.onTask?.(task);
  });
}
