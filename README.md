# 禾风集：Web 商城、微信小程序与共享后端

Web 端为 Vue 3 + Vite + Vue Router + Element Plus + axios，微信小程序使用原生 TypeScript、WXML 和 WXSS。两端共用 Java 17 + Spring Boot + Spring Security + JPA 后端与 MySQL 8.4 数据库。小程序支持普通用户和农户，管理员使用 Web 后台。

目录已按前端、后端、脚本与资料整理。商城现在位于 **frontend/src/views/Mall.vue**，全局样式位于 **frontend/src/styles/mall.css**。

## 学习与论文资料

- [微信小程序：导入、运行及跨端交易验收](miniprogram/README.md)
- [第二阶段全功能测试与异常排查](docs/第二阶段全功能测试与异常排查.md)
- [完整说明：禾风集项目结构与代码说明.txt](docs/禾风集项目结构与代码说明.txt)：目录分类、重要文件、逐文件说明、业务流程、接口、数据库、运行方法、修改入口与论文边界。
- [文件用途速查表.csv](docs/文件用途速查表.csv)：可用 Excel 或 VS Code 查看，按文件快速查用途。
- [管理员后台使用说明](docs/管理员后台使用说明.txt)：共享登录入口、首次数据库升级、四个管理栏目和新增文件说明。
- 主要前端代码、Java 认证类、SQL、配置和启动脚本已补充中文注释。

## 目录导航

```text
temp/
├─ frontend/          前端工程
│  ├─ src/
│  │  ├─ views/       商城、个人中心与后台整页
│  │  ├─ components/ 菜单、收藏、购物袋、编辑资料等组件
│  │  ├─ api/        axios 用户及管理接口请求
│  │  ├─ router/     路由与登录访问检查
│  │  ├─ stores/     用户/管理员身份、目录、收藏、购物袋共享状态
│  │  ├─ data/       商品演示数据、省市数据和许可
│  │  ├─ utils/      头像处理与年龄计算
│  │  ├─ styles/     全局与商城样式
│  │  ├─ assets/     预留本地图片与字体
│  │  ├─ App.vue     根组件
│  │  └─ main.js     Vue 启动入口
│  ├─ index.html     HTML 外壳
│  ├─ vite.config.js 开发代理与构建配置
│  └─ package*.json  前端依赖、命令和锁文件
├─ backend/           后端工程：Java 源码、配置、SQL 与测试
├─ miniprogram/       原生微信小程序、静态资源和测试
├─ shared/            两端共用的商品溯源配置
├─ scripts/           前后端启动、数据库初始化
├─ docs/              学习与论文参考资料
├─ .vscode/           工作区设置
├─ .backups/          本地历史备份（不入库）
├─ package*.json      根目录快捷命令和锁文件
└─ README.md          本说明
```

Git 保存源码、依赖锁文件、建表与升级脚本，不包含真实数据库、`backend/data/` 上传文件、`backend/config/application-local.properties` 私有配置或微信开发者工具的个人设置。迁移已有业务数据时，请单独备份和恢复数据库与上传目录，不能只克隆仓库。

根 package.json 只转发命令；Vue 等依赖声明在 frontend/package.json，两个文件都要保留。后端沿用 Maven 标准目录，后端按 auth（普通认证）、admin（管理认证与接口）、catalog（商品与首页内容）业务包组织，在包内分别承担控制、业务、仓储和安全职责。

## 日常启动

在 VS Code 打开 D:\Develop\temp\毕业设计。以下命令从项目根目录运行。

如果 MySQL84 服务停止，可先执行以下命令，并在 Windows 管理员授权窗口选择“是”：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Start-MySQL.ps1
```

先在一个终端启动后端：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Start-Backend.ps1
```

先确认 Windows 服务 MySQL84 已启动（Win+R 输入 services.msc 后启动 MySQL84）。启动脚本会检查基础业务表以及收藏、购物袋表；首次缺少配置或升级缺表时会引导输入 MySQL root 密码建库补表。输入时不显示字符，密码不需要发到聊天中。
脚本创建 he_feng_ji 以及 users、login_sessions、admin_accounts、admin_sessions、shop_products、user_favorites、user_cart_items、site_content、user_addresses 等表和专用应用账号 hefengji_app；不保存 root 密码，应用密码保存在被 Git 忽略的 backend/config/application-local.properties。
看到 Started HeFengJiApplication 表示后端启动完成，保留终端。

