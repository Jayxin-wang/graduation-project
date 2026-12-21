-- 只由本地初始化脚本执行；重复执行不会删除现有用户。
-- 用户表：保存真实注册账号；与 Account.java 的实体字段对应。
CREATE TABLE IF NOT EXISTS users (
  -- 账号编号：自增主键，是其他表关联用户的依据。
  id BIGINT NOT NULL AUTO_INCREMENT,
  -- 登录手机号：长度 11，通过下方唯一约束保证一个手机号只有一个账号。
  phone VARCHAR(11) NOT NULL,
  -- 验证通过后绑定的邮箱，未绑定时为 NULL。
  email VARCHAR(254) NULL,
  -- 密码的 BCrypt 摘要，不能保存明文密码。
  password_hash VARCHAR(100) NOT NULL,
  -- 用户昵称：注册时生成默认值，个人资料保存接口更新此字段。
  nickname VARCHAR(40) NOT NULL,
  -- 后端头像地址；图片文件保存在 backend/data/avatars，不保存大图到用户表。
  avatar_url VARCHAR(500) NULL,
  -- 可选个人资料；年龄根据 birthday 计算，不单独存储。
  gender VARCHAR(10) NOT NULL DEFAULT 'secret',
  birthday DATE NULL,
  region VARCHAR(50) NOT NULL DEFAULT '',
  signature VARCHAR(80) NOT NULL DEFAULT '',
  -- 首次保存后不为空；旧浏览器资料仅可在该值为空时导入一次。
  profile_updated_at TIMESTAMP(6) NULL,
  -- 用户注册时同意的协议版本，不是当前界面版本号。
  agreement_version VARCHAR(20) NOT NULL,
  -- 账号创建时刻。
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  role VARCHAR(20) NOT NULL DEFAULT 'USER',
  farmer_status VARCHAR(20) NOT NULL DEFAULT 'NONE',
  farmer_name VARCHAR(80) NOT NULL DEFAULT '',
  farmer_contact VARCHAR(20) NOT NULL DEFAULT '',
  farmer_intro VARCHAR(300) NOT NULL DEFAULT '',
  PRIMARY KEY (id),
  CONSTRAINT uk_users_phone UNIQUE (phone),
  CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 已通过入驻申请后的可编辑农户资料；不覆盖 farmer_applications 中的审核历史。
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

-- 登录凭证表：一个用户可以有多条登录记录，对应 LoginSession.java。
CREATE TABLE IF NOT EXISTS login_sessions (
  -- 浏览器随机凭证的 SHA-256 摘要，也是本表主键。
  token_hash VARCHAR(64) NOT NULL,
  -- 外键引用 users.id；不能关联一个不存在的账号。
  user_id BIGINT NOT NULL,
  -- 服务端到期时刻，身份恢复时检查是否晚于现在。
  expires_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (token_hash),
  -- 到期索引供清理使用，用户索引供按账号撤销全部登录使用。
  INDEX idx_sessions_expiry (expires_at),
  INDEX idx_sessions_user (user_id),
  -- 删除账号时级联删除登录记录；账号安全接口会在事务中主动清理关联数据。
  CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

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
  owner_id BIGINT NULL, stock INT NOT NULL DEFAULT 9999, approval_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED',
  review_note VARCHAR(300) NOT NULL DEFAULT '',
  images TEXT NOT NULL,
  provenance TEXT NULL, -- 农户填报的商品级溯源 JSON，旧商品为 NULL
  created_at TIMESTAMP(6) NOT NULL, updated_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 收藏表：用户和商品联合主键，保证同一用户不会重复收藏同一商品。
CREATE TABLE IF NOT EXISTS user_favorites (
  user_id BIGINT NOT NULL,
  product_id VARCHAR(48) NOT NULL,
  created_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (user_id, product_id),
  INDEX idx_favorites_product (product_id),
  CONSTRAINT fk_favorite_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_favorite_product FOREIGN KEY (product_id) REFERENCES shop_products(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 购物袋表：取消勾选只把 selected 设为 0，商品仍然保留；数量范围由后端接口限制为 1 至 999。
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

-- 首页公告、主标题、副标题；固定一条配置，首次启动导入默认内容。
CREATE TABLE IF NOT EXISTS site_content (
  id INT NOT NULL, announcement VARCHAR(120) NOT NULL,
  hero_title VARCHAR(80) NOT NULL, hero_subtitle VARCHAR(200) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL, PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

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

-- 同一小程序内，微信与商城账号一一对应。仅保存微信标识摘要。
CREATE TABLE IF NOT EXISTS mini_wechat_bindings (
  app_id VARCHAR(64) NOT NULL,
  openid_hash CHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  PRIMARY KEY (app_id, openid_hash),
  CONSTRAINT uk_mini_wechat_user UNIQUE (app_id, user_id),
  CONSTRAINT fk_mini_wechat_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
