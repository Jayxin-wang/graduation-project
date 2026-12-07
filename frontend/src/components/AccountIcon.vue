<!--
统一的 SVG 图标组件：name 选择 paths 中的线条数据，currentColor 跟随外部文字颜色。
仅负责展示，不包含登录、订单、收藏等业务逻辑。
-->
<script setup>
defineProps({ name: { type: String, required: true } });

// 个人中心统一使用线条图标，避免不同 emoji 在不同设备上显示不一致。
const paths = {
  settings: ['M9 3h6l1 3 3 1 2 5-2 5-3 1-1 3H9l-1-3-3-1-2-5 2-5 3-1z', 'M9 12a3 3 0 1 0 6 0 3 3 0 0 0-6 0'],
  profile: ['M8 7a4 4 0 1 0 8 0 4 4 0 0 0-8 0', 'M4 21v-2a8 8 0 0 1 16 0v2'],
  shield: ['m12 3 8 3v6c0 5-8 9-8 9s-8-4-8-9V6z', 'm8 12 3 3 5-6'],
  phone: ['M7 3h10v18H7z', 'M10 17h4'],
  lock: ['M5 10h14v11H5z', 'M8 10V7a4 4 0 0 1 8 0v3', 'M12 14v3'],
  mail: ['M3 5h18v14H3z', 'm3 6 9 7 9-7'],
  logout: ['M10 4H4v16h6', 'M10 12h11m-4-4 4 4-4 4'],
  trash: ['M4 6h16M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7M14 10v7'],
  orders: ['M5 3h14v18H5z', 'M8 8h8M8 12h8M8 16h5'],
  unpaid: ['M4 6h15v3H4a2 2 0 0 1 0-4h14', 'M3 8v12h18V9H4', 'M16 12h5v5h-5z'],
  unshipped: ['m4 7 8-4 8 4v11l-8 4-8-4z', 'm4 7 8 4 8-4M12 11v11M8 5l8 4'],
  unreceived: ['M3 6h11v12H3zM14 10h4l3 4v4h-7', 'M6 18a2 2 0 1 0 4 0 2 2 0 0 0-4 0M16 18a2 2 0 1 0 4 0 2 2 0 0 0-4 0M17 10v4h4'],
  unreviewed: ['M20 12V4H4v14h4v4l4-4h4', 'm18 12 1.2 2.5 2.8.4-2 2 .5 2.8-2.5-1.3-2.5 1.3.5-2.8-2-2 2.8-.4z'],
  afterSale: ['M4 10a8 8 0 0 1 13-5l3 3', 'M20 3v5h-5', 'M20 14a8 8 0 0 1-13 5l-3-3', 'M4 21v-5h5'],
  heart: ['M21 8.5C21 14 12 20 12 20S3 14 3 8.5a4.8 4.8 0 0 1 9-2 4.8 4.8 0 0 1 9 2Z'],
  bag: ['M5 7h14l1 14H4L5 7Z', 'M9 8V6a3 3 0 0 1 6 0v2'],
  address: ['M19 10c0 5.5-7 12-7 12S5 15.5 5 10a7 7 0 1 1 14 0Z', 'M9.5 10a2.5 2.5 0 1 0 5 0 2.5 2.5 0 0 0-5 0'],
  photo: ['M4 4h16v16H4z', 'M4 16l5-5 4 4 3-3 4 4', 'M13.5 8a1.5 1.5 0 1 0 3 0 1.5 1.5 0 0 0-3 0']
};
</script>

<template>
  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path v-for="(path, index) in paths[name] || paths.orders" :key="index" :d="path" />
  </svg>
</template>
