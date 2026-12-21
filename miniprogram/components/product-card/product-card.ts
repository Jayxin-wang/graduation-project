import type { Product } from '../../data/mock-products';
import { addToCart } from '../../services/product-actions';

const categoryFallbackImages: Record<string, string> = {
  '蔬菜': '/assets/tomato.jpg',
  '水果': '/assets/apple.jpg',
  '粮油': '/assets/rice.jpg',
  '菌菇': '/assets/mushroom.jpg',
  '禽蛋鲜肉': '/assets/eggs.jpg',
  '乳制鲜品': '/assets/milk.jpg',
  '清野芳集': '/assets/mushroom.jpg',
  '礼盒': '/assets/field.jpg'
};

function fallbackImage(product?: Product) {
  return (product && categoryFallbackImages[product.category]) || '/assets/field.jpg';
}

Component({
  properties: {
    product: { type: Object, value: {} },
    compact: { type: Boolean, value: false }
  },
  data: { imageSource: '' },
  observers: {
    product(product: Product) {
      this.setData({ imageSource: product?.image || fallbackImage(product) });
    }
  },
  methods: {
    onImageError() {
      const fallback = fallbackImage(this.data.product as Product);
      if (this.data.imageSource !== fallback) this.setData({ imageSource: fallback });
    },
    onTap() { this.triggerEvent('tapproduct', { id: (this.data.product as Product).id }); },
    onFavorite() { this.triggerEvent('favorite', { id: (this.data.product as Product).id }); },
    add() {
      const product = this.data.product as Product;
      if (!product.stock) return;
      addToCart(product.id);
    }
  }
});
