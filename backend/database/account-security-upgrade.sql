-- 账号安全增量升级：只新增邮箱字段与唯一索引，不删除数据，不修改已有密码。
USE he_feng_ji;
SET @hfj_security_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'email') = 0,
  'ALTER TABLE users ADD COLUMN email VARCHAR(254) NULL', 'SELECT 1');
PREPARE hfj_security_stmt FROM @hfj_security_ddl;
EXECUTE hfj_security_stmt;
DEALLOCATE PREPARE hfj_security_stmt;
SET @hfj_security_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.statistics
   WHERE table_schema = DATABASE() AND table_name = 'users' AND index_name = 'uk_users_email') = 0,
  'ALTER TABLE users ADD CONSTRAINT uk_users_email UNIQUE (email)', 'SELECT 1');
PREPARE hfj_security_stmt FROM @hfj_security_ddl;
EXECUTE hfj_security_stmt;
DEALLOCATE PREPARE hfj_security_stmt;
