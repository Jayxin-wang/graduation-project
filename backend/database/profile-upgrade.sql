-- 个人资料增量升级：在已有 he_feng_ji 数据库中执行，不删除现有用户或修改密码。
-- 需要拥有 ALTER 权限的数据库账号（例如 MySQL root）。重复执行会跳过已存在的字段。
USE he_feng_ji;

SET @hfj_profile_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'gender') = 0,
  'ALTER TABLE users ADD COLUMN gender VARCHAR(10) NOT NULL DEFAULT ''secret''', 'SELECT 1');
PREPARE hfj_profile_stmt FROM @hfj_profile_ddl;
EXECUTE hfj_profile_stmt;
DEALLOCATE PREPARE hfj_profile_stmt;

SET @hfj_profile_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'birthday') = 0,
  'ALTER TABLE users ADD COLUMN birthday DATE NULL', 'SELECT 1');
PREPARE hfj_profile_stmt FROM @hfj_profile_ddl;
EXECUTE hfj_profile_stmt;
DEALLOCATE PREPARE hfj_profile_stmt;

SET @hfj_profile_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'region') = 0,
  'ALTER TABLE users ADD COLUMN region VARCHAR(50) NOT NULL DEFAULT ''''', 'SELECT 1');
PREPARE hfj_profile_stmt FROM @hfj_profile_ddl;
EXECUTE hfj_profile_stmt;
DEALLOCATE PREPARE hfj_profile_stmt;

SET @hfj_profile_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'signature') = 0,
  'ALTER TABLE users ADD COLUMN signature VARCHAR(80) NOT NULL DEFAULT ''''', 'SELECT 1');
PREPARE hfj_profile_stmt FROM @hfj_profile_ddl;
EXECUTE hfj_profile_stmt;
DEALLOCATE PREPARE hfj_profile_stmt;

SET @hfj_profile_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'users' AND column_name = 'profile_updated_at') = 0,
  'ALTER TABLE users ADD COLUMN profile_updated_at TIMESTAMP(6) NULL', 'SELECT 1');
PREPARE hfj_profile_stmt FROM @hfj_profile_ddl;
EXECUTE hfj_profile_stmt;
DEALLOCATE PREPARE hfj_profile_stmt;
