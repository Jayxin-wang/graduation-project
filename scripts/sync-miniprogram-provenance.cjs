// 微信只打包 miniprogram 内的代码。仅复制展示字段，不维护第二套分类/选项。
const fs = require('node:fs');
const path = require('node:path');
const contract = require('../shared/product-provenance-profiles.json');
const output = path.join(__dirname, '../miniprogram/data/provenance-profiles.ts');
const displayKeys = ['id', 'categories', 'title', 'planting', 'baseLabel', 'photoLabel', 'summaryKey',
  'summaryLabel', 'fields', 'key', 'label', 'type', 'when', 'options', 'value'];
const profiles = contract.profiles.map(profile => '  ' + JSON.stringify(profile, displayKeys));
const source = `// 由 shared/product-provenance-profiles.json 生成，更新请运行 node scripts/sync-miniprogram-provenance.cjs
export const growingMethods = ${JSON.stringify(contract.growingMethods)};
export const profiles = [
${profiles.join(',\n')}
];
`;
if (process.argv.includes('--check')) {
  if (fs.readFileSync(output, 'utf8').replace(/\r\n/g, '\n') !== source) {
    throw new Error('小程序溯源配置已过期，请运行 node scripts/sync-miniprogram-provenance.cjs');
  }
} else {
  fs.writeFileSync(output, source);
}
