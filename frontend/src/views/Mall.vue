<!--
商城首页：负责商品展示、分类搜索、收藏入口、购物袋抽屉和登录相关弹窗。
业务状态来自 stores，商品数据来自 stores/catalog，样式来自 styles/mall.css。
阅读顺序：script setup 中的状态与事件 → template 中对应的 @click / v-model。
登录、商品目录、收藏、购物袋和演示订单连接后端；订单不会产生真实支付和发货。
-->
<script setup>
import { computed, onActivated, onBeforeUnmount, onDeactivated, reactive, ref, watch } from "vue";
import { RouterLink, useRoute, useRouter } from "vue-router";
import AccountMenu from "../components/AccountMenu.vue";
import AccountIcon from "../components/AccountIcon.vue";
import { products, siteContent, catalogError, catalogLoading, loadCatalog } from "../stores/catalog.js";
import { adminApi } from "../api/admin.js";
import { currentAdmin, restoreAdmin, setCurrentAdmin } from "../stores/admin.js";
import { favorites, favoritesError, favoritesLoading, toggleFavorite as updateFavorite } from "../stores/favorites.js";
import { cart, cartNotice, cartError, flushCart, unselected, cartCount, cartEntries, selectedCount, subtotal, addCartItem, isOwnProduct, changeQuantity, removeFromCart, selectCartItem } from "../stores/cart.js";
import { currentUser as user, restoreSession, setCurrentUser } from "../stores/session.js";
import { authApi, authErrorMessage } from "../api/auth.js";
import { announceIdentityChange } from "../stores/identitySync.js";
import { ElMessage } from "element-plus";
import { openCheckout } from "../stores/checkout.js";
import AiAssistant from "../components/AiAssistant.vue";
// 商品、收藏与购物袋共用数据，保证商城和个人中心实时同步。

