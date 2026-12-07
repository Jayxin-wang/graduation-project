# 小禾苗 AI 助手（第一版）

## 当前功能

- 商城首页和商品详情页左下角提供“小禾苗”聊天入口，不会遮住右下角的返回顶部与购物袋按钮。
- 支持文字提问、快捷问题、连续对话和商品详情页上下文。
- 后端使用 DeepSeek Chat Completions API，默认模型名为 `deepseek-flash`。
- 回复只使用已审核且已上架商品的公开资料，包括名称、分类、产地、价格、规格、简介和已填写的产品溯源字段。
- AI 只能解释和推荐，不会下单、支付、修改商品或访问用户账户、购物袋、订单数据。
- 每个 IP 每分钟最多请求 20 次；聊天内容目前只保留在当前页面内，不写入 MySQL。

## 配置 DeepSeek

1. 在 DeepSeek 开放平台创建 API Key。不要把密钥发到聊天、写进前端源码或提交到代码仓库。
2. 在启动 Spring Boot 的同一个 PowerShell 窗口设置环境变量，并重启后端：

```powershell
$env:DEEPSEEK_ENABLED = 'true'
$env:DEEPSEEK_API_KEY = '替换为自己的密钥'
.\scripts\Start-Backend.ps1 -Restart
```

命令从项目根目录运行。也可以根据需要切换模型和服务地址：

```powershell
$env:DEEPSEEK_MODEL = 'deepseek-flash'
$env:DEEPSEEK_BASE_URL = 'https://api.deepseek.com'
```

关闭 AI 时设置 `$env:DEEPSEEK_ENABLED = 'false'` 并重启后端。未配置密钥时，后端照常运行，聊天面板会说明尚未启用。

## 主要代码

- `frontend/src/components/AiAssistant.vue`：聊天面板、消息列表、快捷问题和发送状态。
- `frontend/src/api/ai.js`：通过本项目后端提交消息，并复用 CSRF 校验。
- `frontend/src/styles/ai-assistant.css`：小禾苗入口和对话面板样式。
- `backend/src/main/java/com/hefengji/ai/AiController.java`：公开聊天 API 路由。
- `backend/src/main/java/com/hefengji/ai/DeepSeekService.java`：提示词、限流、DeepSeek 请求及错误处理。
- `backend/src/main/java/com/hefengji/catalog/CatalogService.java`：筛选已上架商品并生成不含账号/订单信息的 AI 上下文。
- `backend/src/main/resources/application.properties`：后端 AI 配置默认值和环境变量映射。

## 注意事项

- 云端模型调用需要后端电脑或服务器可以访问 DeepSeek，API 调用可能产生费用。
- 当前资料检索直接从数据库读取上架商品，商品数量显著增加后应改为按问题筛选相关商品，减少发送给模型的上下文。
- AI 可能产生错误解释；用户仍应以商品详情和商家实际资料为准。
