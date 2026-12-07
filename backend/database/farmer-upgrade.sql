-- 农户管理增量升级：保留现有账号、商品和购物袋数据，只补齐字段与新业务表。
USE he_feng_ji;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'role') = 0, 'ALTER TABLE users ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT ''USER''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'farmer_status') = 0, 'ALTER TABLE users ADD COLUMN farmer_status VARCHAR(20) NOT NULL DEFAULT ''NONE''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'farmer_name') = 0, 'ALTER TABLE users ADD COLUMN farmer_name VARCHAR(80) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'farmer_contact') = 0, 'ALTER TABLE users ADD COLUMN farmer_contact VARCHAR(20) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'farmer_intro') = 0, 'ALTER TABLE users ADD COLUMN farmer_intro VARCHAR(300) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'owner_id') = 0, 'ALTER TABLE shop_products ADD COLUMN owner_id BIGINT NULL', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'stock') = 0, 'ALTER TABLE shop_products ADD COLUMN stock INT NOT NULL DEFAULT 9999', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'approval_status') = 0, 'ALTER TABLE shop_products ADD COLUMN approval_status VARCHAR(20) NOT NULL DEFAULT ''APPROVED''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
-- 商品审核意见用于保存管理员必填的驳回原因。
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'review_note') = 0, 'ALTER TABLE shop_products ADD COLUMN review_note VARCHAR(300) NOT NULL DEFAULT ''''', 'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

UPDATE shop_products SET stock = 9999 WHERE stock IS NULL OR stock < 0;
UPDATE shop_products SET approval_status = 'APPROVED' WHERE approval_status IS NULL OR approval_status = '';

CREATE TABLE IF NOT EXISTS farmer_applications (
  id BIGINT NOT NULL AUTO_INCREMENT, user_id BIGINT NOT NULL, farmer_name VARCHAR(80) NOT NULL,
  contact_phone VARCHAR(20) NOT NULL, applicant_name VARCHAR(80) NOT NULL, village_town VARCHAR(120) NOT NULL,
  base_name VARCHAR(120) NOT NULL, base_address VARCHAR(200) NOT NULL, product_types VARCHAR(200) NOT NULL,
  intro VARCHAR(300) NOT NULL, base_intro VARCHAR(500) NOT NULL DEFAULT '', identity_image VARCHAR(1000) NOT NULL DEFAULT '', base_image VARCHAR(1000) NOT NULL DEFAULT '',
  identity_images TEXT NOT NULL, base_images TEXT NOT NULL, operation_images TEXT NOT NULL,
  application_note VARCHAR(500) NOT NULL DEFAULT '', status VARCHAR(20) NOT NULL,
  review_note VARCHAR(300) NOT NULL DEFAULT '', created_at TIMESTAMP(6) NOT NULL,
  reviewed_at TIMESTAMP(6) NULL, reviewed_by BIGINT NULL, PRIMARY KEY (id),
  INDEX idx_farmer_application_user (user_id), INDEX idx_farmer_application_status (status),
  CONSTRAINT fk_farmer_application_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Existing farmer_applications tables receive the new columns below without losing history.
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'applicant_name') = 0, 'ALTER TABLE farmer_applications ADD COLUMN applicant_name VARCHAR(80) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'village_town') = 0, 'ALTER TABLE farmer_applications ADD COLUMN village_town VARCHAR(120) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'base_name') = 0, 'ALTER TABLE farmer_applications ADD COLUMN base_name VARCHAR(120) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'base_address') = 0, 'ALTER TABLE farmer_applications ADD COLUMN base_address VARCHAR(200) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'product_types') = 0, 'ALTER TABLE farmer_applications ADD COLUMN product_types VARCHAR(200) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'base_intro') = 0, 'ALTER TABLE farmer_applications ADD COLUMN base_intro VARCHAR(500) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'identity_image') = 0, 'ALTER TABLE farmer_applications ADD COLUMN identity_image VARCHAR(1000) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'base_image') = 0, 'ALTER TABLE farmer_applications ADD COLUMN base_image VARCHAR(1000) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'identity_images') = 0, 'ALTER TABLE farmer_applications ADD COLUMN identity_images TEXT NULL', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'base_images') = 0, 'ALTER TABLE farmer_applications ADD COLUMN base_images TEXT NULL', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'operation_images') = 0, 'ALTER TABLE farmer_applications ADD COLUMN operation_images TEXT NULL', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
UPDATE farmer_applications SET identity_images = COALESCE(identity_images, identity_image, ''), base_images = COALESCE(base_images, base_image, ''), operation_images = COALESCE(operation_images, '') ;
ALTER TABLE farmer_applications MODIFY COLUMN identity_images TEXT NOT NULL, MODIFY COLUMN base_images TEXT NOT NULL, MODIFY COLUMN operation_images TEXT NOT NULL;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'farmer_applications' AND column_name = 'application_note') = 0, 'ALTER TABLE farmer_applications ADD COLUMN application_note VARCHAR(500) NOT NULL DEFAULT ''''', 'SELECT 1'); PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
ALTER TABLE farmer_applications MODIFY COLUMN intro VARCHAR(300) NOT NULL;
UPDATE farmer_applications SET applicant_name = farmer_name WHERE applicant_name = '';
UPDATE farmer_applications SET base_name = farmer_name WHERE base_name = '';
UPDATE farmer_applications SET base_intro = intro WHERE base_intro = '' AND intro <> '';

