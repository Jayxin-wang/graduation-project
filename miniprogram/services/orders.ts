import { getStoredUser } from '../stores/session';
import { Address, checkoutCart, Line, syncCatalog } from '../stores/shop';
import { apiAssetUrl } from './config';
import { ApiError, request } from './request';

export const buyerOrderTabs = ['全部', '待付款', '待发货', '待收货', '待评价', '退款/售后'];
const filters = ['ALL', 'UNPAID', 'PAID', 'SHIPPED', 'UNREVIEWED', 'AFTER_SALE'];
const labels = {
  UNPAID: '待付款', PAID: '待发货', PARTIAL_SHIPPED: '部分发货', SHIPPED: '待收货',
  COMPLETED: '已完成', CANCELLED: '已取消', REFUNDED: '已退款'
};
type Status = keyof typeof labels;
type RemoteItem = {
  id: number; productId: string; productName: string; image: string; unit: string; price: number;
  quantity: number; farmerId: number | null; status: Status; trackingNumber: string | null;
  reviewed: boolean; canReview: boolean;
};
type RemoteOrder = {
  id: number; buyerId: number; status: Status; totalAmount: number; createdAt: string;
  recipient: string; phone: string; address: string; items: RemoteItem[];
  shipmentGroups: { farmerId: number | null; merchantName: string }[];
  interventions: { adminName: string; reason: string }[];
};
export type OrderCounts = {
  buyerId: number; all: number; unpaid: number; unshipped: number; unreceived: number; unreviewed: number; afterSale: number;
};
export type Order = ReturnType<typeof orderView>;
export type Action = 'pay' | 'cancel' | 'receipt';

function checkBuyer(id: number) {
  if (!Number.isSafeInteger(id) || id <= 0 || Number(getStoredUser()?.id) !== id) throw new Error('登录账号已变化，请重新打开我的订单');
}
function orderView(order: RemoteOrder, buyerId: number) {
  checkBuyer(buyerId);
  if (order.buyerId !== buyerId || !Number.isSafeInteger(order.id)) throw new Error('当前账号下没有这笔订单');
  const created = new Date(order.createdAt);
  const pad = (n: number) => String(n).padStart(2, '0');
  const lines = order.items.map(item => ({
    ...item, price: Number(item.price).toFixed(2), image: apiAssetUrl(item.image) || '/assets/field.jpg',
    merchant: order.shipmentGroups?.find(group => group.farmerId === item.farmerId)?.merchantName || (item.farmerId ? '农户直供' : '禾风集自营'),
    statusLabel: labels[item.status] || item.status
  }));
  return {
    id: order.id, buyerId, status: order.status, statusLabel: labels[order.status] || order.status,
    createdAt: `${created.getFullYear()}-${pad(created.getMonth() + 1)}-${pad(created.getDate())} ${pad(created.getHours())}:${pad(created.getMinutes())}`,
    recipient: order.recipient, phone: order.phone, address: order.address, total: Number(order.totalAmount).toFixed(2),
    lines, interventions: order.interventions || [],
    canCancel: lines.length > 0 && lines.every(item => item.status === 'UNPAID' || item.status === 'PAID'),
    hint: order.status === 'UNPAID' ? '去付款' : lines.some(item => item.status === 'SHIPPED') ? '确认收货'
      : lines.some(item => item.canReview) ? '去评价' : '查看详情'
  };
}

export async function getOrderCounts() {
  const userId = Number(getStoredUser()?.id);
  checkBuyer(userId);
  const result = await request<OrderCounts>({ url: '/orders/counts' });
  checkBuyer(userId);
  if (result.buyerId !== userId) throw new Error('订单账号不一致');
  return result;
}

export async function listOrders(tab: string, page: number) {
  const userId = Number(getStoredUser()?.id);
  checkBuyer(userId);
  const result = await request<{ items: RemoteOrder[]; total: number }>({
    url: '/orders', data: { status: filters[buyerOrderTabs.indexOf(tab)] || 'ALL', page, size: 10 }
  });
  checkBuyer(userId);
  return { items: result.items.map(item => orderView(item, userId)), total: result.total };
}

export async function getOrder(id: number) {
  const userId = Number(getStoredUser()?.id);
  checkBuyer(userId);
  if (!Number.isSafeInteger(id) || id <= 0) throw new Error('订单号无效');
  return orderView(await request<RemoteOrder>({ url: `/orders/${id}` }), userId);
}

export class UnconfirmedOrder extends Error {}
export async function createOrder(userId: number, lines: Line[], address: Address, fromCart: boolean) {
  checkBuyer(userId);
  if (!/^1\d{10}$/.test(address.phone) || !address.receiver || !address.detail || address.detail.length > 200) {
    throw new Error('请检查收货人、手机号和收货地址（最多 200 字）');
  }
  const submit = async () => {
    checkBuyer(userId);
    try {
      const order = await request<RemoteOrder>({ url: fromCart ? '/orders' : '/orders/buy-now', method: 'POST', data: {
        expectedUserId: userId, recipient: address.receiver, phone: address.phone, address: address.detail,
        items: lines.map(line => ({ productId: line.id, quantity: line.quantity, expectedPrice: line.product.price }))
      } });
      checkBuyer(userId);
      if (order.buyerId !== userId || !Number.isSafeInteger(order.id)) throw new Error('订单响应异常');
      return order.id;
    } catch (error) {
      if (error instanceof ApiError && error.status < 500) throw error;
      // 超时不代表订单未创建，特别是立即购买不可自动重发。
      throw new UnconfirmedOrder('未能确认提交结果，请先到「我的订单」核对，避免重复下单。');
    }
  };
  const id = await (fromCart ? checkoutCart(userId, lines, submit) : submit());
  void syncCatalog();
  return id;
}

export async function updateOrder(order: Order, action: Action, itemId?: number) {
  checkBuyer(order.buyerId);
  const updated = await request<RemoteOrder>({ url: `/orders/${order.id}/${action}`, method: 'POST', data: {
    expectedUserId: order.buyerId, ...(action === 'receipt' ? { itemIds: [itemId] } : {})
  } });
  if (action === 'cancel' || action === 'pay') void syncCatalog();
  return orderView(updated, order.buyerId);
}

export async function reviewItem(order: Order, itemId: number, ratings: number[], content: string) {
  checkBuyer(order.buyerId);
  const [productRating, logisticsRating, serviceRating] = ratings;
  await request({ url: `/orders/${order.id}/items/${itemId}/review`, method: 'POST', data: {
    expectedUserId: order.buyerId, productRating, logisticsRating, serviceRating, content, images: []
  } });
  checkBuyer(order.buyerId);
}
