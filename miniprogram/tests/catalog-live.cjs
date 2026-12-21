// 只读联调：页面逻辑使用微信 API 模拟环境，数据取自本机 Web 代理和 Spring Boot。
const assert = require('node:assert/strict');
const { setImmediate: tick } = require('node:timers/promises');
const { page } = require('./smoke.cjs');
const backend = 'http://127.0.0.1:8080';
const web = 'http://127.0.0.1:5173';
const ids = items => items.map(item => item.id).sort();
const pending = new Set();
const failures = [];
const reviews = new Map();

async function read(url) {
  const response = await fetch(url, { redirect: 'error', signal: AbortSignal.timeout(10000) });
  assert.equal(response.status, 200, String(url));
  return response;
}

async function respond(options) {
  const url = new URL(options.url);
  assert.equal(options.method, 'GET');
  assert.equal(url.origin, backend);
  assert.ok(!options.header?.Authorization);
  const review = url.pathname.match(/^\/api\/products\/([^/]+)\/reviews$/);
  assert.ok(url.pathname === '/api/catalog' || review, url.pathname);
  url.search = new URLSearchParams(options.data);
  const data = await (await read(url)).json();
  if (review) reviews.set(decodeURIComponent(review[1]), data);
  options.success({ statusCode: 200, data });
}

wx.request = options => {
  const task = respond(options).catch(error => {
    failures.push(error);
    options.fail({ errMsg: error.message });
  }).finally(() => pending.delete(task));
  pending.add(task);
};

async function settle() {
  do { await Promise.all([...pending]); await tick(); } while (pending.size);
  if (failures.length) throw failures[0];
}

async function main() {
  const { products } = await (await read(web + '/api/catalog')).json();
  assert.ok(products.length, '当前目录为空，无法验证商品详情');
  const home = page('index/index'), category = page('category/index'), search = page('search/index');
  await settle();
  assert.equal(home.data.catalogFailed, false);
  assert.equal(category.data.catalogFailed, false);
  assert.deepEqual(ids(home.data.products), ids(products));
  assert.deepEqual(ids(category.data.products), ids(products));
  const categories = category.data.categories.map(option => option.name).filter(name => name !== '全部');
  for (const name of categories) {
    category.onCategoryTap({ currentTarget: { dataset: { category: name } } });
    assert.deepEqual(ids(category.data.products), ids(products.filter(item => item.category === name)), name);
  }
  console.log(`首页和分类通过：${products.length} 件商品，${categories.length} 个分类`);

  const images = new Set();
  let traces = 0;
  for (const item of products) {
    assert.ok(categories.includes(item.category), item.category);
    search.onInput({ detail: { value: item.name } }); search.onSearch();
    assert.ok(search.data.results.some(result => result.id === item.id), item.name);
    const detail = page('product-detail/index', { id: item.id });
    await settle();
    const { product, gallery, relatedProducts, trace } = detail.data;
    for (const key of ['id', 'name', 'category', 'stock', 'origin']) assert.equal(product[key], item[key], `${item.name}: ${key}`);
    assert.equal(Number(product.price), Number(item.price));
    const expected = [item.image, ...(item.images || [])].filter(Boolean).map(src => src.startsWith('/api/') ? backend + src : src);
    assert.deepEqual(gallery, [...new Set(expected.length ? expected : ['/assets/field.jpg'])]);
    if (item.provenance?.baseName) assert.ok(trace?.facts.some(fact => fact.value === item.provenance.baseName));
    if (trace) traces++;
    for (const src of [...gallery, ...(trace?.photos || []).map(photo => photo.url)]) {
      if (src.startsWith(backend + '/api/product-images/')) images.add(src);
    }
    const review = reviews.get(item.id);
    assert.ok(review && !detail.data.reviewsError, item.name);
    if (review.available) assert.deepEqual(ids(detail.data.reviews.items), ids(review.items));
    else assert.equal(detail.data.reviews, null);
    assert.equal(new Set(ids(relatedProducts)).size, Math.min(4, products.length - 1));
    assert.ok(relatedProducts.every(other => other.id !== item.id && products.some(p => p.id === other.id)));
    detail.onUnload();
  }
  console.log(`搜索、详情、图集、评价接口和推荐通过：${reviews.size} 件商品，其中 ${traces} 件展示溯源资料`);
  for (const src of images) {
    const response = await read(src);
    assert.match(response.headers.get('content-type') || '', /^image\//);
    assert.ok((await response.arrayBuffer()).byteLength, src);
  }
  console.log(`本机商品和溯源图片通过：${images.size} 张，未访问外部图片`);
}

main().catch(error => { console.error(error); process.exitCode = 1; });
