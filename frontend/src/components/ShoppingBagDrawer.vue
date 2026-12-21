<!-- 商品详情使用的购物袋侧栏：复用全站购物袋数据和结算窗口，关闭不改变页面滚动位置。 -->
<script setup>
import { computed, watch } from 'vue';
import AccountIcon from './AccountIcon.vue';
import { currentUser } from '../stores/session.js';
import { cart, cartEntries, cartCount, unselected, selectedCount, subtotal, allSelected, partiallySelected,
  cartLoading, cartError, cartNotice, isOwnProduct, changeQuantity, removeFromCart, selectCartItem, selectAllCartItems } from '../stores/cart.js';
import { openCheckout } from '../stores/checkout.js';

const props = defineProps({ modelValue: Boolean });
const emit = defineEmits(['update:modelValue']);
const opened = computed({ get: () => props.modelValue && Boolean(currentUser.value), set: value => emit('update:modelValue', value) });
const unavailable = computed(() => cartLoading.value || Boolean(cartError.value));
// 登录状态变化时关闭侧栏；商品数量、勾选和金额始终由共享 store 按当前账号提供。
watch(() => currentUser.value?.id, () => { opened.value = false; });
function checkout() {
  if (unavailable.value || !selectedCount.value) return;
  // 保留侧栏在结算窗口后方，取消结算时仍能继续编辑购物袋。
  openCheckout();
}
</script>

<template>
  <el-drawer v-model="opened" title="我的购物袋" class="shopping-bag-drawer" direction="rtl" size="430px" append-to-body destroy-on-close>
    <template #header="{ titleId }"><div class="shopping-bag-heading"><p class="section-kicker">YOUR HARVEST</p><h2 :id="titleId">我的购物袋 <span>({{ cartCount }})</span></h2></div></template>
    <p v-if="cartLoading" class="shopping-bag-status" role="status">正在加载购物袋…</p>
    <el-alert v-if="cartError" :title="cartError" type="error" :closable="false" show-icon />
    <el-alert v-else-if="cartNotice" :title="cartNotice" type="warning" :closable="false" show-icon />
    <template v-if="cartEntries.length">
      <div class="shopping-bag-toolbar"><label><input type="checkbox" aria-label="全选购物袋商品" :disabled="unavailable" :checked="allSelected" :indeterminate.prop="partiallySelected" @change="selectAllCartItems($event.target.checked)" />全选</label><span>取消勾选的商品仍会保留</span></div>
      <div class="bag-items">
        <div v-for="product in cartEntries" :key="product.id" class="bag-row" :data-product="product.id" :class="{ 'is-unselected': unselected[product.id] === false, 'is-own-product': isOwnProduct(product.id) }">
          <label class="cart-select"><input type="checkbox" :aria-label="'勾选' + product.name" :disabled="unavailable || isOwnProduct(product.id)" :checked="!isOwnProduct(product.id) && unselected[product.id] !== false" @change="selectCartItem(product.id, $event.target.checked)" /></label>
          <img :src="product.image" :alt="product.name" />
          <div class="bag-row-info"><strong>{{ product.name }}</strong><small>{{ product.unit }} · {{ product.origin }}</small><small v-if="isOwnProduct(product.id)" class="shopping-bag-own-warning">自家商品不可购买</small>
            <div class="quantity-control"><button type="button" :disabled="unavailable" :aria-label="'减少' + product.name + '数量'" @click="changeQuantity(product.id, -1)">−</button><span>{{ cart[product.id] }}</span><button type="button" :disabled="unavailable || isOwnProduct(product.id) || cart[product.id] >= 999" :aria-label="'增加' + product.name + '数量'" @click="changeQuantity(product.id, 1)">+</button></div>
          </div>
          <div class="bag-row-total"><span>¥{{ (product.price * cart[product.id]).toFixed(2) }}</span><button class="remove-item" type="button" :disabled="unavailable" :aria-label="'移除' + product.name" @click="removeFromCart(product.id)">移除</button></div>
        </div>
      </div>
    </template>
    <div v-else-if="!cartLoading && !cartError" class="bag-empty shopping-bag-empty"><AccountIcon name="bag" /><p>购物袋还是空的</p><button type="button" @click="opened = false">继续挑选好物</button></div>
    <template #footer>
      <div v-if="cartEntries.length" class="drawer-footer">
        <div class="shipping-progress"><div><span>已选 {{ selectedCount }} 件商品</span><span>演示订单免运费</span></div><span class="shipping-track"><i :style="{ width: selectedCount ? '100%' : '0%' }"></i></span></div>
        <div class="subtotal"><span>已选商品小计</span><strong>¥{{ subtotal.toFixed(2) }}</strong></div>
        <button class="checkout-button" type="button" :disabled="unavailable || !selectedCount" @click="checkout">继续结算 <span aria-hidden="true">→</span></button>
      </div>
    </template>
  </el-drawer>
