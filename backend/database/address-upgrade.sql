-- 已有数据库新增收货地址表，需要 CREATE 权限（例如本机 MySQL root）。
USE he_feng_ji;

-- 收货地址独立表：一个普通用户可以保存多条；重复执行不删除现有数据。
CREATE TABLE IF NOT EXISTS user_addresses (
  id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  recipient VARCHAR(30) NOT NULL,
  phone VARCHAR(11) NOT NULL,
  province VARCHAR(40) NOT NULL,
  city VARCHAR(40) NOT NULL,
  district VARCHAR(40) NOT NULL,
  detail_address VARCHAR(160) NOT NULL,
  label VARCHAR(10) NOT NULL DEFAULT '',
  is_default BIT NOT NULL DEFAULT 0,
  created_at TIMESTAMP(6) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  INDEX idx_addresses_user (user_id),
  CONSTRAINT fk_address_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
