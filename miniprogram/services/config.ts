// 本机开发者工具直连 Spring Boot。真机使用已配置的 HTTPS 服务地址，末尾保留 /api。
export const API_BASE_URL: string = 'http://127.0.0.1:8080/api';

/** 将后端返回的 /api/... 资源地址转换成小程序可直接读取的完整地址。 */
export function apiAssetUrl(value?: string | null) {
  if (!value) return '';
  if (/^https?:\/\//i.test(value) || value.startsWith('data:') || value.startsWith('/assets/')) return value;
  if (value.startsWith('/api/')) return `${API_BASE_URL}${value.slice(4)}`;
  if (value.startsWith('/')) return `${API_BASE_URL.replace(/\/api$/, '')}${value}`;
  return value;
}

/** 先补全地址再去重，兼容封面与图集分别使用相对、绝对地址的旧缓存。 */
export function assetUrls(images: string[]) {
  return [...new Set(images.filter(value => typeof value === 'string').map(value => apiAssetUrl(value.trim())).filter(Boolean))];
}