</template>

<style>
/* 抽屉被传送到 body，因此在抽屉根元素声明主题；不覆盖商城首页原来的侧栏。 */
.shopping-bag-drawer.el-drawer { --el-color-primary: #315e40; --el-text-color-primary: #304433; max-width: 100vw; height: 100dvh; background: #fbfbf7; font-family: var(--font); box-shadow: -12px 0 40px #1623181f; }
.shopping-bag-drawer .el-drawer__header { flex-shrink: 0; align-items: flex-start; margin: 0 25px; padding: 25px 0 18px; border-bottom: 1px solid #e6e9df; }
.shopping-bag-drawer .el-drawer__close-btn { color: #6e7b62; }
.shopping-bag-heading .section-kicker { margin: 0 0 6px; }
.shopping-bag-heading h2 { margin: 0; color: #2e3b2e; font-size: 20px; font-weight: 600; }
.shopping-bag-heading h2 span { color: #8a9083; font-size: 12px; font-weight: 400; }
.shopping-bag-drawer .el-drawer__body { min-height: 0; padding: 0 25px; overflow-y: auto; overscroll-behavior: contain; }
.shopping-bag-drawer .bag-items { overflow: visible; }
.shopping-bag-drawer .el-drawer__footer { flex-shrink: 0; padding: 0 25px 21px; }
.shopping-bag-drawer .drawer-footer { text-align: left; }
.shopping-bag-toolbar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 8px; padding: 16px 0 4px; color: #66775b; font-size: 11px; }
.shopping-bag-toolbar label { display: inline-flex; align-items: center; gap: 8px; cursor: pointer; }
.shopping-bag-toolbar input { width: 15px; height: 15px; margin: 0; accent-color: #315e40; }
.shopping-bag-toolbar > span { color: #9aa18f; font-size: 10px; }
.shopping-bag-status { margin: 20px 0; color: #859278; font-size: 12px; }
.shopping-bag-empty { min-height: 70%; padding-bottom: 0; }
.shopping-bag-empty > svg { width: 45px; height: 45px; margin-bottom: 12px; color: #91a27f; }
.shopping-bag-drawer .quantity-control button:disabled, .shopping-bag-drawer .remove-item:disabled { opacity: .4; cursor: not-allowed; }
.shopping-bag-drawer .checkout-button:disabled { background: #b7c5ac; cursor: not-allowed; }
.shopping-bag-drawer .shopping-bag-own-warning { color: #b07852; }
@media (max-width: 380px) {
  .shopping-bag-drawer .el-drawer__header { margin-right: 16px; margin-left: 16px; }
  .shopping-bag-drawer .el-drawer__body { padding-right: 16px; padding-left: 16px; }
  .shopping-bag-drawer .el-drawer__footer { padding-right: 16px; padding-left: 16px; }
  .shopping-bag-drawer .bag-row { grid-template-columns: 18px 54px minmax(0, 1fr) auto; gap: 8px; }
  .shopping-bag-drawer .bag-row img { width: 54px; height: 62px; }
  .shopping-bag-drawer .bag-row-total { font-size: 11px; }
}
</style>
