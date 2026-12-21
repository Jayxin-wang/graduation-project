<!--
个人中心的购物袋组件：列表、单选/全选、数量、移除和已选金额。
与商城抽屉共用 stores/cart.js；未选商品继续保留，只不参与金额计算。
结算窗口提交待付款订单，再由用户选择模拟支付；已付款农户商品可由对应农户发货。
-->
<script setup>
import { RouterLink } from 'vue-router';
import AccountIcon from './AccountIcon.vue';
import { cart, cartEntries, unselected, selectedCount, subtotal, allSelected, partiallySelected,
  cartLoading, cartError, cartNotice, isOwnProduct, changeQuantity, removeFromCart, selectCartItem, selectAllCartItems } from '../stores/cart.js';
import { openCheckout as checkout } from '../stores/checkout.js';

</script>

<template>
  <div class="account-bag">
    <p v-if="cartLoading" class="account-data-status">正在从服务器加载购物袋...</p>
    <p v-if="cartError || cartNotice" class="account-data-error" role="alert">{{ cartError || cartNotice }}</p>
    <template v-if="cartEntries.length">
      <div class="account-bag-toolbar">
        <label><input class="account-bag-select-all" type="checkbox" :checked="allSelected" :indeterminate.prop="partiallySelected" @change="selectAllCartItems($event.target.checked)" />全选</label>
        <span>未勾选的商品会继续保留在购物袋中</span>
      </div>
      <table class="account-bag-table">
        <caption class="visually-hidden">购物袋商品，支持勾选、调整数量和移除</caption>
        <thead><tr><th scope="col"><span class="visually-hidden">勾选商品</span></th><th scope="col">商品信息</th><th scope="col">单价</th><th scope="col">数量</th><th scope="col">小计</th><th scope="col">操作</th></tr></thead>
        <tbody>
          <tr v-for="product in cartEntries" :key="product.id" :data-product="product.id" :class="{ 'is-unselected': unselected[product.id] === false, 'is-own-product': isOwnProduct(product.id) }">
            <td class="account-bag-choice"><input type="checkbox" :disabled="isOwnProduct(product.id)" :aria-label="'勾选' + product.name" :checked="!isOwnProduct(product.id) && unselected[product.id] !== false" @change="selectCartItem(product.id, $event.target.checked)" /></td>
            <td class="account-bag-product"><div><el-image :src="product.image" :alt="product.name" fit="cover"><template #error><AccountIcon name="photo" /></template></el-image><div><strong>{{ product.name }}</strong><small>{{ product.origin }}</small><span>{{ isOwnProduct(product.id) ? '农户不能购买自己的商品' : product.unit }}</span></div></div></td>
            <td class="account-bag-price">¥{{ product.price.toFixed(2) }}</td>
            <td class="account-bag-quantity"><div><button type="button" :aria-label="'减少' + product.name + '数量'" :disabled="cart[product.id] <= 1" @click="changeQuantity(product.id, -1)">−</button><span>{{ cart[product.id] }}</span><button type="button" :aria-label="'增加' + product.name + '数量'" :disabled="isOwnProduct(product.id)" :title="isOwnProduct(product.id) ? '农户不能购买自己的商品' : '增加数量'" @click="changeQuantity(product.id, 1)">+</button></div></td>
            <td class="account-bag-line-total">¥{{ (product.price * cart[product.id]).toFixed(2) }}</td>
            <td class="account-bag-action"><button type="button" :aria-label="'移除' + product.name" @click="removeFromCart(product.id)">移除</button></td>
          </tr>
        </tbody>
      </table>
      <div class="account-bag-footer">
        <span class="account-bag-selected-summary">已选 <strong>{{ selectedCount }}</strong> 件好物</span>
        <div class="account-bag-total"><span>已选商品合计</span><strong>¥{{ subtotal.toFixed(2) }}</strong></div>
        <button type="button" class="account-bag-checkout" :disabled="!selectedCount" @click="checkout">继续结算 <span aria-hidden="true">→</span></button>
      </div>
    </template>
    <div v-else class="account-bag-empty">
      <span class="account-bag-empty-icon"><AccountIcon name="bag" /></span><h3>购物袋还空着，装一点新鲜吧</h3><p>收藏的好物也可以直接加入购物袋，慢慢挑选喜欢的味道。</p>
      <RouterLink :to="{ name: 'mall', hash: '#products' }" class="account-bag-browse">去挑好物 <span aria-hidden="true">→</span></RouterLink>
    </div>
  </div>
</template>

