import { uploadFile, request } from './request';
import { API_BASE_URL, apiAssetUrl } from './config';
import { getToken } from '../stores/session';

export type FarmerApplicationStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'REVOKED' | 'WITHDRAWN';
export type FarmerApplication = {
  id: number; applicantName: string; contactPhone: string; villageTown: string;
  baseName: string; baseAddress: string; productTypes: string; baseIntro: string;
  identityImages: string[]; baseImages: string[]; operationImages: string[];
  applicationNote: string; status: FarmerApplicationStatus; reviewNote: string;
  createdAt: string; reviewedAt?: string | null;
};
export type FarmerApplicationResponse = { application: FarmerApplication | null; maxImagesPerGroup: number };
export type FarmerApplicationForm = {
  applicantName: string; contactPhone: string; villageTown: string; baseName: string;
  baseAddress: string; productTypes: string; baseIntro: string;
  identityImages: string[]; baseImages: string[];
  applicationNote: string; agreed: boolean;
};

type UploadResponse = { url: string };
const path = '/auth/mini-farmer-application';

export function getFarmerApplication() {
  return request<FarmerApplicationResponse>({ url: path });
}
export function submitFarmerApplication(data: FarmerApplicationForm) {
  return request<FarmerApplicationResponse>({ url: path, method: 'POST', data: data as unknown as Record<string, unknown> });
}
export function uploadFarmerApplicationImage(filePath: string) {
  return uploadFile<UploadResponse>({ url: path + '/images', filePath });
}

// 私有材料不能直接使用 <image> 访问。只为本服务的材料地址带上登录凭证，保留失败项的位置。
export async function loadFarmerPreviews(values: string[]) {
  const token = getToken();
  const prefix = API_BASE_URL + '/farmer-images/';
  return Promise.all(values.map(value => new Promise<string>(resolve => {
    const url = apiAssetUrl(value);
    if (!token || !url.startsWith(prefix) || !/^[\w-]+\.jpg$/.test(url.slice(prefix.length))) {
      resolve(''); return;
    }
    wx.downloadFile({
      url, timeout: 10000, header: { Authorization: 'Bearer ' + token },
      success: result => resolve(result.statusCode === 200 && token === getToken() ? result.tempFilePath : ''),
      fail: () => resolve('')
    });
  })));
}
