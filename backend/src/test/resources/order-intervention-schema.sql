-- 仅测试profile执行，使用独立H2数据库；实际MySQL由增量升级脚本建表。
DROP TABLE IF EXISTS order_interventions;
CREATE TABLE order_interventions (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, order_id BIGINT NOT NULL UNIQUE,
 admin_id BIGINT NOT NULL, admin_name VARCHAR(80) NOT NULL, reason VARCHAR(500) NOT NULL,
 status VARCHAR(20) NOT NULL, created_at TIMESTAMP(6) NOT NULL
);
