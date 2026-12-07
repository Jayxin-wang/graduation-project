/**
 * 分类溯源的选项和字段约束来自 shared 中的同一份契约，Spring Boot 也读取它。
 * 后续修改字段名称/选项/长度时维护该 JSON，避免前端可选、后端不认的问题。
 */
import contract from '../../../shared/product-provenance-profiles.json';
export const provenanceVersion = contract.version;
export const growingMethods = contract.growingMethods;
export const provenanceProfiles = contract.profiles;
const unknownProfile = { id: '', title: '分类溯源', baseLabel: '来源基地名称', photoLabel: '基地 / 生产实拍图', fields: [] };
export function profileFor(category, value) {
  // 有商品分类时以商品为准，不能让上传者用 profileType 冒充另一类资料。
  return provenanceProfiles.find(profile => category ? profile.categories.includes(category) : profile.id === value?.profileType) || unknownProfile;
}
export function growingMethodLabel(value) {
  return growingMethods.find(item => item.value === value)?.label || '未说明';
}
export function activeDetailFields(profile, details = {}) {
  return profile.fields.filter(field => !field.when || field.when.includes(details?.subtype));
}
export function detailFieldValue(field, value) {
  if (!value) return '';
  return field.type === 'select' ? field.options.find(option => option.value === value)?.label || '未说明' : value;
}
const plantingKeys = ['growingMethod', 'farmyardManure', 'greenhouse', 'fertilizerNotes', 'sowingDate', 'harvestCycle', 'expectedMarketDate'];
function plantingValues(value) {
  return {
    growingMethod: value?.growingMethod || '',
    farmyardManure: typeof value?.farmyardManure === 'boolean' ? value.farmyardManure : null,
    greenhouse: typeof value?.greenhouse === 'boolean' ? value.greenhouse : null,
    fertilizerNotes: value?.fertilizerNotes || '', sowingDate: value?.sowingDate || null,
    harvestCycle: value?.harvestCycle || '', expectedMarketDate: value?.expectedMarketDate || null
  };
}
export function hasPlantingValues(value) {
  return plantingKeys.some(key => value?.[key] != null && value[key] !== '');
}
/** 复制为独立表单；切换分类只改可见字段，原草稿暂时保留，提交时再过滤。 */
export function emptyProvenance(value, category) {
  const profile = profileFor(category, value);
  const oldPlanting = plantingValues(value);
  const legacyPlanting = value?.legacyPlanting || (!profile.planting && !value?.profileType && hasPlantingValues(value) ? oldPlanting : null);
  return {
    villageTown: value?.villageTown || '', baseName: value?.baseName || '', ...oldPlanting,
    productionDescription: value?.productionDescription || '',
    photos: Array.isArray(value?.photos) ? value.photos.map(photo => ({ url: photo.url, caption: photo.caption || '' })) : [],
    profileType: value?.profileType || profile.id,
    details: Object.fromEntries(Object.entries(value?.details || {}).filter(([, item]) => typeof item === 'string')),
    legacyPlanting: legacyPlanting ? plantingValues(legacyPlanting) : null
  };
}
/** 只提交当前分类/子类型允许的字段，避免养殖资料混入施肥、捕捞资料混入饵料。 */
export function serializeProvenance(value, category) {
  const profile = profileFor(category);
  const form = emptyProvenance(value, category);
  const details = {};
  for (const field of activeDetailFields(profile, form.details)) {
    const text = (form.details[field.key] || '').trim();
    if (text) details[field.key] = text;
  }
  return { villageTown: form.villageTown, baseName: form.baseName,
    ...plantingValues(profile.planting ? form : null),
    productionDescription: form.productionDescription, photos: form.photos,
    profileType: profile.id, details, legacyPlanting: form.legacyPlanting };
}
export function plantingFacts(value) {
  const yesNo = item => item === true ? '是' : item === false ? '否' : '未说明 / 不适用';
  return [
    { label: '种植方式', value: growingMethodLabel(value?.growingMethod) },
    { label: '使用农家肥', value: yesNo(value?.farmyardManure) },
    { label: '使用大棚', value: yesNo(value?.greenhouse) },
    { label: '施肥方式补充', value: value?.fertilizerNotes },
    { label: '播种时间', value: value?.sowingDate },
    { label: '采摘 / 收获说明', value: value?.harvestCycle },
    { label: '预计上市时间', value: value?.expectedMarketDate }
  ].filter(item => item.value);
}
/** 关系校验和固定选项校验用于表单提示；后端独立做同样检查，不能靠浏览器绕过。 */
export function detailFieldError(profile, details, field) {
  const value = (details[field.key] || '').trim();
  if (field.required && !value) return '请选择' + field.label;
  if (!value) return '';
  if (field.type === 'select' && !field.options.some(option => option.value === value)) return '请选择有效的' + field.label;
  if (field.max && value.length > field.max) return field.label + '最多 ' + field.max + ' 字';
  for (const [start, end] of profile.dateOrder || []) {
    if (field.key === end && details[start] && value < details[start]) {
      const startLabel = profile.fields.find(item => item.key === start)?.label;
      return field.label + '不能早于' + startLabel;
    }
  }
  return '';
}