<style scoped>
.account-bag input[type="checkbox"] { width: 15px; height: 15px; margin: 0; accent-color: #557b47; cursor: pointer; }
.account-data-status, .account-data-error { margin: 18px 0 0; color: #92a084; font-size: 11px; line-height: 1.8; }
.account-data-error { color: #b4755e; }
.account-bag-toolbar { display: flex; align-items: center; justify-content: space-between; gap: 20px; padding: 20px 0 14px; }
.account-bag-toolbar label { display: flex; align-items: center; gap: 9px; color: #627454; font-size: 12px; cursor: pointer; }
.account-bag-toolbar > span { color: #a1aa94; font-size: 10px; line-height: 1.6; }
.account-bag-table { width: 100%; border-collapse: collapse; text-align: left; }
.account-bag-table th { padding: 12px 10px; color: #97a18a; background: #f7f9f1; font-size: 10px; font-weight: 400; }
.account-bag-table td { padding: 21px 10px; border-bottom: 1px solid #edf0e6; }
.account-bag-table th:first-child, .account-bag-choice { width: 25px; padding-left: 1px; }
.account-bag-product { width: 43%; }
.account-bag-product > div { display: flex; align-items: center; gap: 15px; }
.account-bag-product .el-image { display: flex; align-items: center; justify-content: center; flex-shrink: 0; width: 66px; height: 66px; border-radius: 5px; color: #a1b18e; background: #f0f4e9; }
.account-bag-product .el-image svg { width: 25px; height: 25px; }
.account-bag-product strong { display: block; color: #4b603f; font-size: 13px; font-weight: 500; line-height: 1.7; }
.account-bag-product small { display: block; margin-top: 5px; color: #9ba48e; font-size: 10px; }
.account-bag-product span { display: block; margin-top: 5px; color: #acb19f; font-size: 9px; }
.account-bag-price { color: #7c886f; font-size: 12px; white-space: nowrap; }
.account-bag-quantity > div { display: inline-flex; align-items: center; height: 29px; overflow: hidden; border: 1px solid #e0e6d7; border-radius: 4px; }
.account-bag-quantity button { display: grid; place-items: center; width: 26px; height: 100%; padding: 0; border: 0; color: #76896a; background: #f6f8f0; font-size: 14px; cursor: pointer; }
.account-bag-quantity button:disabled { color: #c5ccb9; cursor: default; }
.account-bag-quantity span { display: inline-block; min-width: 30px; padding: 0 4px; color: #5b704d; font-size: 11px; text-align: center; }
.account-bag-line-total { color: #b57850; font-size: 13px; white-space: nowrap; }
.account-bag-action button { padding: 0; border: 0; color: #a1a994; background: transparent; font-size: 10px; white-space: nowrap; cursor: pointer; }
.account-bag-action button:hover { color: #b47558; }
.account-bag-table tr.is-unselected { background: #fbfcf7; }
.account-bag-table tr.is-own-product { background: #f7f8f4; color: #a7afa0; }
.account-bag-footer { display: flex; align-items: center; flex-wrap: wrap; gap: 20px; padding: 23px 0 3px; }
.account-bag-selected-summary { margin-right: auto; color: #98a28c; font-size: 11px; }
.account-bag-selected-summary strong { margin: 0 3px; color: #678253; font-weight: 500; }
.account-bag-total { display: flex; align-items: baseline; flex-wrap: wrap; gap: 10px; }
.account-bag-total > span { color: #9aa68d; font-size: 10px; }
.account-bag-total strong { color: #b57850; font-size: 23px; font-weight: 500; }
.account-bag-checkout { display: inline-flex; align-items: center; justify-content: center; gap: 26px; min-height: 40px; padding: 10px 21px; border: 0; border-radius: 4px; color: #fffef7; background: #315e40; font-size: 12px; cursor: pointer; }
.account-bag-checkout:hover { background: #244733; }
.account-bag-checkout:disabled { background: #c4cdb6; cursor: default; }
.account-bag-empty { display: flex; align-items: center; justify-content: center; flex-direction: column; min-height: 350px; padding: 40px 15px; text-align: center; }
.account-bag-empty-icon { display: grid; place-items: center; width: 80px; height: 80px; margin-bottom: 22px; border-radius: 50%; color: #9eaf89; background: #f0f4e9; }
.account-bag-empty-icon svg { width: 34px; height: 34px; }
.account-bag-empty h3 { margin: 0; color: #536348; font-size: 18px; font-weight: 500; }
.account-bag-empty p { margin: 14px 0 27px; color: #98a18d; font-size: 12px; line-height: 1.8; }
.account-bag-browse { display: inline-flex; align-items: center; gap: 28px; padding: 11px 22px; border-radius: 4px; color: #fcfdf8; background: #315e40; font-size: 12px; }
.account-bag-browse:hover { background: #244733; }
@media (max-width: 800px) {
  .account-bag-table th { padding: 11px 5px; }
  .account-bag-table td { padding: 18px 5px; }
  .account-bag-product > div { gap: 10px; }
  .account-bag-product { width: 40%; }
  .account-bag-product .el-image { width: 52px; height: 52px; }
}
@media (max-width: 600px) {
  .account-bag-toolbar { align-items: flex-start; gap: 15px; }
  .account-bag-toolbar > span { max-width: 180px; font-size: 9px; }
  .account-bag-table, .account-bag-table tbody { display: block; }
  .account-bag-table thead { display: none; }
  .account-bag-table tr { display: grid; grid-template-columns: 20px minmax(0, 1fr) auto; align-items: center; column-gap: 8px; row-gap: 14px; padding: 18px 0; border-bottom: 1px solid #edf0e6; }
  .account-bag-table td { width: auto; padding: 0; border: 0; }
  .account-bag-choice { grid-column: 1; grid-row: 1 / 4; align-self: start; margin-top: 19px; }
  .account-bag-product { grid-column: 2 / 4; grid-row: 1; }
  .account-bag-table .account-bag-price { display: none; }
  .account-bag-quantity { grid-column: 2; grid-row: 2; }
  .account-bag-line-total { grid-column: 3; grid-row: 2; text-align: right; }
  .account-bag-action { grid-column: 3; grid-row: 3; text-align: right; }
  .account-bag-footer { gap: 14px 12px; }
  .account-bag-selected-summary { flex-basis: 100%; }
  .account-bag-total { flex: 1; gap: 5px; }
  .account-bag-total strong { font-size: 20px; }
  .account-bag-checkout { gap: 15px; padding: 10px 15px; font-size: 11px; }
  .account-bag-empty { min-height: 300px; }
  .account-bag-empty h3 { font-size: 16px; }
}
</style>
