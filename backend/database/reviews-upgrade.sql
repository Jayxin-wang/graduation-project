-- 禾风集收货评价增量升级：不清空或重建任何表。可重复执行。

USE he_feng_ji;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='order_item_id')=0, 'ALTER TABLE product_comments ADD COLUMN order_item_id BIGINT NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='product_rating')=0, 'ALTER TABLE product_comments ADD COLUMN product_rating DECIMAL(2,1) NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='logistics_rating')=0, 'ALTER TABLE product_comments ADD COLUMN logistics_rating DECIMAL(2,1) NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='service_rating')=0, 'ALTER TABLE product_comments ADD COLUMN service_rating DECIMAL(2,1) NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='overall_rating')=0, 'ALTER TABLE product_comments ADD COLUMN overall_rating DECIMAL(3,2) NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;

SET @ddl = IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='images')=0, 'ALTER TABLE product_comments ADD COLUMN images TEXT NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;

-- 平台自营商品没有 farmer_id；保留原有外键和历史评论。
SET @ddl = IF((SELECT is_nullable FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='product_comments' AND column_name='farmer_id')='NO', 'ALTER TABLE product_comments MODIFY COLUMN farmer_id BIGINT NULL', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;
-- NULL 不受唯一性约束，旧评论可以保留；新评价每个订单商品最多一条。
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='product_comments' AND index_name='uk_review_order_item')=0, 'CREATE UNIQUE INDEX uk_review_order_item ON product_comments(order_item_id)', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='product_comments' AND index_name='idx_review_product_time')=0, 'CREATE INDEX idx_review_product_time ON product_comments(product_id,created_at)', 'SELECT 1');
PREPARE review_stmt FROM @ddl; EXECUTE review_stmt; DEALLOCATE PREPARE review_stmt;
