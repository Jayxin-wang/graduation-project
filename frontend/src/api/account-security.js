/** 账号安全专用接口：每次写入都沿用 Cookie 身份和现有 CSRF 流程。 */
import { writeRequest } from './auth.js';
export const securityApi = {
  sendCode: body => writeRequest('post', '/account/security/codes', body),
  changePhone: body => writeRequest('put', '/account/security/phone', body),
  changePassword: body => writeRequest('put', '/account/security/password', body),
  bindEmail: body => writeRequest('put', '/account/security/email', body),
  deleteAccount: body => writeRequest('delete', '/account/security', body)
};
export function securityError(error) {
  if (error.response?.status === 404) return '账号安全接口尚未启动，请先完成数据库升级并重启后端';
  return error.response?.data?.message || (error.response ? '操作失败，请稍后重试' : '无法连接账号服务，请检查后端是否启动');
}
