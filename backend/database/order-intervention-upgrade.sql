-- 独立增量升级：仅新增售后介入表，不重建或清空现有业务表。
USE he_feng_ji;
CREATE TABLE IF NOT EXISTS order_interventions (
  id BIGINT NOT NULL AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  admin_id BIGINT NOT NULL,
  admin_name VARCHAR(80) NOT NULL,
  reason VARCHAR(500) NOT NULL,
  status VARCHAR(20) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_intervention_order (order_id),
  INDEX idx_order_intervention_admin (admin_id),
  CONSTRAINT fk_order_intervention_order FOREIGN KEY (order_id) REFERENCES shop_orders(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