// 分类名称与后端商品目录匹配；label 用于商城分类快捷导航。
const categories = [
  { name: "全部", label: "全部好物" },
  { name: "蔬菜", label: "新鲜蔬菜" },
  { name: "水果", label: "时令水果" },
  { name: "粮油", label: "粮油杂粮" },
  { name: "菌菇", label: "山野菌菇" },
  { name: "禽蛋鲜肉", label: "禽蛋鲜肉" },
  { name: "川海生鲜", label: "川海生鲜" },
  { name: "乳制鲜品", label: "乳制鲜品" },
  { name: "清野芳集", label: "清野芳集" },
  { name: "礼盒", label: "产地礼盒" },
];
// 协议内容作为弹窗数据维护，登录、注册页面共用同一个 Element Plus 对话框。
const terms = { title: "《禾风集用户协议》", date: "生效日期：2026 年 10 月 30 日", intro: "欢迎您使用禾风集平台服务。在注册、登录、使用禾风集网站 / 小程序（以下简称“本平台”）前，请仔细阅读本《用户协议》。您点击“同意”、注册账号、浏览、下单使用平台服务，即代表您已阅读、理解并同意接受本协议全部条款约束。", sections: [ { title: "一、服务说明", items: ["禾风集是面向农户与消费者的农产品线上商城平台，提供农产品展示、在线选购、订单管理、留言咨询等服务。", "本平台仅为交易信息展示与撮合载体，商品货源、品质、发货售后由入驻农户 / 商家负责。", "本平台为毕业设计项目，不具备经营性资质，平台所有交易仅为演示功能，不产生真实资金流转、真实发货。"] }, { title: "二、用户注册与账号", items: ["用户注册时需要提供手机号、昵称等信息，用户保证所填写信息真实、有效。", "账号仅限本人使用，不得转借、出租、出售账号；因账号保管不当造成的损失由用户自行承担。", "用户可以自行修改账号信息、注销账号；注销后平台会按隐私政策清理对应数据。", "一个手机号仅可注册一个账号。"] }, { title: "三、用户行为规范", intro: "用户使用本平台时，不得进行以下行为：", items: ["发布虚假、侵权、色情、暴力、违法违规的文字、图片；", "恶意刷单、恶意差评、骚扰其他用户；", "攻击平台、爬取数据、篡改页面、干扰系统正常运行；", "侵犯他人肖像权、著作权、商标权等合法权益。若用户违反约定，平台有权限制、封禁账号，删除违规内容。"] }, { title: "四、商品与订单规则（毕设演示）", items: ["平台商品价格、库存仅为演示数据，不代表真实售价与现货。", "用户提交订单仅为前端演示，不构成真实买卖合同，无实际支付、发货、退款流程。", "如为真实商用版本，商家需要对商品质量、售后负责；本项目不处理真实纠纷。"] }, { title: "五、知识产权", items: ["平台页面布局、代码、设计、文案版权归项目开发者所有。", "用户上传的图片、文字，用户保证拥有使用权；平台仅在本平台内展示，不做其他用途。", "未经许可，禁止复制、盗用禾风集平台设计与代码。"] }, { title: "六、免责声明", items: ["本系统为高校毕业设计作品，仅供教学演示，不用于商业运营。", "因网络故障、服务器异常导致页面无法访问、数据丢失，平台不承担赔偿责任。", "用户在平台内产生的留言、交易信息，由发布人自行负责。"] }, { title: "七、协议修改", intro: "我们有权根据需要修改本协议，修改后在平台页面公示，继续使用即视为接受更新后的协议。" }, { title: "八、其他", items: ["本协议受中华人民共和国相关法律约束。", "如对协议有疑问，可通过平台留言联系开发者。"] }, ], };
const privacy = { title: "《禾风集隐私政策》", date: "生效日期：2026 年 10 月 30 日", intro: "本隐私政策说明禾风集如何收集、使用、存储、保护您的个人信息，和《用户协议》一并阅读。本项目为毕业设计演示系统，严格遵循最小必要原则收集信息。", sections: [ { title: "一、适用范围", intro: "本政策适用于禾风集农产品商城平台所有用户。" }, { title: "二、我们收集哪些信息、用来干嘛", items: ["账号注册信息（手机号、昵称）用途：账号登录、身份校验、找回密码、区分用户购物车、订单数据。", "用户头像（可选）用途：个人主页展示，用户可自主不上传。", "订单、购物车数据用途：保存你选择的商品、演示订单流程。", "留言内容用途：展示咨询、反馈信息。", "系统日志（可选）访问时间、设备类型，用于排查系统 bug，不追踪用户额外行为。"], note: "我们不会收集身份证、银行卡、位置、通讯录等敏感信息。" }, { title: "三、信息如何使用", items: ["仅用于实现商城基础功能：登录、购物车、订单、留言；", "不会向第三方出售、出租你的个人信息；", "不会用于广告推送。"] }, { title: "四、信息存储与安全", items: ["用户数据存储在项目演示服务器，采用基础加密方式保存；", "本项目是毕设演示，安全等级仅满足教学展示，不适合正式商用；", "账号注销后，我们会删除该用户对应的个人信息、购物车、订单记录。"] }, { title: "五、用户权利", items: ["查询：你可以查看自己的个人资料；", "修改：可以修改昵称、头像；", "删除：可以申请注销账号，清除个人数据；", "撤回同意：你停止使用平台，即视为撤回授权。"] }, { title: "六、信息共享", intro: "除法律要求外，本平台不会把你的个人信息共享给任何第三方。" }, { title: "七、未成年人", intro: "本平台面向普通用户，如为未成年人，请在监护人同意下使用。" }, { title: "八、政策更新", intro: "隐私政策更新后，会在平台页面展示，继续使用代表同意新版本。" }, { title: "九、联系我们", intro: "如有隐私相关疑问，可通过平台留言反馈。" }, ], };
// ref 保存会变化的界面状态；模板会在其值改变后自动更新。
const activeCategory = ref("全部");
const query = ref("");
const searchInput = ref("");
const sortBy = ref("featured");
const favoritesOnly = ref(false);
const drawerOpen = ref(false);
const authOpen = ref(false);
const authView = ref("login");
const loginMethod = ref("password");
// 所有人共用账密登录表单；账号格式只用于选择后端接口，实际身份和权限由后端验证。
const agreementOpen = ref(false);
const activeDocument = ref(terms);
const floatVisible = ref(false);
const siteHeader = ref(null);
const navStuck = ref(false);
const newsletterEmail = ref("");
// 页面共用后端确认的登录身份，个人中心不再使用登录弹窗。
const router = useRouter();
const route = useRoute();
const loginReturnTo = ref("");
const authBusy = ref(false);
const codeSending = ref(false);
const codeStates = reactive({});
const codeClock = ref(Date.now());
let codeTimer;
// 先初始化表单对象，再声明依赖它的计算状态，便于阅读和维护。
// 登录、注册、找回密码共用表单状态；各手机号/验证码字段彼此独立。
const auth = reactive({ account: "", password: "", phone: "", code: "", registerPhone: "", registerPassword: "", registerCode: "", forgotPhone: "", forgotPassword: "", forgotCode: "", agreed: false, remember: false });
// 根据当前表单确定验证码用途，防止注册验证码被用于找回密码或登录。
const codeContext = computed(() => {
  if (authView.value === "register") return { phone: auth.registerPhone.trim(), purpose: "REGISTER" };
  if (authView.value === "forgot") return { phone: auth.forgotPhone.trim(), purpose: "RESET_PASSWORD" };
  return { phone: auth.phone.trim(), purpose: "LOGIN" };
});
const currentCode = computed(() => codeStates[codeContext.value.purpose + ":" + codeContext.value.phone]);
const codeWait = computed(() => Math.max(0, Math.ceil(((currentCode.value?.retryAt || 0) - codeClock.value) / 1000)));
const codeButtonText = computed(() => codeSending.value ? "正在获取…" : codeWait.value ? codeWait.value + " 秒后重试" : "获取验证码");
// 派生列表：先同时应用分类、关键词和收藏筛选，再按推荐顺序或价格排序。
const visibleProducts = computed(() => { const key = query.value.trim().toLocaleLowerCase("zh-CN"); const list = products.filter((p) => (activeCategory.value === "全部" || p.category === activeCategory.value) && (!key || [p.name, p.category, p.origin, p.description].some((v) => v.toLocaleLowerCase("zh-CN").includes(key))) && (!favoritesOnly.value || favorites.value.has(p.id))); return [...list].sort((a, b) => (sortBy.value === "price-asc" ? a.price - b.price : sortBy.value === "price-desc" ? b.price - a.price : a.featured - b.featured)); });
const hasActiveFilter = computed(() => activeCategory.value !== "全部" || Boolean(query.value) || favoritesOnly.value);
const resultSummary = computed(() => `找到 ${visibleProducts.value.length} 件好物`);
const shippingMessage = computed(() => selectedCount.value ? "演示订单免运费，结算前可填写收货信息" : "请先勾选要结算的商品");
function message(text, type = "success") { ElMessage({ message: text, type, duration: 2100 }); }
/** 将输入框文字提交为搜索条件，匹配商品名称、分类、产地和描述。 */
function submitSearch() { query.value = searchInput.value; document.querySelector("#products")?.scrollIntoView({ behavior: "smooth", block: "start" }); }
function clearFilters() { activeCategory.value = "全部"; query.value = ""; searchInput.value = ""; favoritesOnly.value = false; }
// 收藏、购物袋共用登录检查；未登录时保留当前位置，打开原有登录 / 注册弹窗。
/** 游客操作的统一入口：已登录放行，否则打开弹窗且不修改业务数据。 */
function requireLogin(feature) {
  if (user.value) return true;
  openAuth();
  message("请先登录或注册后再" + feature, "warning");
  return false;
}
function toggleFavorite(id) {
  if (!requireLogin("收藏商品")) return;
  if (favoritesLoading.value) return message("收藏正在同步，请稍后重试", "warning");
  updateFavorite(id);
}
watch(favoritesError, error => { if (error && route.name === 'mall') message(error, 'warning'); });
// 顶部“收藏”也走统一登录检查，游客不会直接切到空收藏列表或触发滚动。
function toggleFavoritesOnly() {
  if (!requireLogin("查看收藏")) return;
  favoritesOnly.value = !favoritesOnly.value;
  submitSearch();
}
function openBag() {
  if (!requireLogin("使用购物袋")) return;
  drawerOpen.value = true;
}
async function addToCart(id) {
  if (!requireLogin("使用购物袋")) return;
  if (isOwnProduct(id)) {
    message("农户不能购买自己的商品", "warning");
    return;
  }
  const ownerId = user.value.id;
  if (!addCartItem(id)) return message("购物袋正在同步，请稍后重试", "warning");
  try {
    await flushCart();
    if (user.value?.id === ownerId) message("已放入购物袋");
  } catch (error) { if (user.value?.id === ownerId) message(authErrorMessage(error), "warning"); }
}
const emptyText = "";
const loginView = "login";
function favoriteClass(id) { return favorites.value.has(id) ? "is-favorite" : ""; }
/** 打开登录/注册视图；清空旧跳转目标，避免从另一个入口误跳转。 */
function openAuth(view = "login") { loginReturnTo.value = ""; authView.value = view; if (view === "login") loginMethod.value = "password"; authOpen.value = true; }
function openAgreement(kind) { activeDocument.value = kind === "privacy" ? privacy : terms; agreementOpen.value = true; }
// 提交期间禁用按钮，避免重复创建账号或重复发送登录请求。
async function runAuth(action) {
  if (authBusy.value) return;
  authBusy.value = true;
  try { await action(); }
  catch (error) { message(authErrorMessage(error), "error"); }
  finally { authBusy.value = false; }
}

