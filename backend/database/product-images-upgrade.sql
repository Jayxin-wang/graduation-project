-- 商品多图升级：保留已有单图为封面，已有图片数组不覆盖；重复执行不会丢失商品。
USE he_feng_ji;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'images') = 0, 'ALTER TABLE shop_products ADD COLUMN images TEXT NULL', 'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
UPDATE shop_products SET images = CASE WHEN owner_id IS NULL THEN '' ELSE image END WHERE images IS NULL;
ALTER TABLE shop_products MODIFY COLUMN images TEXT NOT NULL;
