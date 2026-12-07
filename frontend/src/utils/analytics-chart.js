/** 只展示后端真实汇总值，不推测销量或添加演示订单。 */
export const chartMoney = value => Number(value || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
export const chartNumber = value => Number(value || 0).toLocaleString('zh-CN');
export function chartMaximum(value) {
  if (!(value > 0)) return 1;
  const magnitude = 10 ** Math.floor(Math.log10(value));
  return Math.ceil(value / magnitude / .5) * .5 * magnitude;
}
export function chartTick(value) {
  if (value >= 10000) return Number((value / 10000).toFixed(1)) + '万';
  return Number(value.toFixed(2)).toLocaleString('zh-CN');
}
