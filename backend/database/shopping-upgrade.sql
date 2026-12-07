-- 收藏和购物袋增量升级脚本。
-- 只创建缺少的表，不删除现有账号、地址、商品或其他业务数据。
CREATE TABLE IF NOT EXISTS user_favorites (
  user_id BIGINT NOT NULL,
  product_id VARCHAR(48) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (user_id, product_id),
  INDEX idx_favorites_product (product_id),
  CONSTRAINT fk_favorite_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_favorite_product FOREIGN KEY (product_id) REFERENCES shop_products(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS user_cart_items (
  user_id BIGINT NOT NULL,
  product_id VARCHAR(48) NOT NULL,
  quantity INT NOT NULL,
  selected BIT NOT NULL DEFAULT 1,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (user_id, product_id),
  INDEX idx_cart_product (product_id),
  CONSTRAINT fk_cart_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_cart_product FOREIGN KEY (product_id) REFERENCES shop_products(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
