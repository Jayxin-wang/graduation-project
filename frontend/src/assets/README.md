# 本地静态资源

本地图片、Logo、字体等文件放在这里，并在组件中通过 import 引用。

- favicon.svg：浏览器标签页图标，使用与商城、个人中心页头一致的绿色禾苗。由 frontend/index.html 的 link rel="icon" 引用，Vite 构建时处理资源路径。
- 当前商品图片地址在 ../data/products.js 中，商城横幅使用页面中的远程图片地址。

不要把账号密码、数据库配置或 node_modules 放在这里。
