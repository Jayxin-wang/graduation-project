import { assetUrls } from './config';
import { request } from './request';

type Ratings = {
  overallRating: number | null; productRating: number | null;
  logisticsRating: number | null; serviceRating: number | null;
};
type Review = Ratings & {
  id: number; author: string; content: string; images: string[]; createdAt: string; reply?: string;
};
type ReviewPage = {
  available: boolean; items: Review[]; page: number; total: number;
  summary: Ratings & { count: number; withImagesCount: number };
};

const score = (value: number | null) => value == null ? '—' : Number(value).toFixed(2);

export async function productReviews(id: string, page: number, withImages: boolean) {
  const result = await request<ReviewPage>({
    url: `/products/${encodeURIComponent(id)}/reviews`, anonymous: true,
    data: { page, size: 10, withImages }
  });
  if (!result.available) return null;
  return {
    summary: { ...result.summary, score: score(result.summary.overallRating) },
    items: result.items.map(item => ({
      ...item, images: assetUrls(item.images || []), score: score(item.overallRating),
      date: item.createdAt ? new Date(item.createdAt).toLocaleDateString('zh-CN') : ''
    })),
    page: result.page, total: result.total
  };
}
export type ProductReviews = Awaited<ReturnType<typeof productReviews>>;
