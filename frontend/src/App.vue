<!-- 根组件：RouterView 展示当前页面，KeepAlive 缓存 Mall 的浏览与筛选状态。 -->
<script setup>
import { RouterView } from 'vue-router';
import FarmerReviewNotice from './components/FarmerReviewNotice.vue';
import CheckoutDialog from './components/CheckoutDialog.vue';
</script>

<template>
  <FarmerReviewNotice />
  <CheckoutDialog />
  <RouterView v-slot="{ Component }">
    <!-- 暂存商城页面，往返个人中心时保留商品筛选、收藏和购物袋状态。 -->
    <KeepAlive include="Mall">
      <component :is="Component" v-if="Component" />
    </KeepAlive>
  </RouterView>
</template>
