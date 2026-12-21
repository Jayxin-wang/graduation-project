# 禾风集微信小程序

原生微信小程序，使用 TypeScript、WXML、WXSS 和 JSON。小程序有普通用户和农户两种身份。管理员继续使用已有的 Web 后台。

## 预览

1. 在微信开发者工具中选择「导入项目」，目录选择仓库里的 `miniprogram`，即本文件所在的目录。
2. `project.config.json` 已开启 TypeScript 编译。若导入时要求选择 AppID，请使用有开发权限的小程序 AppID。
3. 在本机启动 MySQL 和 Spring Boot，点击「编译」。商品详情直接访问 `services/config.ts` 中的 API，无需启动 Vue。断网时保留上次成功读取的目录，不用示例商品替代真实商品。

普通账号密码登录不依赖微信快捷登录。如需启用微信绑定，旧库先检查 `mini_wechat_bindings` 表，缺少时使用 `backend/database/mini-wechat-upgrade.sql`，并仅在后端运行环境设置 `HFJ_WECHAT_APP_ID` 和 `HFJ_WECHAT_APP_SECRET`，不要把密钥写入小程序或提交到 Git。

## 底部导航与小禾苗

底部顺序为「首页、分类、小禾苗、购物车、我的」。普通用户和农户均从「我的 → 我的订单」进入买家订单，点击状态图标可直达相应列表。农户的销售订单仍在农户管理中。

点击中间的「小禾苗」可提问或筛选商品。详情页点「问问小禾苗」会带上当前商品，点商品名旁的 × 结束本次商品咨询。聊天只保留在页面内存中，切换账号或重置对话时清空。游客可查询商城，查询收藏或加购需要登录。

小程序 `POST /api/ai/mini-chat` 与 Web `POST /api/ai/chat` 共享商品检索、模型配置和限流，前者使用小程序 Bearer 会话。未启用模型时仍可查询在售商品，页面会标注「商城检索 · AI 未连接」。如需生成式问答，在 **Spring Boot 启动环境**设置 `DEEPSEEK_ENABLED=true` 和 `DEEPSEEK_API_KEY`，重启后端即可。密钥不应写入小程序、前端文件或版本库。

## 跨端交易验收

Web 和小程序登录同一禾风集账号，连接同一 Spring Boot 和 MySQL。小程序使用独立登录凭证，买家共用 `/api/orders`，不是拷贝网页缓存。无须为小程序再建订单表；旧版保存在本机的演示订单、示例地址不写入数据库。

1. 在网页勾选部分商品，到小程序「购物车」下拉刷新。确认商品、数量、选中状态与默认地址一致，提交订单后仅移除勾选商品。「立即购买」走 `/api/orders/buy-now`，不改变购物车。
2. 查看两端的「我的订单」，核对同一订单号、金额、收货人。在一端模拟付款，另一端刷新查看待发货状态。未发货可取消，已付款的订单会模拟退款并释放农户商品库存。
3. 用对应农户的账号进入农户工作台处理自己的商品；自营部分由 Web 管理后台发货。混合订单可分批发货，买家按明细确认收货和评价，待评价数只统计仍可评价的订单。
4. 网页重新获得焦点可刷新购物车、收藏和已打开的订单列表；小程序重新进入页面或下拉刷新获取最新数据。没有实时推送。若提示数据已变化，刷新核对后再操作。小程序提交超时请先查订单，避免重复下单。

模拟支付和退款不产生真实资金流动，也不调用快递服务；提交订单、预留农户库存、发货、收货和评价会改变共享数据库，请用测试账号和商品验收。

## 商品详情

从首页进入商品，点击缩略图或左右滑动换图，点击主图放大。目录接口 `/catalog` 与 Web 共享商品图集、销量和溯源；实拍图独立于商品图。点击溯源卡片查看生产过程，未填报的商品可在「产地溯源」标签查看已有产地。公开评价由 `/products/{id}/reviews` 提供。下拉可刷新商品和评价。

分类展示配置由 `shared/product-provenance-profiles.json` 生成，更新方法见 `shared/README.md`。

游客可以浏览商品详情。登录后可收藏、添加到购物车或直接结算。普通用户和农户共用购物界面，农户查看自家商品时，详情页会禁用购买操作。

商品详情展示农户已提交的商品溯源；小程序农户编辑页尚不支持填写分类溯源表单。

## 后续修改入口

| 目录或文件 | 用途 |
| --- | --- |
| `app.json` | 页面路由，底部五栏导航 |
| `pages/assistant/`、`services/assistant.ts` | 小禾苗对话、筛选与推荐卡片 |
| `styles/theme.wxss`、`styles/common.wxss` | 颜色、间距、按钮及全局样式 |
| `pages/index/`、`components/product-card/` | 首页单张横幅、分类入口、商品卡片 |
| `pages/product-detail/`、`data/product-provenance.ts` | 商品详情、图集和分类溯源展示 |
| `pages/farmer/` | 工作台、商品管理和编辑、订单、评价、资料 |
| `data/mock-products.ts`、`assets/` | 七款示例商品和本地图像，照片沿用 Web 端 `frontend/src/data/products.js` 与 `frontend/src/views/Mall.vue` 引用的 Unsplash 素材 |
| `stores/session.ts`、`stores/shop.ts` | 会话、商品目录和账号购物数据缓存 |
| `services/orders.ts`、`pages/checkout/`、`pages/orders/` | 共享买家订单、结算、模拟支付、收货、评价 |
| `services/` | 购物交互、登录和请求封装 |

`services/config.ts` 的 `API_BASE_URL` 默认指向开发者工具所在电脑的 `http://127.0.0.1:8080/api`，真机需配置可访问的 HTTPS 服务。

## 本地检查

在仓库根目录运行以下命令。`npm ci` 用于首次安装检查工具。

```powershell
npm --prefix miniprogram ci
npm --prefix miniprogram test
```

检查包括 TypeScript 类型、页面文件和事件绑定、导航资源、搜索筛选、地址选择、购物车、订单流转和身份限制。测试使用内存模拟微信接口，不会读写开发者工具里的数据。真机表现需在微信开发者工具和手机中另行验证。

本机 Web（5173）和后端（8080）同时运行时，可另行执行 `npm --prefix miniprogram run test:live`，只读核对两端公开商品、分类、详情、评价和本地图片。
