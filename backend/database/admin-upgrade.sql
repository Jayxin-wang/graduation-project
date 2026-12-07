-- 已有数据库的增量升级：只创建新表，不修改或清空原用户表。
USE he_feng_ji;

-- 管理员账号与普通用户独立，不允许通过商城注册接口创建管理员。
CREATE TABLE IF NOT EXISTS admin_accounts (
  id BIGINT NOT NULL AUTO_INCREMENT,
  username VARCHAR(32) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  display_name VARCHAR(40) NOT NULL,
  enabled BIT NOT NULL DEFAULT 1,
  created_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id), UNIQUE KEY uk_admin_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS admin_sessions (
  token_hash VARCHAR(64) NOT NULL,
  admin_id BIGINT NOT NULL,
  expires_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (token_hash), INDEX idx_admin_expiry (expires_at), INDEX idx_admin_id (admin_id),
  CONSTRAINT fk_admin_session FOREIGN KEY (admin_id) REFERENCES admin_accounts(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 后台商品管理的数据源；原有商品编号保持不变以兼容浏览器收藏和购物袋。
CREATE TABLE IF NOT EXISTS shop_products (
  id VARCHAR(48) NOT NULL, name VARCHAR(80) NOT NULL, category VARCHAR(20) NOT NULL,
  origin VARCHAR(80) NOT NULL, description VARCHAR(200) NOT NULL,
  price DECIMAL(10,2) NOT NULL, unit VARCHAR(30) NOT NULL, badge VARCHAR(30) NOT NULL,
  image VARCHAR(1000) NOT NULL, featured INT NOT NULL, published BIT NOT NULL,
  created_at TIMESTAMP(6) NOT NULL, updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 首页公告、主标题、副标题；固定一条配置，首次启动导入默认内容。
CREATE TABLE IF NOT EXISTS site_content (
  id INT NOT NULL, announcement VARCHAR(120) NOT NULL,
  hero_title VARCHAR(80) NOT NULL, hero_subtitle VARCHAR(200) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