function validatePhone(phone) {
  if (/^1[0-9]{10}$/.test(phone)) return true;
  message("请输入正确的 11 位手机号", "warning");
  return false;
}

function validatePassword(password) {
  if (password.length >= 8 && password.length <= 64 && new TextEncoder().encode(password).length <= 72) return true;
  message("密码需为 8 至 64 位，UTF-8 长度不能超过 72 字节", "warning");
  return false;
}

function validCode(code) {
  if (/^[0-9]{6}$/.test(code)) return true;
  message("请输入 6 位验证码", "warning");
  return false;
}

/** 校验协议与表单 → 调后端验证 → 更新共享身份 → 返回受保护页面。 */
async function loginSubmit() {
  if (!auth.agreed) return message("请先勾选并同意用户协议和隐私政策", "warning");
  const account = auth.account.trim();
  // 普通账号目前为手机号，管理员账号以字母开头。这里不写死管理员用户名或密码。
  const adminLogin = loginMethod.value === "password" && /^[A-Za-z][A-Za-z0-9_]{3,31}$/.test(account);
  if (adminLogin) {
    if (!auth.password) return message("请输入登录密码", "warning");
    await runAuth(async () => {
      const data = await adminApi.login({ username: account, password: auth.password, agreed: auth.agreed, remember: auth.remember });
      // 管理员登录后清理当前标签页残留的普通用户状态。
      setCurrentUser(null);
      setCurrentAdmin(data.admin);
      announceIdentityChange();
      auth.password = "";
      authOpen.value = false;
      const target = loginReturnTo.value;
      loginReturnTo.value = "";
      message("管理员登录成功");
      await router.push(target && router.resolve(target).name === "admin" ? target : { name: "admin" });
    });
    return;
  }
  const phone = loginMethod.value === "password" ? account : auth.phone.trim();
  if (!validatePhone(phone)) return;
  if (loginMethod.value === "password" && !auth.password) return message("请输入登录密码", "warning");
  if (loginMethod.value === "code" && !validCode(auth.code)) return;
  await runAuth(async () => {
    const data = await authApi.login({
      phone,
      method: loginMethod.value === "password" ? "PASSWORD" : "CODE",
      password: loginMethod.value === "password" ? auth.password : undefined,
      code: loginMethod.value === "code" ? auth.code : undefined,
      agreed: auth.agreed,
      remember: auth.remember
    });
    // 普通用户登录后清理当前标签页残留的管理员状态。
    setCurrentAdmin(null);
    setCurrentUser(data.user);
    announceIdentityChange();
    auth.password = "";
    auth.code = "";
    authOpen.value = false;
    message("登录成功，欢迎回来，" + data.user.nickname);
    await returnAfterLogin(data.user);
  });
}

/** 注册接口校验手机号唯一性、验证码并保存密码摘要，成功后自动登录。 */
async function registerSubmit() {
  const phone = auth.registerPhone.trim();
  if (!validatePhone(phone) || !validatePassword(auth.registerPassword) || !validCode(auth.registerCode)) return;
  if (!auth.agreed) return message("请先勾选并同意用户协议和隐私政策", "warning");
  await runAuth(async () => {
    const data = await authApi.register({
      phone, password: auth.registerPassword, code: auth.registerCode, agreed: auth.agreed
    });
    setCurrentAdmin(null);
    setCurrentUser(data.user);
    announceIdentityChange();
    auth.registerPassword = "";
    auth.registerCode = "";
    authOpen.value = false;
    message("注册成功，已为你登录");
    await returnAfterLogin(data.user);
  });
}

/** 找回密码成功后清除旧身份，要求用户用新密码重新登录。 */
async function forgotSubmit() {
  const phone = auth.forgotPhone.trim();
  if (!validatePhone(phone) || !validatePassword(auth.forgotPassword) || !validCode(auth.forgotCode)) return;
  await runAuth(async () => {
    await authApi.resetPassword({ phone, password: auth.forgotPassword, code: auth.forgotCode });
    setCurrentUser(null);
    setCurrentAdmin(null);
    announceIdentityChange();
    auth.account = phone;
    auth.forgotPassword = "";
    auth.forgotCode = "";
    loginMethod.value = "password";
    authView.value = "login";
    message("密码已更新，请使用新密码登录");
  });
}

/** 发送当前用途的验证码；本地保存倒计时，真正的限制仍由后端执行。 */
async function sendCode() {
  if (codeSending.value || codeWait.value) return;
  const context = { ...codeContext.value };
  if (!validatePhone(context.phone)) return;
  codeSending.value = true;
  try {
    const data = await authApi.sendCode(context);
    codeStates[context.purpose + ":" + context.phone] = {
      retryAt: Date.now() + data.retryAfterSeconds * 1000,
      expiresAt: Date.now() + data.expiresInSeconds * 1000,
      developmentCode: data.developmentCode
    };
    codeClock.value = Date.now();
    message(data.message);
  } catch (error) {
    message(authErrorMessage(error), "error");
  } finally {
    codeSending.value = false;
  }
}

