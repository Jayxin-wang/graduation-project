/**
 * 所有认证接口的统一出口。页面只调用 authApi，不直接拼写后端请求。
 * baseURL=/api 配合 frontend/vite.config.js 的代理连接 8080 后端。
 * 此文件路径是 /src/api/auth.js，不会落入 /api 代理路径。
 */
import axios from "axios";

// 浏览器请求同域 /api，由 Vite 转发到 Spring Boot。
// 登录凭证放在 HttpOnly Cookie 中，由浏览器携带，JavaScript 无需读取或保存。
export const http = axios.create({
  baseURL: "/api",
  timeout: 10000,
  withCredentials: true
});

/** 先获取当前 CSRF 令牌，再携带 Cookie 和令牌提交 JSON，适用于所有写操作。 */
async function post(path, body = {}) {
  // 每次修改数据前取当前 CSRF 令牌，兼容登录、退出和多标签页造成的令牌变化。
  return writeRequest("post", path, body);
}

/** 后台 PUT/PATCH/DELETE 与原 POST 共用 CSRF 流程，保留服务器端对所有写请求的验证。 */
export async function writeRequest(method, path, body) {
  const { data: csrf } = await http.get("/auth/csrf");
  const { data } = await http.request({ method, url: path, data: body, headers: { "X-XSRF-TOKEN": csrf.token } });
  return data;
}

// 方法名与 /api/auth 接口一一对应，修改服务地址优先调整上方 http 配置。
export const authApi = {
  async me() {
    try {
      const { data } = await http.get("/auth/me");
      return data.user;
    } catch (error) {
      if (error.response?.status === 401) return null;
      throw error;
    }
  },
  login: (body) => post("/auth/login", body),
  register: (body) => post("/auth/register", body),
  // 资料保存也携带登录 Cookie 和最新 CSRF 令牌，服务端确认当前用户后更新 users。
  async updateProfile(body) {
    try { return await writeRequest("put", "/auth/profile", body); }
    catch (error) {
      if (error.response?.status === 404) {
        throw new Error("个人资料接口尚未启动，请先完成数据库升级并重启后端");
      }
      throw error;
    }
  },
  sendCode: (body) => post("/auth/codes", body),
  resetPassword: (body) => post("/auth/reset-password", body),
  logout: () => post("/auth/logout")
};

/** 把后端业务错误或网络错误转换成用户可读的中文提示。 */
export function authErrorMessage(error) {
  const responseMessage = error.response?.data?.message;
  if (typeof responseMessage === "string") return responseMessage;
  // 表单校验等普通 Error 不代表网络断开；只有 Axios 请求错误才进入连接诊断。
  if (error instanceof Error && !error.isAxiosError) return error.message || "操作失败，请稍后重试";
  if (error.code === "ECONNABORTED") return "请求超时，请稍后重试；如果持续发生，请检查后端运行状态";
  if (!error.response) return "无法连接后端服务，请确认 Spring Boot 已启动且前端代理地址正确";
  if (error.response.status >= 500) return `后端处理请求时发生错误（HTTP ${error.response.status}），请查看 Spring Boot 运行日志；如果日志提示数据库异常，再检查 MySQL`;
  return "操作失败，请稍后重试";
}

