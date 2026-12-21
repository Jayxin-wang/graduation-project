USE he_feng_ji;

-- 同一小程序内，微信与商城账号一一对应。仅保存微信标识摘要。
CREATE TABLE IF NOT EXISTS mini_wechat_bindings (
  app_id VARCHAR(64) NOT NULL,
  openid_hash CHAR(64) NOT NULL,
  user_id BIGINT NOT NULL,
  PRIMARY KEY (app_id, openid_hash),
  CONSTRAINT uk_mini_wechat_user UNIQUE (app_id, user_id),
  CONSTRAINT fk_mini_wechat_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
