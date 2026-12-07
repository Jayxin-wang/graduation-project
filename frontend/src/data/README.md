# 省市选择数据

中国大陆省市数据来自 modood/Administrative-divisions-of-China 的 dist/pc.json（WTFPL 许可，见同目录 REGIONS-LICENSE.txt）。
上游仓库：https://github.com/modood/Administrative-divisions-of-China
本项目在 2026-11-01 获取数据后作以下展示调整：

- 直辖市不展开区县，第二级直接选择同名城市。
- 香港、澳门使用同名特别行政区，不细分区县。
- 台湾省补充 9 个市名选项，不展开县、区。
- 其他省级地区沿用上游第二级列表（包括自治州、地区和省直辖地区）。

china-regions.json 用于个人资料的两级选择，也作为收货地址三级选择器的省市名称补充。

收货地址的区县数据见 china-address-regions.json，来源为同一上游仓库的 dist/pca-code.json，使用同一份 WTFPL 许可。
本地数据固定在提交 dc3a1d7acd85ca1b0979543e9259604142c52e8e（上游提交日期 2023-09-13T01:31:33Z），不是实时行政区划查询。
本项目保留名称，移除代码，并将北京、天津、上海、重庆的市级名称统一为同名直辖市，合并其区县选项。
AddressRegionPicker.vue 将省、市、区县放进同一个浮层中选择，区县未收录时可以手动填写，旧版地址名称也会保留。
港澳台及其他缺少区县选项的地区保留原有省市选项，通过手动填写区县完成选择。以上数据用于填写辅助，不用于配送范围校验。