// 页面刷新后询问后端当前登录用户，无法通过改 localStorage 伪造身份。
async function restoreLogin() {
  // 两个接口都读取后端真实 Cookie；普通用户优先，避免旧双 Cookie 状态混合显示。
  try { await restoreSession(); }
  catch { setCurrentUser(null); }
  try { await restoreAdmin(); }
  catch { setCurrentAdmin(null); }
  if (user.value && currentAdmin.value) setCurrentAdmin(null);
}
function setAuthView(view) { authView.value = view; }
function setLoginMethod(method) { loginMethod.value = method; }
function loginMethodClass(method) { return loginMethod.value === method ? "active" : ""; }
function cartRowClass(id) { return unselected.value[id] === false ? "is-unselected" : ""; }
function checkout() {
  if (!requireLogin("使用购物袋")) return;
  openCheckout();
}
// 退出登录时关闭购物袋和收藏筛选；本地保存的数据在重新登录后恢复显示。
watch(user, (current, previous) => {
  if (current) {
    // 其他标签页已成功登录时，关闭本页仍打开的旧登录弹窗。
    if (current.id !== previous?.id) authOpen.value = false;
    return;
  }
  drawerOpen.value = false;
  favoritesOnly.value = false;
});
watch(currentAdmin, (current, previous) => {
  if (current && current.id !== previous?.id) authOpen.value = false;
});
// 先恢复后端登录状态，再处理快捷链接，防止刷新时误把已登录用户拦住。
watch(() => route.fullPath, async fullPath => {
  if (route.name !== "mall") return;
  if (route.query.login !== "1" && route.query.favorites !== "1" && route.query.bag !== "1" && route.query.admin !== "1") return;
  await restoreLogin();
  if (route.fullPath !== fullPath) return;
  const target = typeof route.query.redirect === "string" ? router.resolve(route.query.redirect) : null;
  const adminEntry = target?.name === "admin" || route.query.admin === "1";
  if (adminEntry) {
    try { await restoreAdmin(); } catch { setCurrentAdmin(null); }
    if (route.fullPath !== fullPath) return;
    if (currentAdmin.value) { await router.replace(target?.name === "admin" ? target.fullPath : { name: "admin" }); return; }
  }
  if ((route.query.login === "1" || adminEntry) && (adminEntry || !user.value)) {
    openAuth();
    loginReturnTo.value = ["account", "admin", "farmer", "product-detail"].includes(target?.name) ? target.fullPath : "";
  }
  if (route.query.favorites === "1" && requireLogin("查看收藏")) favoritesOnly.value = true;
  if (route.query.bag === "1") openBag();
  const query = { ...route.query };
  delete query.admin;
  delete query.login;
  delete query.redirect;
  delete query.favorites;
  delete query.bag;
  router.replace({ name: "mall", query, hash: route.hash });
}, { immediate: true });

/** 普通用户可返回个人中心或刚浏览的商品；农户仍默认进入农户面板。 */
async function returnAfterLogin(user) {
  const target = loginReturnTo.value;
  loginReturnTo.value = "";
  if (user?.role === "FARMER" && user?.farmerStatus === "APPROVED") {
    await router.push({ name: "farmer" });
    return;
  }
  if (target && ["account", "farmer", "product-detail"].includes(router.resolve(target).name)) await router.push(target);
}
function submitNewsletter() { if (!newsletterEmail.value) return; message(`已为 ${newsletterEmail.value} 订阅田野来信`); newsletterEmail.value = ""; }
// 浮球只在向下浏览超过 320 像素时出现；回到顶部仍可由游客使用。
function handleScroll() {
  floatVisible.value = window.scrollY > 320;
  navStuck.value = !!siteHeader.value && siteHeader.value.getBoundingClientRect().bottom <= 0;
}
function scrollToTop() { window.scrollTo({ top: 0, behavior: "smooth" }); }
function handleEscape(event) { if (event.key !== "Escape") return; if (agreementOpen.value) agreementOpen.value = false; else if (authOpen.value) authOpen.value = false; else if (drawerOpen.value) drawerOpen.value = false; }
// 商城被缓存时暂停滚动监听与验证码计时，回到商城时再恢复。
function stopMallListeners() {
  window.clearInterval(codeTimer);
  window.removeEventListener("scroll", handleScroll);
  window.removeEventListener("resize", handleScroll);
  document.removeEventListener("keydown", handleEscape);
}
// KeepAlive 恢复页面时重新监听事件；离开时清理，避免重复计时和重复响应。
onActivated(() => {
  loadCatalog();
  window.addEventListener("scroll", handleScroll, { passive: true });
  window.addEventListener("resize", handleScroll);
  document.addEventListener("keydown", handleEscape);
  handleScroll();
  codeClock.value = Date.now();
  codeTimer = window.setInterval(() => { codeClock.value = Date.now(); }, 1000);
  restoreLogin();
});
onDeactivated(() => {
  stopMallListeners();
  drawerOpen.value = false;
  authOpen.value = false;
  agreementOpen.value = false;
});
onBeforeUnmount(stopMallListeners);
</script>

