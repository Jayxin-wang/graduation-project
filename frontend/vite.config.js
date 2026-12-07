/** Vite 开发配置：Vue 编译插件、固定前端端口、转发后端 API；不是生产部署配置。 */
import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig({
  plugins: [vue()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    // 端口占用时报错，避免自动换端口后用户打开旧地址。
    strictPort: true,
    // 前端向 /api 发出的请求由 Vite 转交给 Spring Boot。
    proxy: { '/api': { target: 'http://127.0.0.1:8080', changeOrigin: true } }
  }
});