再新建终端启动前端：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Start-Frontend.ps1
```

浏览器打开 http://127.0.0.1:5173 。需要停止时在对应终端按 Ctrl+C；MySQL84 是独立的 Windows 后台服务。

已安装依赖时，前端也可以直接用根目录快捷命令：

```powershell
npm run dev
```

新机器恢复前端依赖：

```powershell
npm run setup
```

它实际执行 npm --prefix frontend ci，使用 frontend/package-lock.json。只在根目录 npm install 不会安装 Vue 依赖。

## 构建和测试

在根目录构建前端：

```powershell
npm run build
```

产物在 frontend/dist；npm run preview 可用于预览。正式部署仍需配置 HTTPS 和同源 /api 转发。

在 backend 中运行认证测试：

```powershell
cd backend
.\mvnw.cmd -B -ntp test
```

需要当前终端能读取 JAVA_HOME。默认测试使用独立内存 H2，不修改本机 MySQL 数据。报告在 backend/target/surefire-reports。

如需单独初始化数据库，在根目录运行：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Initialize-Database.ps1
```

## 最常改的文件

| 目标 | 文件 |
| --- | --- |
| 首页结构、分类、搜索、登录弹窗 | frontend/src/views/Mall.vue |
| 品牌色、布局、商品卡片、登录样式 | frontend/src/styles/mall.css |
| 个人中心栏目和资料标签 | frontend/src/views/UserCenter.vue |
| 收货地址卡片与编辑弹窗 | frontend/src/components/AccountAddresses.vue、api/addresses.js |
| 收藏和购物袋显示 | frontend/src/components/AccountFavorites.vue、AccountBag.vue |
| 商品内容、价格、上下架 | 启动后在管理后台“商品管理”中修改，数据保存在 MySQL |
| 管理后台页面与样式 | frontend/src/views/Admin.vue、styles/admin.css |
| 商城共享商品与首页文案 | frontend/src/stores/catalog.js |
| 收藏、数量、勾选、小计 | frontend/src/stores/favorites.js、cart.js |
| 编辑资料、头像、省市 | frontend/src/components/ProfileEditor.vue、RegionPicker.vue |
| 认证接口请求与共享身份 | frontend/src/api/auth.js、stores/session.js、stores/admin.js、stores/identitySync.js |
| 后端认证接口与业务规则 | backend/src/main/java/com/hefengji/auth/AuthController.java、AuthService.java |
| 登录时效、Cookie、安全规则 | 同一 auth 包下的 SessionService.java、SecurityConfig.java |
| 数据库结构 | backend/database/schema.sql |

## 已实现功能与数据边界

- 真实后端认证：注册、账密登录、开发验证码登录、找回密码、查询身份和退出；密码保存 BCrypt 摘要。
- 登录使用随机 Cookie 凭证，数据库只存凭证摘要；普通有效期 30 分钟，记住我 7 天。不是 JWT。
- POST、PUT、PATCH、DELETE 写操作先获取 CSRF 令牌；账号与验证码还有开发单实例限流规则。
- 游客可浏览商品、搜索分类；收藏和购物袋入口会引导登录。退出时隐藏会员数据，不删除服务器数据。
- 收藏与购物袋在商城和个人中心同步，已按 `user_id` 写入 MySQL；数量、勾选状态和账号切换都会从服务器恢复。
- 个人中心默认收藏，同一内容卡片切换购物袋、订单、地址。头像点击仅预览，铅笔打开资料编辑。
- 个人资料已接入 PUT /api/auth/profile：昵称、性别、生日、地区、签名写入 MySQL users，头像保存到 backend/data/avatars 并在表中记录地址；年龄按生日计算。已有数据库需先执行个人资料增量升级。
- 管理员共用商城登录弹窗，可管理商品与首页文案，并查看用户列表；管理员身份及会话保存在独立数据表，普通账号无法访问管理接口。同一浏览器的普通用户与管理员身份互斥，多个标签页会同步最新登录、切换和退出状态。
- 商品和首页文案保存至 MySQL；首次初始化导入16件原有商品，断开后端时商城显示带提示的演示/已加载内容。
- 收货地址支持按账号新增、编辑、删除、设默认，保存至 MySQL user_addresses；已有数据库需先运行 Upgrade-AddressDatabase.ps1 建表。
- 订单、支付、发货、评价、售后、留言保存和账号注销尚未实现。
- 开发验证码在页面显示，不发送短信，不证明手机号所有权；非 dev 模式未接短信时会提示未配置。

## 接口与运行环境

前端 5173，后端 8080，MySQL 3306。frontend/vite.config.js 仅在开发时转发 /api 到后端。

| 方法 | 地址 | 用途 |
| --- | --- | --- |
| GET | /api/health | 基础连通检查 |
| GET | /api/auth/csrf | 取得 CSRF 令牌 |
| POST | /api/auth/codes | 开发验证码 |
| POST | /api/auth/register | 注册后自动登录 |
| POST | /api/auth/login | 密码或验证码登录 |
| GET | /api/auth/me | 已登录公开资料，包含个人资料字段 |
| PUT | /api/auth/profile | 校验当前账号后保存个人资料，需 CSRF |
| GET / POST | /api/addresses | 查询本人地址 / 新增地址 |
| PUT / DELETE | /api/addresses/{id} | 编辑 / 删除本人地址 |
| PATCH | /api/addresses/{id}/default | 设为默认地址 |
| GET | /api/avatars/{filename} | 读取后端保存的头像图片 |
| GET / PUT | /api/shopping/favorites | 查询 / 替换当前用户收藏 |
| GET / PUT | /api/shopping/cart | 查询 / 替换当前用户购物袋、数量和勾选状态 |
| POST | /api/auth/reset-password | 重置密码，撤销该账号全部旧登录 |
| POST | /api/auth/logout | 撤销当前登录 |
| GET | /api/catalog | 公开已上架商品与首页文案 |
| POST | /api/admin/login | 管理员账号密码登录 |
| GET / POST / PUT / PATCH / DELETE | /api/admin/... | 概览、商品、用户、页面设置，详见管理员说明 |