<template>
  <div id="top" class="mall-page">
    <div class="announcement">
      <span class="announcement-mark" aria-hidden="true"></span>
      <p>{{ siteContent.announcement }}</p>
      <RouterLink :to="{ name: 'mall', hash: '#products' }">去逛逛 <span aria-hidden="true">↗</span></RouterLink>
    </div>
    <!-- 页头：品牌、搜索、用户头像菜单与购物袋入口。 -->
    <header ref="siteHeader" class="site-header">
      <RouterLink class="brand" :to="{ name: 'mall', hash: '#top' }" aria-label="禾风集首页"
        ><span class="brand-symbol" aria-hidden="true"
          ><svg viewBox="0 0 40 40" fill="none">
            <path d="M20 34V15m0 8c-7 0-11-4-11-10 6 0 10 3 11 8m0-2c0-7 4-12 11-13 0 7-4 12-11 13Zm-7 15c1-5 4-8 7-10 3 2 6 5 7 10" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" /></svg></span
        ><span class="brand-name">禾风集<span>HE FENG JI</span></span></RouterLink
      >
      <form class="search-form" role="search" aria-label="页头商品搜索" @submit.prevent="submitSearch">
        <svg viewBox="0 0 24 24" aria-hidden="true">
          <circle cx="10.8" cy="10.8" r="6.8"></circle>
          <path d="m16 16 4.5 4.5"></path></svg
        ><input v-model="searchInput" type="search" placeholder="搜一搜当季好物" autocomplete="off" aria-label="搜索商品" @input="!searchInput && clearFilters()" /><button type="submit">搜索</button>
      </form>
      <div class="header-actions">
        <button
          class="header-icon favorite-shortcut"
          type="button"
          @click="toggleFavoritesOnly"
          aria-label="查看收藏商品"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M20.8 8.8c0 5.2-8.8 10.4-8.8 10.4S3.2 14 3.2 8.8a4.5 4.5 0 0 1 8.8-1.3 4.5 4.5 0 0 1 8.8 1.3Z"></path></svg
          ><span>收藏</span></button
        ><button class="header-icon bag-trigger" type="button" @click="openBag" aria-label="打开购物袋">
          <span class="bag-icon-wrap"
            ><svg viewBox="0 0 24 24" aria-hidden="true">
              <path d="M5 8h14l1 12H4L5 8Z"></path>
              <path d="M9 9V6a3 3 0 0 1 6 0v3"></path></svg
            ><span class="bag-count">{{ cartCount }}</span></span
          ><span>购物袋</span></button
        ><!-- 游客点击设置时先进入登录弹窗，登录后回到设置页面。 -->
        <RouterLink v-if="!currentAdmin" :to="{ name: 'settings' }" class="header-icon settings-entry" aria-label="打开设置">
          <AccountIcon name="settings" /><span>设置</span>
        </RouterLink>
        <AccountMenu @login="openAuth()" />
      </div>
    </header>
    <nav class="main-nav" :class="{ 'is-stuck': navStuck }" aria-label="主导航">
      <div class="nav-inner">
        <div class="nav-links">
          <RouterLink
            class="nav-link"
            :class="{ active: activeCategory === '全部' && !navStuck }"
            :to="{ name: 'mall', hash: '#top' }"
            :aria-current="activeCategory === '全部' && !navStuck ? 'page' : undefined"
            @click="activeCategory = '全部'"
          >商城首页</RouterLink>
          <RouterLink
            class="nav-link"
            :class="{ active: activeCategory === '全部' }"
            :to="{ name: 'mall', hash: '#products' }"
            :aria-current="activeCategory === '全部' && navStuck ? 'page' : undefined"
            @click="activeCategory = '全部'"
          >全部商品</RouterLink>
          <RouterLink
            v-for="item in categories.slice(1)"
            :key="item.name"
            class="nav-link"
            :class="{ active: activeCategory === item.name }"
            :to="{ name: 'mall', hash: '#products' }"
            :aria-current="activeCategory === item.name ? 'page' : undefined"
            @click="activeCategory = item.name"
          >{{ item.label }}</RouterLink>
        </div>
        <div class="nav-tools">
          <form v-if="navStuck" class="search-form nav-search" role="search" aria-label="导航商品搜索" @submit.prevent="submitSearch">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <circle cx="10.8" cy="10.8" r="6.8" />
              <path d="m16 16 4.5 4.5" />
            </svg>
            <input v-model="searchInput" type="search" placeholder="搜一搜当季好物" autocomplete="off" aria-label="搜索商品" @input="!searchInput && clearFilters()" />
            <button type="submit">搜索</button>
          </form>
          <span class="nav-note"><span class="nav-spark">✳</span> 源头直采 · 当日新鲜</span>
        </div>
      </div>
    </nav>
    <main>
      <div v-if="catalogError" class="catalog-notice" role="status">{{ catalogError }} <button type="button" :disabled="catalogLoading" @click="loadCatalog">重新连接</button></div>
      <section class="hero" aria-labelledby="hero-title">
        <img class="hero-image" src="https://images.unsplash.com/photo-1500382017468-9049fed747ef?auto=format&fit=crop&w=2200&q=88" alt="阳光下层叠的田野与农田" />
        <div class="hero-shade"></div>
        <div class="hero-content">
          <p class="eyebrow"><span></span> 从田间，到餐桌</p>
          <h1 id="hero-title" style="white-space: pre-line">{{ siteContent.heroTitle }}</h1>
          <p class="hero-copy" style="white-space: pre-line">{{ siteContent.heroSubtitle }}</p>
          <RouterLink :to="{ name: 'mall', hash: '#products' }" class="hero-cta">逛逛本季好物 <span aria-hidden="true">→</span></RouterLink>
        </div>
        <div class="hero-note"><span class="hero-note-line"></span><span>皖南 · 秋收时节</span><span>30°08'N 118°35'E</span></div>
        <div class="hero-stamp" aria-hidden="true">
          <span>FRESH FROM</span><strong>THE<br />FIELD</strong><i>当季 · 直达</i>
        </div>
      </section>
      <section class="trust-strip" aria-label="禾风集服务承诺">
        <div class="trust-item">
          <span class="trust-icon trust-leaf">✳</span><span><strong>产地直采</strong><small>少一程流转，多一份新鲜</small></span>
        </div>
        <span class="trust-divider"></span>
        <div class="trust-item">
          <span class="trust-icon trust-truck">↗</span><span><strong>冷链到家</strong><small>把采摘时刻送到你手上</small></span>
        </div>
        <span class="trust-divider"></span>
        <div class="trust-item">
          <span class="trust-icon trust-heart">♡</span><span><strong>安心种植</strong><small>看得见的产地与种植记录</small></span>
        </div>
        <span class="trust-divider"></span>
        <div class="trust-season"><span>本季节气</span><strong>霜降 · 柿红稻黄</strong><span class="season-sun">☼</span></div>
      </section>
      <section class="products-section" id="products" aria-labelledby="products-title">
        <div class="section-heading product-heading">
          <div>
            <p class="section-kicker">PICKED THIS WEEK</p>
            <h2 id="products-title">这一季，正好吃</h2>
            <p class="section-subtitle">跟着时令吃，每一口都是刚刚好的鲜。</p>
          </div>
          <div class="product-tools">
            <label class="sort-control"
              ><span>排序</span
              ><select v-model="sortBy">
                <option value="featured">精选推荐</option>
                <option value="price-asc">价格从低到高</option>
                <option value="price-desc">价格从高到低</option>
              </select></label
            ><button class="filter-toggle" :class="{ active: favoritesOnly }" type="button" @click="toggleFavoritesOnly"><span class="filter-heart">♡</span>只看收藏</button>
          </div>
        </div>
        <div v-if="hasActiveFilter" class="active-filter-row">
          <span>{{ resultSummary }}</span
          ><button type="button" @click="clearFilters">清除筛选 ×</button>
        </div>
        <div v-if="visibleProducts.length" class="product-grid">
          <article v-for="product in visibleProducts" :key="product.id" class="product-card">
            <div class="product-visual">
              <!-- 图片和名称使用原生路由链接；收藏和加购按钮保留各自操作。 -->
              <RouterLink class="product-image-link" :to="{ name: 'product-detail', params: { id: product.id } }" :aria-label="`查看${product.name}的商品详情`">
                <img :src="product.image" :alt="product.name" loading="lazy" />
              </RouterLink><span class="product-badge">{{ product.badge }}</span
              ><button class="favorite-button" :class="favoriteClass(product.id)" type="button" @click="toggleFavorite(product.id)" :aria-label="`收藏${product.name}`">
                {{ favorites.has(product.id) ? '♥' : '♡' }}
              </button>
            </div>
            <div class="product-info">
              <span class="product-origin">{{ product.origin }}</span>
              <h3 class="product-title"><RouterLink :to="{ name: 'product-detail', params: { id: product.id } }">{{ product.name }}</RouterLink></h3>
              <p class="product-description">{{ product.description }}</p>
              <div class="product-buy-row">
                <div class="product-price">
                  <span>¥</span>{{ product.price.toFixed(2) }}
                  <small>{{ product.unit }}</small>
                </div>
                <button class="add-button" :class="{ disabled: isOwnProduct(product.id) }" type="button" :disabled="isOwnProduct(product.id)" @click="addToCart(product.id)"
                  :aria-label="isOwnProduct(product.id) ? '农户不能购买自家商品' : '加入购物袋'" :title="isOwnProduct(product.id) ? '农户不能购买自己的商品' : '加入购物袋'">+</button>
              </div>
            </div>
          </article>
        </div>
        <div v-else class="empty-state">
          <span>⌕</span><strong>没有找到这份田野好物</strong>
          <p>换个关键词，或看看其他分类。</p>
          <button type="button" @click="clearFilters">查看全部商品</button>
        </div>
        <div class="more-products">
          <span></span>
          <p>好物持续上新，下一季再见</p>
          <span></span>
        </div>
      </section>
      <section class="origin-band" aria-label="产地故事">
        <div class="origin-image">
          <img src="https://images.unsplash.com/photo-1500937386664-56d1dfef3854?auto=format&fit=crop&w=1200&q=85" alt="清晨的农田和远山" loading="lazy" />
        </div>
        <div class="origin-copy">
          <p class="section-kicker">A GOOD THING HAS AN ORIGIN</p>
          <h2>好味道，<br />从来都有来处。</h2>
          <p>一方水土，一季风物。我们走进产地，认识种植的人，也把每一份好物的来路讲给你听。</p>
          <RouterLink :to="{ name: 'mall', hash: '#products' }" class="origin-link">认识我们的产地 <span aria-hidden="true">→</span></RouterLink
          ><span class="origin-seal">认<br />真<br />种<br />好</span>
        </div>
      </section>
      <section class="newsletter" aria-label="订阅禾风集消息">
        <div>
          <p class="section-kicker">A LETTER FROM THE FIELD</p>
          <h2>田野来信，按时送达。</h2>
          <p>每周一封，分享本季风物与新鲜上架。</p>
        </div>
        <form class="newsletter-form" @submit.prevent="submitNewsletter">
          <input v-model="newsletterEmail" type="email" placeholder="留下你的邮箱地址" required /><button type="submit">订阅来信 <span aria-hidden="true">→</span></button>
        </form>
      </section>
    </main>
    <footer class="site-footer">
      <RouterLink class="footer-brand" :to="{ name: 'mall', hash: '#top' }">禾风集 <span>HE FENG JI</span></RouterLink>
      <p>顺时而食，珍惜每一份土地的馈赠。</p>
      <div class="footer-bottom"><span>© 2026 禾风集 · 把田野好物带回家</span><span>产地直采　·　安心种植　·　用心送达</span></div>
    </footer>
    <AiAssistant @login-required="requireLogin('使用购物袋')" />
    <div v-if="floatVisible" class="floating-actions visible" aria-label="快捷操作">
      <button class="floating-action floating-top" type="button" aria-label="回到顶部" @click="scrollToTop">
        <span>↑</span></button
      ><button class="floating-action floating-cart" type="button" aria-label="打开购物袋" @click="openBag">
        <AccountIcon name="bag" /><b class="floating-cart-count">{{ cartCount }}</b>
      </button>
    </div>
    <div v-if="drawerOpen && user" class="drawer-backdrop" @click="drawerOpen = false"></div>
    <!-- 购物袋抽屉：只有登录用户可见；关闭仅改变显示状态，不重置滚动位置。 -->
    <aside v-if="drawerOpen && user" class="bag-drawer open" aria-label="我的购物袋">
      <div class="drawer-header">
        <div>
          <p class="section-kicker">YOUR HARVEST</p>
          <h2>
            我的购物袋 <span>({{ cartCount }})</span>
          </h2>
        </div>
        <button class="close-drawer" type="button" @click="drawerOpen = false">×</button>
      </div>
      <el-alert v-if="cartError || cartNotice" :title="cartError || cartNotice" :type="cartError ? 'error' : 'warning'" :closable="false" show-icon />
      <div v-if="cartEntries.length" class="bag-items">
        <div v-for="product in cartEntries" :key="product.id" class="bag-row" :class="cartRowClass(product.id)">
          <label class="cart-select"><input type="checkbox" :disabled="isOwnProduct(product.id)" :checked="!isOwnProduct(product.id) && unselected[product.id] !== false" @change="selectCartItem(product.id, $event.target.checked)" /></label><img :src="product.image" :alt="product.name" />
          <div class="bag-row-info">
            <strong>{{ product.name }}</strong
            ><small>{{ product.unit }} · {{ product.origin }}</small>
            <div class="quantity-control">
              <button type="button" @click="changeQuantity(product.id, -1)">−</button><span>{{ cart[product.id] }}</span
              ><button type="button" :disabled="isOwnProduct(product.id)" :title="isOwnProduct(product.id) ? '农户不能购买自己的商品' : '增加数量'" @click="changeQuantity(product.id, 1)">+</button>
            </div>
          </div>
          <div class="bag-row-total">
            <span>¥{{ (product.price * cart[product.id]).toFixed(2) }}</span
            ><button class="remove-item" type="button" @click="removeFromCart(product.id)">移除</button>
          </div>
        </div>
      </div>
      <div v-else class="bag-empty">
        <span>✳</span>
        <p>购物袋还是空的</p>
        <button type="button" @click="drawerOpen = false">去挑些好物</button>
      </div>
      <div v-if="cartEntries.length" class="drawer-footer">
        <div class="shipping-progress">
          <div>
            <span>{{ shippingMessage }}</span
            ><span>运费 ¥0.00</span>
          </div>
          <span class="shipping-track"><i :style="{ width: selectedCount ? '100%' : '0%' }"></i></span>
        </div>
        <div class="subtotal">
          <span>已选商品小计</span><strong>¥{{ subtotal.toFixed(2) }}</strong>
        </div>
        <button class="checkout-button" type="button" @click="checkout">继续结算 <span>→</span></button>
      </div>
    </aside>
    <div v-if="authOpen" class="auth-backdrop" @click="authOpen = false"></div>
    <!-- 登录弹窗通过 authView 切换登录/注册/找回密码；输入控件由 Element Plus 渲染。 -->
    <section v-if="authOpen" class="auth-modal open" role="dialog" aria-modal="true" aria-labelledby="auth-title">
      <button class="auth-close" type="button" aria-label="关闭登录窗口" @click="authOpen = false">×</button>
      <div v-if="authView === loginView" class="auth-view">
        <div class="auth-heading">
          <p class="section-kicker">WELCOME TO HE FENG JI</p>
          <h2 id="auth-title">登录禾风集</h2>
          <p>登录后查看订单、收藏与个人中心</p>
        </div>
        <div class="login-tabs"><button class="login-tab" :class="loginMethodClass('password')" type="button" @click="setLoginMethod('password')">账密登录</button><button class="login-tab" :class="loginMethodClass('code')" type="button" @click="setLoginMethod('code')">验证码登录</button></div>
        <form class="auth-form" @submit.prevent="loginSubmit">
          <div class="auth-field"><label>{{ loginMethod === "password" ? "账号" : "手机号" }}</label><el-input v-if="loginMethod === 'password'" v-model="auth.account" type="text" maxlength="32" autocomplete="username" placeholder="请输入手机号或账号" /><el-input v-else v-model="auth.phone" type="tel" maxlength="11" placeholder="请输入手机号" /></div>
          <div v-if="loginMethod === 'password'" class="auth-field password-field"><label>登录密码</label><el-input v-model="auth.password" type="password" placeholder="请输入登录密码" show-password /></div>
          <div v-else class="auth-field code-field">
            <label>短信验证码</label
            ><el-input v-model="auth.code" maxlength="6" placeholder="请输入验证码"
              ><template #append><button type="button" :disabled="codeSending || codeWait > 0 || authBusy" @click="sendCode">{{ codeButtonText }}</button></template></el-input
            >
          </div>
          <div class="auth-options">
            <label class="check-label"><input v-model="auth.remember" type="checkbox" />记住我</label>
            <button class="text-button" type="button" @click="setAuthView('forgot')">忘记密码？</button>
          </div>
          <div class="agreement-label">
            <input v-model="auth.agreed" type="checkbox" aria-label="同意用户协议和隐私政策" />
            <span>我已阅读并同意
              <button class="text-button" type="button" @click="openAgreement('terms')">用户协议</button>
              和
              <button class="text-button" type="button" @click="openAgreement('privacy')">隐私政策</button>
            </span>
          </div>
          <button class="auth-submit" type="submit" :disabled="authBusy">{{ authBusy ? "正在登录…" : "登录" }} <span aria-hidden="true">→</span></button>
          <p v-if="loginMethod === 'code'" class="auth-demo-tip">{{ currentCode?.developmentCode && currentCode.expiresAt > codeClock ? "本地开发验证码：" + currentCode.developmentCode + "（5 分钟内有效，未发送短信）" : "本地开发模式：点击获取验证码后在这里查看，不会发送短信。" }}</p>
        </form>
        <p class="auth-bottom">还没有账号？
          <button class="text-button" type="button" @click="setAuthView('register')">立即注册</button>
        </p>
      </div>
      <div v-else-if="authView === 'register'" class="auth-view">
        <div class="auth-heading">
          <p class="section-kicker">JOIN HE FENG JI</p>
          <h2 id="auth-title">注册禾风集</h2>
          <p>注册后即可收藏好物、管理购物袋</p>
        </div>
        <form class="auth-form" @submit.prevent="registerSubmit">
          <div class="auth-field">
            <label>手机号</label>
            <el-input v-model="auth.registerPhone" type="tel" maxlength="11" autocomplete="tel" placeholder="请输入手机号" />
          </div>
          <div class="auth-field password-field">
            <label>设置密码</label>
            <el-input v-model="auth.registerPassword" type="password" autocomplete="new-password" placeholder="请设置 8 至 64 位密码" show-password />
          </div>
          <div class="auth-field code-field">
            <label>短信验证码</label>
            <el-input v-model="auth.registerCode" maxlength="6" inputmode="numeric" placeholder="请输入验证码">
              <template #append><button type="button" :disabled="codeSending || codeWait > 0 || authBusy" @click="sendCode">{{ codeButtonText }}</button></template>
            </el-input>
          </div>
          <div class="agreement-label">
            <input v-model="auth.agreed" type="checkbox" aria-label="同意用户协议和隐私政策" />
            <span>我已阅读并同意
              <button class="text-button" type="button" @click="openAgreement('terms')">用户协议</button>
              和
              <button class="text-button" type="button" @click="openAgreement('privacy')">隐私政策</button>
            </span>
          </div>
          <button class="auth-submit" type="submit" :disabled="authBusy">{{ authBusy ? "正在创建…" : "创建账号" }} <span aria-hidden="true">→</span></button>
          <p class="auth-demo-tip">{{ currentCode?.developmentCode && currentCode.expiresAt > codeClock ? "本地开发验证码：" + currentCode.developmentCode + "（5 分钟内有效，未发送短信）" : "本地开发模式：点击获取验证码后在这里查看，不会发送短信。" }}</p>
        </form>
        <p class="auth-bottom">已有账号？
          <button class="text-button" type="button" @click="setAuthView('login')">返回登录</button>
        </p>
      </div>
      <div v-else-if="authView === 'forgot'" class="auth-view">
        <div class="auth-heading">
          <p class="section-kicker">ACCOUNT RECOVERY</p>
          <h2 id="auth-title">找回密码</h2>
          <p>验证手机号后设置新的登录密码</p>
        </div>
        <form class="auth-form" @submit.prevent="forgotSubmit">
          <div class="auth-field">
            <label>手机号</label>
            <el-input v-model="auth.forgotPhone" type="tel" maxlength="11" autocomplete="tel" placeholder="请输入注册手机号" />
          </div>
          <div class="auth-field password-field">
            <label>设置新密码</label>
            <el-input v-model="auth.forgotPassword" type="password" autocomplete="new-password" placeholder="请设置 8 至 64 位新密码" show-password />
          </div>
          <div class="auth-field code-field">
            <label>短信验证码</label>
            <el-input v-model="auth.forgotCode" maxlength="6" inputmode="numeric" placeholder="请输入验证码">
              <template #append><button type="button" :disabled="codeSending || codeWait > 0 || authBusy" @click="sendCode">{{ codeButtonText }}</button></template>
            </el-input>
          </div>
          <button class="auth-submit" type="submit" :disabled="authBusy">{{ authBusy ? "正在重置…" : "确认并重置密码" }} <span aria-hidden="true">→</span></button>
          <p class="auth-demo-tip">{{ currentCode?.developmentCode && currentCode.expiresAt > codeClock ? "本地开发验证码：" + currentCode.developmentCode + "（5 分钟内有效，未发送短信）" : "本地开发模式：点击获取验证码后在这里查看，不会发送短信。" }}</p>
        </form>
        <p class="auth-bottom">
          <button class="text-button" type="button" @click="setAuthView('login')">返回登录</button>
        </p>
      </div>
    </section>
    <!-- 协议正文独立使用对话框；点击协议不会提交登录表单。 -->
    <el-dialog v-model="agreementOpen" :title="activeDocument.title" top="5vh" class="policy-dialog" :teleported="false">
      <p class="policy-date">{{ activeDocument.date }}</p>
      <p class="policy-intro">{{ activeDocument.intro }}</p>
      <section v-for="section in activeDocument.sections" :key="section.title" class="policy-section">
        <h3>{{ section.title }}</h3>
        <p v-if="section.intro">{{ section.intro }}</p>
        <ol v-if="section.items?.length">
          <li v-for="item in section.items" :key="item">{{ item }}</li>
        </ol>
        <p v-if="section.note" class="policy-note">{{ section.note }}</p>
      </section>
    </el-dialog>
  </div>
