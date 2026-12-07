// 商城与个人中心共用同一份演示商品，后续可在这里替换为商品接口数据。
/**
 * 字段说明：id 唯一编号；name 名称；category 分类；origin 产地；description 简介。
 * price 为数字价格，unit 为规格显示；badge 是角标，image 为远程图片地址。
 * featured 越小越靠前，仅用于推荐排序；本文件不代表真实价格、库存和货源。
 * 将来接商品 API 时，继续保持这些字段或在接口层转换，减少页面改动。
 */
export const products = [
  { id: "tomato", name: "沙瓤粉番茄", category: "蔬菜", origin: "山东 · 寿光", description: "自然熟透，酸甜多汁", price: 16.8, unit: "/ 500g", badge: "自然熟成", image: "https://images.unsplash.com/photo-1546094096-0df4bcaaa337?auto=format&fit=crop&w=800&q=82", featured: 1 },
  { id: "apple", name: "高山脆甜苹果", category: "水果", origin: "陕西 · 洛川", description: "昼夜温差孕育的脆甜", price: 28, unit: "/ 2.5kg", badge: "本周人气", image: "https://images.unsplash.com/photo-1560806887-1e4cd0b6cbd6?auto=format&fit=crop&w=800&q=82", featured: 2 },
  { id: "rice", name: "稻花香新米", category: "粮油", origin: "黑龙江 · 五常", description: "秋收头茬，开袋有米香", price: 49, unit: "/ 2.5kg", badge: "秋收新米", image: "https://images.unsplash.com/photo-1586201375761-83865001e31c?auto=format&fit=crop&w=800&q=82", featured: 3 },
  { id: "pumpkin", name: "贝贝板栗南瓜", category: "蔬菜", origin: "浙江 · 金华", description: "粉糯香甜，蒸着就好吃", price: 12.9, unit: "/ 2个", badge: "本季限定", image: "https://images.unsplash.com/photo-1570586437263-ab629fccc818?auto=format&fit=crop&w=800&q=82", featured: 4 },
  { id: "mushroom", name: "山林椴木香菇", category: "菌菇", origin: "浙江 · 庆元", description: "椴木慢养，菌香浓郁", price: 25, unit: "/ 250g", badge: "山野风物", image: "https://images.unsplash.com/photo-1504545102780-26774c1bb073?auto=format&fit=crop&w=800&q=82", featured: 5 },
  { id: "pear", name: "砀山酥梨", category: "水果", origin: "安徽 · 砀山", description: "皮薄肉细，清润多汁", price: 19.9, unit: "/ 2.5kg", badge: "清甜多汁", image: "https://images.unsplash.com/photo-1519996529931-28324d269d0d?auto=format&fit=crop&w=800&q=82", featured: 6 },
  { id: "oil", name: "古法压榨菜籽油", category: "粮油", origin: "安徽 · 六安", description: "小锅慢榨，留住菜籽香", price: 68, unit: "/ 1L", badge: "古法压榨", image: "https://images.unsplash.com/photo-1474979266404-7eaacbcd87c5?auto=format&fit=crop&w=800&q=82", featured: 7 },
  { id: "gift", name: "秋日丰收风物礼", category: "礼盒", origin: "禾风集 · 精选", description: "把一季好味，送给重要的人", price: 128, unit: "/ 盒", badge: "节气礼赠", image: "https://images.unsplash.com/photo-1513201099705-a9746e1e201f?auto=format&fit=crop&w=800&q=82", featured: 8 },
  { id: "eggs", name: "谷养鲜鸡蛋", category: "禽蛋鲜肉", origin: "安徽 · 宣城", description: "谷物散养，蛋黄自然醇香", price: 22.8, unit: "/ 10枚", badge: "谷养鲜蛋", image: "https://images.unsplash.com/photo-1518569656558-1f25e69d93d7?auto=format&fit=crop&w=800&q=82", featured: 5 },
  { id: "seafood", name: "舟山东海带鱼", category: "川海生鲜", origin: "浙江 · 舟山", description: "冰鲜锁鲜，肉质细嫩鲜美", price: 35.8, unit: "/ 500g", badge: "东海鲜捕", image: "https://images.unsplash.com/photo-1510130387422-82bed34b37e9?auto=format&fit=crop&w=800&q=82", featured: 6 },
  { id: "milk", name: "牧场鲜牛乳", category: "乳制鲜品", origin: "内蒙古 · 呼和浩特", description: "冷藏配送，醇厚清甜", price: 19.9, unit: "/ 950ml", badge: "冷藏鲜达", image: "https://images.unsplash.com/photo-1563636619-e9143da7973b?auto=format&fit=crop&w=800&q=82", featured: 7 },
  { id: "tea", name: "清野高山绿茶", category: "清野芳集", origin: "浙江 · 安吉", description: "高山春采，清鲜回甘", price: 68, unit: "/ 100g", badge: "春日新茶", image: "https://images.unsplash.com/photo-1564890369478-c89ca6d9cde9?auto=format&fit=crop&w=800&q=82", featured: 8 },
  { id: "pork", name: "皖南黑猪梅花肉", category: "禽蛋鲜肉", origin: "安徽 · 宣城", description: "肉质细嫩，适合煎炒炖煮", price: 38.8, unit: "/ 500g", badge: "当日分切", image: "https://images.unsplash.com/photo-1607623814075-e51df1bdc82f?auto=format&fit=crop&w=800&q=82", featured: 9 },
  { id: "flower-tea", name: "金桂花茶", category: "清野芳集", origin: "广西 · 桂林", description: "花香清雅，可单泡也可调饮", price: 32, unit: "/ 50g", badge: "窨制花茶", image: "https://images.unsplash.com/photo-1544787219-7f47ccb76574?auto=format&fit=crop&w=800&q=82", featured: 10 },
  { id: "honey", name: "山野百花成熟蜜", category: "清野芳集", origin: "浙江 · 丽水", description: "自然成熟，花香柔和清甜", price: 49, unit: "/ 500g", badge: "自然成熟蜜", image: "https://images.unsplash.com/photo-1587049352851-8d4e89133924?auto=format&fit=crop&w=800&q=82", featured: 11 },
  { id: "comb-honey", name: "土蜂巢蜜", category: "清野芳集", origin: "云南 · 保山", description: "连巢带蜜，保留蜂蜜原生风味", price: 58, unit: "/ 250g", badge: "蜂农甄选", image: "https://images.unsplash.com/photo-1587049352851-8d4e89133924?auto=format&fit=crop&w=800&q=82", featured: 16 },
];