验证码用途是 REGISTER、LOGIN、RESET_PASSWORD，不能混用；5 分钟有效、60 秒发送间隔、成功一次即作废，输错五次后失效。普通用户注册/重置密码为 8～64 位，UTF-8 还需不超过 72 字节。管理员初始账号通过本机私密配置首次创建，不提供公开注册入口。

## 本次整理验证

- 根目录转发前端构建通过。
- 后端集成测试 53 项通过（包含收藏和购物袋账号隔离、数量与勾选状态测试），默认 H2 环境，零失败。
- 登录/注册/找回密码、协议弹窗、个人中心、收藏购物袋与游客限制模拟 DOM 回归通过。
- 模拟交互使用构建产物和模拟认证接口，不等同真实浏览器截图或真实短信/支付测试。

整理前快照保存在 .backups/before-project-classification-20261102-000257，现有备份、私有数据库配置与 MySQL 数据保留。

## 管理后台入口

打开商城右上角登录弹窗，在“账密登录”输入账号 wjx4532 和本次设置的初始密码，勾选协议后登录，自动进入 #/admin。无需选择用户身份；手机号账号登录后进入商城。管理员信息已存入本机 MySQL 的 admin_accounts 表，密码只保存 BCrypt 摘要；私密初始化配置与现有用户名保持一致。更多步骤见 docs/管理员后台使用说明.txt。

## 个人资料数据库升级

本机已于 2026 年 11 月 2 日完成 users 字段升级、后端重启及真实 MySQL 浏览器验证。刷新商城即可使用个人资料保存。其他旧数据库首次接入时需要一次 MySQL root 授权；以下命令也可用于检查并重启本机后端：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-ProfileDatabase.ps1 -RestartBackend
```

仅缺字段时在本机安全输入密码，不保存到项目；字段齐全时跳过密码输入。脚本兼容 Java 启动参数文件中的转义路径，确认项目归属后重启后端。旧浏览器资料会在下次登录时按账号导入一次；数据库已有新资料时不会被旧缓存覆盖。详见 docs/个人资料数据库接入说明.txt。

## 收货地址数据库升级

本机 user_addresses 表已就绪，地址服务已启用；省市区已合并为一个三级联动选择框，并通过真实 MySQL 浏览器验证。其他旧数据库首次接入时，因应用账号没有 CREATE 权限，在本机终端执行一次：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-AddressDatabase.ps1 -RestartBackend
```

按提示在本机输入 MySQL root 密码，脚本只补缺表并重启本项目后端；之后 Ctrl+F5 刷新。第一条地址自动默认，每个账号最多 20 条。代码、39 项测试和独立 H2 浏览器验证已通过；本机另已通过真实 MySQL 浏览器验证。已有地址可直接编辑，本次界面合并不需要重新升级数据库。详见 docs/收货地址系统说明.txt。

## 设置与账号安全

商城主页右上角、普通用户头像菜单、个人中心均可进入设置。包含个人资料编辑、手机号修改、密码修改、邮箱绑定、注销账号和退出登录。

账号安全增加了 users.email 和唯一索引。现有数据库需在本机终端执行一次升级，并按提示输入 MySQL root 密码：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-AccountSecurityDatabase.ps1 -RestartBackend
```

完成后 Ctrl+F5 刷新。修改手机号或密码后所有设备需要重新登录。短信与邮箱验证码当前均为明确标注的本地演示，尚未接入真实发送服务。文件用途、接口安全与数据库操作详见 docs/设置与账号安全说明.txt。

## 收藏和购物袋数据库升级

收藏与购物袋已经接入按账号隔离的 MySQL 表。本机当前检查结果为 `NEEDS_UPGRADE`，说明两张表还没有创建；首次执行需要在本机输入 MySQL root 密码，密码不会显示，也不需要发到聊天中：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\Upgrade-ShoppingDatabase.ps1 -RestartBackend
```

脚本只创建 `user_favorites` 和 `user_cart_items`，不删除旧账号、商品、地址或登录记录。升级完成后刷新网页：账号 A 的收藏、购物袋数量和勾选状态不会出现在账号 B 中；普通退出后重新登录会恢复原数据，注销账号会由后端事务清理这两张表中的对应记录。
