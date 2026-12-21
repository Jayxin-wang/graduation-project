import type { ProductProvenance } from './product-provenance';

export type Product = {
  id: string; name: string; category: string; origin: string; description: string; featured?: number; images?: string[];
  salesQuantity?: number | null; provenance?: ProductProvenance | null;
  price: string; unit: string; badge: string; image: string; stock: number;
  status: 'ON_SALE' | 'PENDING' | 'DRAFT' | 'OFF_SHELF'; ownerId?: string;
};
// 与 Web 商城 Mall.vue 的分类配置保持同名、同排序。
export const categories = ['蔬菜', '水果', '粮油', '菌菇', '禽蛋鲜肉', '川海生鲜', '乳制鲜品', '清野芳集', '礼盒'];
export const mockProducts: Product[] = [
  { id: 'tomato', name: '沙瓤粉番茄', category: '蔬菜', origin: '山东 · 寿光', description: '自然熟透，酸甜多汁', price: '16.80', unit: '/ 500g', badge: '自然熟成', image: '/assets/tomato.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
  { id: 'apple', name: '高山脆甜苹果', category: '水果', origin: '陕西 · 洛川', description: '昼夜温差孕育的脆甜', price: '28.00', unit: '/ 2.5kg', badge: '本周人气', image: '/assets/apple.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
  { id: 'rice', name: '稻花香新米', category: '粮油', origin: '黑龙江 · 五常', description: '秋收头茬，开袋有米香', price: '49.00', unit: '/ 2.5kg', badge: '秋收新米', image: '/assets/rice.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
  { id: 'pumpkin', name: '贝贝板栗南瓜', category: '蔬菜', origin: '浙江 · 金华', description: '粉糯香甜，蒸着就好吃', price: '12.90', unit: '/ 2个', badge: '本季限定', image: '/assets/pumpkin.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
  { id: 'mushroom', name: '山林椴木香菇', category: '菌菇', origin: '浙江 · 庆元', description: '椴木慢养，菌香浓郁', price: '25.00', unit: '/ 250g', badge: '山野风物', image: '/assets/mushroom.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
  { id: 'eggs', name: '谷养鲜鸡蛋', category: '禽蛋鲜肉', origin: '安徽 · 宣城', description: '谷物散养，蛋黄自然醇香', price: '22.80', unit: '/ 10枚', badge: '谷养鲜蛋', image: '/assets/eggs.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
  { id: 'milk', name: '牧场鲜牛乳', category: '乳制鲜品', origin: '内蒙古 · 呼和浩特', description: '冷藏配送，醇厚清甜', price: '19.90', unit: '/ 950ml', badge: '冷藏鲜达', image: '/assets/milk.jpg', stock: 50, status: 'ON_SALE', ownerId: 'demo-farmer' },
];
