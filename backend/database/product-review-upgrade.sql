-- 保存农户商品最近一次驳回原因；重复执行不会删除或覆盖已有商品数据。
USE he_feng_ji;
SET @sql = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'review_note') = 0, 'ALTER TABLE shop_products ADD COLUMN review_note VARCHAR(300) NOT NULL DEFAULT ''''', 'SELECT 1');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
