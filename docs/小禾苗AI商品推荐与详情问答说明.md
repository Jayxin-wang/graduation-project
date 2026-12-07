# 小禾苗 AI 第二版：商品推荐、条件筛选与详情问答

本次对应开发计划第 2、3、6 项，继续使用 Vue3 + Spring Boot + MySQL + DeepSeek。不需要新增数据库表，复用现有商品、收藏、购物袋和收货评价数据。

## 一、真实商品推荐卡片

小禾苗回复下方最多展示 4 张真实商品卡片，包含封面、名称、分类、产地、销售规格、价格、综合评分、评价数量和是否填写产地溯源。

- 点击图片、名称或“查看详情”进入商品详情页。
- “加入购物袋”每次添加 1 件，复用原有购物袋服务，默认勾选。
- 游客会进入原有登录流程；详情页登录后仍可返回当前商品。
- 加入前重新读取目录，检查下架、库存、数量上限及农户自购限制。
- 等待服务器写入完成后才提示成功，网络失败不会假装保存成功。
- 卡片字段来自数据库，模型不能伪造卡片的商品 ID、图片、价格或链接。

## 二、商品筛选

聊天标题下方点击“筛选好物”可打开表单。

| 条件 | 依据 |
| --- | --- |
| 分类 | 现有9个商品分类 |
| 产地 | 商品 origin 字段包含输入的文字 |
| 最低/最高价格 | 单个销售规格的售价，不是每公斤价或多件合计 |
| 产地溯源 | 是否填写商品级 provenance |
| 综合评分 | 真实收货评价的综合评分平均值，无评分不会伪造 |
| 我的收藏 | 服务端当前登录身份对应的 user_favorites |
| 商品关键词 | 商品名称或简介 |
| 排序 | 平台推荐、价格升序/降序、评分优先 |

同时支持常见中文需求，例如：

- 给我推荐50元以内的四川水果。
- 推荐20到50元的水果，价格从高到低。
- 推荐适合煲汤的食材。
- 推荐4星以上的水果。
- 在我的收藏里推荐商品。

表单的明确条件优先。常见追问可沿用上一条用户需求。中文识别采用有限规则，不代表任何中文表达都能精确筛选；复杂需求建议使用表单。每次显示已应用条件、总匹配数和最多4件商品，没有匹配就提示空结果，不会偷偷取消预算或产地限制。

## 三、商品详情问答

详情页增加小禾苗咨询入口。聊天中提供产地溯源、生产方式、保存方法、配送说明、公开评价、同类推荐快捷问题。

1. 前端发送当前商品 ID，后端重新确认其已审核、已上架。
2. 当前商品资料独立读取，不再依赖前24件目录的截断文本。
3. 读取当前商品的公开参数、完整商品级溯源、真实评分与最近3条公开评价。
4. 分类专属溯源字段沿用 shared/product-provenance-profiles.json，并翻译为中文标签。奶制品、禽肉、水产等不会被解释成种植资料。
5. “同类/类似”推荐使用当前商品分类，并排除当前商品；也可以提问当前商品与指定商品的区别。
6. 未提供的保质期、营养指标、糖含量、认证或物流时效必须说明未提供；一般保存建议与商家已填事实须区分。
7. 图片只提供数量和已填说明，本版不识别图片；少量评价不代表所有买家意见。
8. 切换商品、切换账号或离开页面时取消旧请求，避免回复串到别的商品。

## 四、请求处理流程

用户问题 / 当前商品ID / 可选筛选条件
→ DTO校验、CSRF、IP限流
→ AiSearchParser解析常见中文表达并合并表单
→ AiCatalogService参数化查询真实上架商品
→ 按登录身份筛选收藏，读取商品溯源和公开评价
→ DeepSeek根据公开事实组织文字
→ Vue展示文字、筛选标签、真实商品卡片

本版是“规则解析 + 数据库检索 + 模型回答”，未引入向量数据库、模型微调或自动执行工具。模型不能直接访问MySQL，也不能自己编写SQL。

## 五、接口

仍使用 POST /api/ai/chat。旧请求中的 message、history、productId 保持兼容，新增可选 filters。

~~~json
{
  "message": "请按筛选条件推荐商品",
  "history": [],
  "productId": null,
  "filters": {
    "category": "水果",
    "origin": "四川",
    "minPrice": 10,
    "maxPrice": 50,
    "withProvenance": true,
    "favoritesOnly": false,
    "minRating": 4,
    "sort": "priceAsc",
    "keyword": ""
  }
}
~~~

响应新增 recommendations、filters、matchCount、recommendationRequested。configured 表示是否启用并配置云端AI。

未配置密钥时仍能检索真实商品，明确显示“AI文案服务尚未连接”；普通聊天保留原配置提示。云端连接故障显示错误，不伪造AI回答。

## 六、主要代码

| 文件 | 作用 |
| --- | --- |
| frontend/src/components/AiAssistant.vue | 聊天、商品卡片、购物袋和旧请求取消 |
| frontend/src/components/AiProductFilters.vue | 可视化商品筛选条件表单 |
| frontend/src/api/ai.js | 请求、CSRF、Cookie、超时和取消 |
| frontend/src/styles/ai-assistant.css | 聊天窗口、筛选区和卡片样式 |
| frontend/src/views/ProductDetail.vue | 当前商品上下文和快捷提问 |
| frontend/src/views/Mall.vue | 复用原有登录弹窗 |
| backend/src/main/java/com/hefengji/ai/AiDtos.java | 请求校验和卡片响应白名单 |
| backend/src/main/java/com/hefengji/ai/AiSearchParser.java | 常见中文筛选规则 |
| backend/src/main/java/com/hefengji/ai/AiCatalogService.java | 数据库查询、收藏隔离、分类溯源和公开评价 |
| backend/src/main/java/com/hefengji/ai/DeepSeekService.java | 限流、模型调用与响应编排 |
| backend/src/main/java/com/hefengji/ai/AiController.java | 从服务端安全上下文取得当前身份 |

## 七、测试与边界

自动化测试使用独立H2内存数据库和本地模拟AI HTTP服务，不消耗真实API额度，也不改开发MySQL。覆盖组合筛选、价格排序、空结果、SQL特殊字符、下架/未审核商品、分类溯源、同类推荐、真实评分、收藏账号隔离、CSRF与参数校验。

聊天记录仍保存在当前页面内存。订单查询、物流跟踪、自动下单、支付、聊天历史持久化及农户/管理员AI工具未在本轮加入。

API Key仅在后端使用。上下文不包含用户ID、收藏明细、账号手机号、收货地址、密码或订单编号。商品和公开评论由用户填写，填写公开字段时也应避免夹带私人信息。
