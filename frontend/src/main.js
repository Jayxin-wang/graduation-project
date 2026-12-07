/**
 * 前端执行入口：创建 Vue 应用，注册 Element Plus 和 Vue Router，再挂载到 #app。
 * Element Plus 的 CSS 决定表单控件外观；styles/mall.css 决定商城品牌与布局。
 */
import { createApp } from 'vue';
import ElementPlus from 'element-plus';
import 'element-plus/dist/index.css';
import './styles/mall.css';
import './styles/ai-assistant.css';
import App from './App.vue';
import router from './router/index.js';
import { startIdentitySync } from './stores/identitySync.js';

// 注册 Element Plus 和路由：表单继续使用组件库，个人中心通过路由切换整页。
// 登录 Cookie 会在标签页之间共享，但每个标签页的 Vue 状态需要主动同步。
const stopIdentitySync = startIdentitySync(router);
// Vite 热更新时清理旧监听，避免每次改文件都重复发出身份查询。
if (import.meta.hot) import.meta.hot.dispose(stopIdentitySync);
createApp(App).use(ElementPlus).use(router).mount('#app');
