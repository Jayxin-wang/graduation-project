-- 商品级产地溯源：只增加一个可空列；旧商品继续保持 NULL，不伪造历史生产资料。
-- 与 shop_products 主记录同生命周期、同审核状态，不建立批次表。
USE he_feng_ji;
SET @trace_sql = IF((SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'shop_products' AND column_name = 'provenance') = 0,
    'ALTER TABLE shop_products ADD COLUMN provenance TEXT NULL', 'SELECT 1');
PREPARE trace_stmt FROM @trace_sql;
EXECUTE trace_stmt;
DEALLOCATE PREPARE trace_stmt;
