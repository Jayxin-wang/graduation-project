import { request } from './request';
import { SessionUser } from '../stores/session';

export type SecurityAction = 'CHANGE_PHONE' | 'BIND_EMAIL' | 'DELETE_ACCOUNT';
export type SecurityCodeResponse = {
  message: string; retryAfterSeconds: number; expiresInSeconds: number; developmentCode?: string | null;
};
export type SecurityMessage = { message: string };
export type SecurityUserResponse = { user: SessionUser };

const path = '/auth/mini-security';
export function sendSecurityCode(data: {
  expectedUserId: number; currentPassword: string; action: SecurityAction; target?: string;
}) {
  return request<SecurityCodeResponse>({ url: `${path}/codes`, method: 'POST', data });
}
export function changeLoginPhone(data: {
  expectedUserId: number; currentPassword: string; newPhone: string; code: string;
}) {
  return request<SecurityMessage>({ url: `${path}/phone`, method: 'PUT', data });
}
export function changeLoginPassword(data: {
  expectedUserId: number; currentPassword: string; newPassword: string;
}) {
  return request<SecurityMessage>({ url: `${path}/password`, method: 'PUT', data });
}
export function updateBoundEmail(data: {
  expectedUserId: number; currentPassword: string; email: string; code: string;
}) {
  return request<SecurityUserResponse>({ url: `${path}/email`, method: 'PUT', data });
}
export function deleteAccount(data: {
  expectedUserId: number; currentPassword: string; code: string; confirmed: boolean;
}) {
  return request<SecurityMessage>({ url: path, method: 'DELETE', data });
}