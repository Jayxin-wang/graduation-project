<!--
个人中心的收藏内容组件，读取共享收藏列表，不重复维护另一份商品数据。
取消收藏会同步商城爱心；加入购物袋会同步商城与个人中心的数量。
-->
<script setup>
import { RouterLink } from 'vue-router';
import { ElMessage } from 'element-plus';
import AccountIcon from './AccountIcon.vue';
import { favoriteProducts, favoritesLoading, favoritesError, toggleFavorite } from '../stores/favorites.js';
import { addCartItem, flushCart, isOwnProduct } from '../stores/cart.js';
import { currentUser } from '../stores/session.js';

/** 共享操作成功后才提示，避免登录状态变化时显示错误的成功信息。 */
async function addToBag(id) {
  if (isOwnProduct(id)) { ElMessage.warning('农户不能购买自己的商品'); return; }
  const ownerId = currentUser.value?.id;
  if (!addCartItem(id)) return ElMessage.warning('购物袋正在同步，请稍后重试');
  try {
    await flushCart();
    if (currentUser.value?.id === ownerId) ElMessage.success('已放入购物袋');
  } catch (error) { if (currentUser.value?.id === ownerId) ElMessage.warning(error.message); }
}
</script>

<template>
  <div class="account-favorites">
    <p v-if="favoritesLoading" class="account-data-status">正在从服务器加载收藏...</p>
    <p v-if="favoritesError" class="account-data-error" role="alert">{{ favoritesError }}</p>
    <div v-if="favoriteProducts.length" class="account-favorites-grid">
      <article v-for="product in favoriteProducts" :key="product.id" class="account-favorite-item" :data-product="product.id">
        <div class="account-favorite-picture">
          <el-image :src="product.image" :alt="product.name" fit="cover" loading="lazy">
            <template #error><div class="account-favorite-image-fallback"><AccountIcon name="photo" /><span>禾风集 · 当季好物</span></div></template>
          </el-image>
          <button type="button" class="account-favorite-remove" :aria-label="'取消收藏' + product.name" title="取消收藏" @click="toggleFavorite(product.id)"><AccountIcon name="heart" /></button>
          <span class="account-favorite-badge">{{ product.badge }}</span>
        </div>
        <div class="account-favorite-copy">
          <small>{{ product.origin }}</small><h3>{{ product.name }}</h3><p>{{ product.description }}</p>
          <div class="account-favorite-price"><strong>¥{{ product.price.toFixed(2) }}</strong><span>{{ product.unit }}</span></div>
          <button type="button" class="account-favorite-add" :disabled="isOwnProduct(product.id)" @click="addToBag(product.id)"><AccountIcon name="bag" />{{ isOwnProduct(product.id) ? '不可购买自家商品' : '加入购物袋' }}</button>
        </div>
      </article>
    </div>
    <div v-else class="account-favorites-empty">
      <span class="account-favorites-empty-icon"><AccountIcon name="heart" /></span>
      <h3>把喜欢的好物，慢慢收藏</h3><p>在商城点亮爱心，喜欢的时令好物就会出现在这里。</p>
      <RouterLink :to="{ name: 'mall', hash: '#products' }" class="account-favorites-browse">去发现好物 <span aria-hidden="true">→</span></RouterLink>
    </div>
  </div>
</template>

<style scoped>
.account-favorites-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 20px; padding: 24px 0 3px; }
.account-data-status, .account-data-error { margin: 18px 0 0; color: #92a084; font-size: 11px; line-height: 1.8; }
.account-data-error { color: #b4755e; }
.account-favorite-item { min-width: 0; overflow: hidden; border: 1px solid #e7ebdf; border-radius: 8px; background: #fff; transition: border-color .2s, box-shadow .2s; }
.account-favorite-item:hover { border-color: #b9cbaa; box-shadow: 0 5px 17px #36532a0a; }
.account-favorite-picture { position: relative; aspect-ratio: 1.2; overflow: hidden; background: #f0f3e9; }
.account-favorite-picture .el-image { display: block; width: 100%; height: 100%; }
.account-favorite-image-fallback { display: flex; align-items: center; justify-content: center; flex-direction: column; gap: 10px; height: 100%; color: #a1b08e; font-size: 10px; }
.account-favorite-image-fallback svg { width: 35px; height: 35px; }
.account-favorite-remove { position: absolute; top: 10px; right: 10px; display: grid; place-items: center; width: 29px; height: 29px; padding: 6px; border: 0; border-radius: 50%; color: #c07c64; background: #fffef7eb; cursor: pointer; }
.account-favorite-remove svg { width: 17px; height: 17px; fill: #c78b7666; }
.account-favorite-remove:hover { background: #fff; color: #ac614e; }
.account-favorite-badge { position: absolute; bottom: 10px; left: 10px; max-width: calc(100% - 20px); padding: 4px 7px; border-radius: 3px; color: #596d45; background: #fffff0e8; font-size: 9px; }
.account-favorite-copy { padding: 14px; }
.account-favorite-copy > small { color: #a0a78f; font-size: 9px; }
.account-favorite-copy h3 { margin: 7px 0 6px; color: #425638; font-size: 13px; font-weight: 500; line-height: 1.6; }
.account-favorite-copy > p { margin: 0; color: #9ba38e; font-size: 10px; line-height: 1.7; }
.account-favorite-price { display: flex; align-items: baseline; flex-wrap: wrap; gap: 4px; margin-top: 13px; }
.account-favorite-price strong { color: #b97850; font-size: 17px; font-weight: 500; }
.account-favorite-price > span { color: #a3a995; font-size: 9px; }
.account-favorite-add { display: flex; align-items: center; justify-content: center; gap: 7px; width: 100%; margin-top: 14px; padding: 9px 5px; border: 1px solid #dce6d0; border-radius: 4px; color: #537344; background: #f2f6eb; font-size: 11px; cursor: pointer; }
.account-favorite-add:hover { border-color: #a6bf92; background: #eaf2df; }
.account-favorite-add:disabled { border-color: #e3e7de; color: #a4aca0; background: #f2f4ef; cursor: not-allowed; }
.account-favorite-add:disabled:hover { border-color: #e3e7de; background: #f2f4ef; }
.account-favorite-add svg { width: 14px; height: 14px; }
.account-favorites-empty { display: flex; align-items: center; justify-content: center; flex-direction: column; min-height: 350px; padding: 40px 15px; text-align: center; }
.account-favorites-empty-icon { display: grid; place-items: center; width: 80px; height: 80px; margin-bottom: 22px; border-radius: 50%; color: #9eaf89; background: #f0f4e9; }
.account-favorites-empty-icon svg { width: 34px; height: 34px; }
.account-favorites-empty h3 { margin: 0; color: #536348; font-size: 18px; font-weight: 500; }
.account-favorites-empty p { margin: 14px 0 27px; color: #98a18d; font-size: 12px; line-height: 1.8; }
.account-favorites-browse { display: inline-flex; align-items: center; gap: 28px; padding: 11px 22px; border-radius: 4px; color: #fcfdf8; background: #315e40; font-size: 12px; }
.account-favorites-browse:hover { background: #244733; }
@media (max-width: 950px) { .account-favorites-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; } }
@media (max-width: 640px) { .account-favorites-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; padding-top: 20px; } .account-favorite-copy { padding: 11px; } .account-favorite-copy h3 { font-size: 12px; } .account-favorites-empty { min-height: 300px; } .account-favorites-empty h3 { font-size: 16px; } }
@media (max-width: 360px) { .account-favorites-grid { grid-template-columns: 1fr; } }
</style>
