import { uploadFile, request } from './request';
import { apiAssetUrl } from './config';

export type FarmerProduct = {
  id: string; name: string; category: string; origin: string; description: string;
  price: string | number; unit: string; badge: string; image: string; images: string[];
  stock: number; published: boolean; approvalStatus: 'PENDING' | 'APPROVED' | 'REJECTED' | string;
  reviewNote?: string; updatedAt?: string; provenance?: unknown;
};
export type FarmerProductPage = { items: FarmerProduct[]; total: number; page: number; size: number; maxProductImages: number; supportsProvenance: boolean; provenanceVersion: number };
export type FarmerStatistics = { productCount: number; orderCount: number; salesQuantity: number; salesAmount: number | string };
export type FarmerDailyPoint = { date: string; orderCount: number; quantity: number; amount: number | string };
export type FarmerSlice = { code: string; label: string; count: number };
export type FarmerAnalytics = {
  days: number; generatedAt: string;
  totals: { orderCount: number; paidOrderCount: number; salesQuantity: number; salesAmount: number | string };
  period: { paidOrderCount: number; salesQuantity: number; salesAmount: number | string };
  trend: FarmerDailyPoint[]; orderStatuses: FarmerSlice[];
};
export type FarmerShipmentItem = { itemId: number; productId: string; productName: string; image: string; quantity: number; price: number | string; lineAmount: number | string; status: string; trackingNumber?: string; shippedAt?: string };
export type FarmerShipment = { trackingNumber: string; shippedAt?: string; items: FarmerShipmentItem[] };
export type FarmerOrderGroup = {
  orderId: number; buyerNickname: string; buyerPhone: string; recipient: string; address: string;
  createdAt: string; status: string; amount: number | string; totalQuantity: number; canShip: boolean;
  items: FarmerShipmentItem[]; shipments: FarmerShipment[];
};
export type FarmerComment = {
  id: number; productId: string; productName: string; buyerNickname: string; content: string;
  reply: string; createdAt: string; repliedAt?: string; image: string;
  productRating?: number | string | null; logisticsRating?: number | string | null;
  serviceRating?: number | string | null; overallRating?: number | string | null; images: string[];
};
export type FarmerProfile = {
  applicantName: string; contactPhone: string; villageTown: string; baseName: string;
  baseAddress: string; productTypes: string; baseIntro: string; applicationNote: string;
  baseImages: string[]; updatedAt?: string;
};
export type FarmerProfileUpdate = { profile: FarmerProfile; user: import('../stores/session').SessionUser };
export type ApiPage<T> = { items: T[]; total: number; page: number; size: number };
export type FarmerOrderPage = ApiPage<FarmerOrderGroup>;
export type FarmerCommentPage = ApiPage<FarmerComment>;

function query(page: number, size: number) { return '?page=' + page + '&size=' + size; }
export const farmerApi = {
  statistics: () => request<FarmerStatistics>({ url: '/farmer/statistics' }),
  analytics: (days: 7 | 30) => request<FarmerAnalytics>({ url: '/farmer/analytics?days=' + days }),
  products: (page = 0, size = 100) => request<FarmerProductPage>({ url: '/farmer/products' + query(page, size) }),
  uploadProductImage: (filePath: string) => uploadFile<{url: string}>({ url: '/farmer/products/images', filePath }),
  createProduct: (data: Record<string, unknown>) => request<FarmerProduct>({ url: '/farmer/products', method: 'POST', data }),
  updateProduct: (id: string, data: Record<string, unknown>) => request<FarmerProduct>({ url: '/farmer/products/' + encodeURIComponent(id), method: 'PUT', data }),
  publishProduct: (id: string, published: boolean) => request<FarmerProduct>({ url: '/farmer/products/' + encodeURIComponent(id) + '/publication', method: 'PUT', data: { published } }),
  orders: (page = 0, size = 20) => request<FarmerOrderPage>({ url: '/farmer/orders/groups' + query(page, size) }),
  shipOrder: (orderId: number, trackingNumber: string) => request<FarmerOrderGroup>({ url: '/farmer/orders/' + orderId + '/shipment-group', method: 'POST', data: { trackingNumber } }),
  shipItem: (itemId: number, trackingNumber: string) => request<unknown>({ url: '/farmer/orders/' + itemId + '/shipment', method: 'POST', data: { trackingNumber } }),
  comments: (page = 0, size = 20) => request<FarmerCommentPage>({ url: '/farmer/comments' + query(page, size) }),
  replyComment: (id: number, reply: string) => request<FarmerComment>({ url: '/farmer/comments/' + id + '/reply', method: 'PUT', data: { reply } }),
  profile: () => request<FarmerProfile>({ url: '/farmer/profile' }),
  updateProfile: (data: FarmerProfile) => request<FarmerProfileUpdate>({ url: '/farmer/profile', method: 'PUT', data: data as unknown as Record<string, unknown> })
};

export function productImage(value?: string) { return apiAssetUrl(value) || '/assets/field.jpg'; }
export function privateFarmerImageUrl(value?: string) { return apiAssetUrl(value); }
