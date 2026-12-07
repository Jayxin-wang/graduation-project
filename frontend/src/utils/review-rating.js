/** 历史评论可能没有评分；不能把缺失值显示成零分或五星。 */
export const hasReviewRating = value => Number.isFinite(Number(value)) && Number(value) >= 0.5 && Number(value) <= 5;
// 综合分保留两位小数；星星图形按最接近的半星展示。
export const reviewStars = value => hasReviewRating(value) ? Math.round(Number(value) * 2) / 2 : 0;
export const reviewScore = value => hasReviewRating(value) ? Number(value).toFixed(2) : '暂无评分';