</template>
<style scoped>
.mall-page :deep(.el-input__wrapper) { min-height: 42px; box-shadow: none; border: 1px solid #dfe4d9; border-radius: 2px; background: #fff; }
.mall-page :deep(.el-input__wrapper.is-focus) { border-color: #8ca283; box-shadow: 0 0 0 3px rgba(114, 145, 96, 0.1); }
.mall-page :deep(.el-input__inner) { height: 40px; padding: 0; border: 0; background: transparent; box-shadow: none; color: #29362b; font-size: 11px; }
.mall-page :deep(.el-input-group__append) { padding: 0 9px; border: 0; background: #fff; }
.mall-page :deep(.el-input-group__append button) { border: 0; background: transparent; color: var(--green); font-size: 9px; cursor: pointer; }
/* 整体窗口限制在视口内，标题固定，仅正文滚动，避免遮罩最右侧再出现滚动条。 */
.mall-page :deep(.policy-dialog) { display: flex; flex-direction: column; width: min(720px, calc(100% - 34px)); max-height: 90vh; max-height: 90dvh; margin-bottom: 5vh; border: 1px solid #e0e6da; border-radius: 4px; background: #fbfbf7; }
.mall-page :deep(.policy-dialog .el-dialog__header) { flex-shrink: 0; margin: 0; padding: 26px 31px 17px; border-bottom: 1px solid #e4e8df; }
.mall-page :deep(.policy-dialog .el-dialog__body) { min-height: 0; overflow-y: auto; overscroll-behavior: contain; padding: 22px 31px 29px; color: #5f685d; font-size: 12px; line-height: 1.9; }
.policy-date { margin: 0 0 14px; color: #9a9f95; font-size: 10px; }
.policy-intro { margin: 0 0 12px; }
.policy-section { margin: 0 0 19px; }
.policy-section h3 { margin: 0 0 7px; color: #314132; font-size: 14px; font-weight: 600; }
.policy-section p { margin: 6px 0; }
.policy-section ol { margin: 7px 0 0; padding-left: 23px; }
.policy-section li { margin: 3px 0; }
.policy-note { padding: 10px 14px; border-left: 3px solid #a9b996; background: #f1f5ed; }
@media (max-width: 640px) { .mall-page :deep(.policy-dialog) { width: calc(100% - 24px); }
.mall-page :deep(.policy-dialog .el-dialog__header) { padding: 22px 19px 14px; }
.mall-page :deep(.policy-dialog .el-dialog__body) { padding: 17px 19px 23px; font-size: 11px; line-height: 1.8; } }
</style>