-- 农户可编辑资料与入驻审核记录分开保存；旧农户首次读取时由已通过的申请自动带入。
CREATE TABLE IF NOT EXISTS farmer_profiles (
  user_id BIGINT NOT NULL,
  applicant_name VARCHAR(80) NOT NULL,
  contact_phone VARCHAR(20) NOT NULL,
  village_town VARCHAR(120) NOT NULL,
  base_name VARCHAR(120) NOT NULL,
  base_address VARCHAR(200) NOT NULL,
  product_types VARCHAR(200) NOT NULL,
  base_intro VARCHAR(500) NOT NULL,
  application_note VARCHAR(500) NOT NULL DEFAULT '',
  base_images TEXT NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_farmer_profile_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS shop_orders (
  id BIGINT NOT NULL AUTO_INCREMENT, buyer_id BIGINT NOT NULL, total_amount DECIMAL(12,2) NOT NULL,
  status VARCHAR(20) NOT NULL, recipient VARCHAR(30) NOT NULL, phone VARCHAR(11) NOT NULL,
  address VARCHAR(200) NOT NULL, created_at TIMESTAMP(6) NOT NULL, updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id), INDEX idx_shop_order_buyer (buyer_id),
  CONSTRAINT fk_shop_order_buyer FOREIGN KEY (buyer_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS shop_order_items (
  id BIGINT NOT NULL AUTO_INCREMENT, order_id BIGINT NOT NULL, product_id VARCHAR(48) NOT NULL,
  farmer_id BIGINT NULL, product_name VARCHAR(80) NOT NULL, price DECIMAL(10,2) NOT NULL,
  quantity INT NOT NULL, item_status VARCHAR(20) NOT NULL, tracking_number VARCHAR(50) NOT NULL DEFAULT '',
  buyer_id BIGINT NOT NULL, buyer_nickname VARCHAR(40) NOT NULL, buyer_phone VARCHAR(11) NOT NULL,
  recipient VARCHAR(30) NOT NULL, address VARCHAR(200) NOT NULL, created_at TIMESTAMP(6) NOT NULL,
  shipped_at TIMESTAMP(6) NULL, PRIMARY KEY (id), INDEX idx_order_item_farmer (farmer_id), INDEX idx_order_item_order (order_id),
  CONSTRAINT fk_order_item_order FOREIGN KEY (order_id) REFERENCES shop_orders(id) ON DELETE CASCADE,
  CONSTRAINT fk_order_item_farmer FOREIGN KEY (farmer_id) REFERENCES users(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 管理员售后介入审计：只记录订单、管理员、原因、时间和状态，不重复保存收货电话地址。
CREATE TABLE IF NOT EXISTS order_interventions (
  id BIGINT NOT NULL AUTO_INCREMENT, order_id BIGINT NOT NULL, admin_id BIGINT NOT NULL,
  admin_name VARCHAR(80) NOT NULL, reason VARCHAR(500) NOT NULL, status VARCHAR(20) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (id), UNIQUE KEY uk_order_intervention_order (order_id),
  INDEX idx_order_intervention_admin (admin_id), CONSTRAINT fk_order_intervention_order FOREIGN KEY (order_id) REFERENCES shop_orders(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS product_comments (
  id BIGINT NOT NULL AUTO_INCREMENT, product_id VARCHAR(48) NOT NULL, farmer_id BIGINT NOT NULL,
  buyer_id BIGINT NOT NULL, product_name VARCHAR(80) NOT NULL, buyer_nickname VARCHAR(40) NOT NULL,
  content VARCHAR(500) NOT NULL, reply VARCHAR(500) NOT NULL DEFAULT '', created_at TIMESTAMP(6) NOT NULL,
  replied_at TIMESTAMP(6) NULL, PRIMARY KEY (id), INDEX idx_comments_farmer (farmer_id), INDEX idx_comments_product (product_id),
  CONSTRAINT fk_comment_farmer FOREIGN KEY (farmer_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_comment_buyer FOREIGN KEY (buyer_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 商品多图升级：保留已有单图为封面，已有图片数组不覆盖；重复执行不会丢失商品。
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'images') = 0, 'ALTER TABLE shop_products ADD COLUMN images TEXT NULL', 'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
UPDATE shop_products SET images = CASE WHEN owner_id IS NULL THEN '' ELSE image END WHERE images IS NULL;
ALTER TABLE shop_products MODIFY COLUMN images TEXT NOT NULL;
