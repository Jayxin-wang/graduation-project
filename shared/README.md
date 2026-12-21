# 前后端共用的分类溯源契约

product-provenance-profiles.json 同时由 Vue 和 Spring Boot 读取。此目录不是生成文件，不要删除。

- version：接口能力版本，当前为 2；发生不兼容的字段变化时需同步升级。
- profiles：各商品分类的表单，categories 对应商品分类名称，id 对应保存的 profileType。
- planting：是否显示和保存第一版的通用种植字段。
- fields：分类专属字段，key 是保存到 details 中的固定键，label 是中文标签。
- type：text、select 或 date；日期使用 yyyy-MM-dd。
- max：文字最大长度；超过 200 字的前端使用多行输入。
- options：下拉选项，value 是保存代码，label 是显示名称。
- required：必选字段，目前用于区分禽蛋/肉、水产来源、茶蜜等子类型。
- when：只有 details.subtype 匹配列表中的代码时才允许该字段。
- dateOrder：日期先后关系，每一对是 [开始日期键, 结束日期键]。
- baseLabel、photoLabel、summaryKey、summaryLabel：用于分类编辑与只读展示。

前端导入 JSON 参与 Vite 构建；backend/pom.xml 把该文件打包到 classpath。
微信小程序只打包项目目录内的文件。修改契约后在仓库根目录运行 `node scripts/sync-miniprogram-provenance.cjs` 更新只读展示配置，`npm --prefix miniprogram test` 会检查一致性。
修改后要重启后端，重新构建或刷新前端。已有数据使用的 key/value 不宜直接重命名。
新增分类或字段时，请同时增加行为测试；不要用字段默认值伪造农户未填写的生产事实。
