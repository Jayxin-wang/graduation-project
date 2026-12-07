/** 按生日与当前本地日期计算周岁；未填写、无效或未来生日返回 null。 */
export function ageFromBirthday(birthday, today = new Date()) {
  if (typeof birthday !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(birthday)) return null;
  // 先验证日期没有被 Date 自动进位，例如 2 月 30 日不能当作有效生日。
  const [year, month, day] = birthday.split('-').map(Number);
  const birth = new Date(year, month - 1, day);
  if (year < 1900 || birth.getFullYear() !== year || birth.getMonth() !== month - 1 || birth.getDate() !== day) return null;
  // 先计算年份差；今年生日未到时再减一岁，得到周岁。
  let age = today.getFullYear() - year;
  if (today.getMonth() + 1 < month || (today.getMonth() + 1 === month && today.getDate() < day)) age -= 1;
  return age < 0 ? null : age;
}
