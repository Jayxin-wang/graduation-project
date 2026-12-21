import { growingMethods, profiles } from './provenance-profiles';
import { apiAssetUrl } from '../services/config';

type Planting = {
  growingMethod?: string; farmyardManure?: boolean | null; greenhouse?: boolean | null;
  fertilizerNotes?: string; sowingDate?: string | null; harvestCycle?: string; expectedMarketDate?: string | null;
};
export type ProductProvenance = Planting & {
  villageTown?: string; baseName?: string; profileType?: string; details?: Record<string, string> | null;
  productionDescription?: string; photos?: { url: string; caption?: string }[]; legacyPlanting?: Planting | null;
};
type Field = { key: string; label: string; type: string; options?: { value: string; label: string }[]; when?: string[] };
type Fact = { label: string; value: string };

function text(value: unknown) { return typeof value === 'string' ? value.trim() : ''; }
function yesNo(value?: boolean | null) { return value === true ? '是' : value === false ? '否' : ''; }
function plantingFacts(p: Planting): Fact[] {
  return [
    { label: '种植方式', value: growingMethods.find(option => option.value === p.growingMethod)?.label || '' },
    { label: '使用农家肥', value: yesNo(p.farmyardManure) },
    { label: '使用大棚', value: yesNo(p.greenhouse) },
    { label: '施肥方式补充', value: text(p.fertilizerNotes) },
    { label: '播种时间', value: text(p.sowingDate) },
    { label: '采摘 / 收获说明', value: text(p.harvestCycle) },
    { label: '预计上市时间', value: text(p.expectedMarketDate) }
  ].filter(fact => fact.value);
}

/** 与 Web 相同，以在售商品分类为准，子类型只显示契约允许的字段。 */
export function buildTrace(category: string, origin: string, p?: ProductProvenance | null) {
  if (!p) return null;
  const profile = profiles.find(item => category ? item.categories.includes(category) : item.id === p.profileType);
  const details = p.details || {};
  const fields: Field[] = profile?.fields || [];
  const specific = fields.filter(field => !field.when || field.when.includes(details.subtype)).map(field => {
    const raw = text(details[field.key]);
    const value = field.type === 'select' ? field.options?.find(option => option.value === raw)?.label || '' : raw;
    return { key: field.key, label: field.label, value };
  }).filter(fact => fact.value);
  const area = [
    { label: '产地村镇', value: text(p.villageTown) },
    { label: profile?.baseLabel || '来源基地名称', value: text(p.baseName) }
  ].filter(fact => fact.value);
  const planting = profile?.planting ? plantingFacts(p) : [];
  // 旧版非种植类的通用字段只作历史记录，不能当成本分类的生产事实。
  const legacy = p.legacyPlanting || (!profile?.planting && !p.profileType ? p : null);
  const legacyFacts = legacy ? plantingFacts(legacy) : [];
  const production = text(p.productionDescription);
  const photos = (Array.isArray(p.photos) ? p.photos : []).filter(photo => text(photo?.url))
    .map(photo => ({ url: apiAssetUrl(text(photo.url)), caption: text(photo.caption) }));
  if (!area.length && !planting.length && !specific.length && !legacyFacts.length && !production && !photos.length) return null;

  const basics = text(origin) ? [{ label: '商品产地', value: text(origin) }, ...area] : area;
  const summary = [...basics];
  if (profile) {
    const value = profile.planting ? growingMethods.find(option => option.value === p.growingMethod)?.label
      : specific.find(fact => fact.key === profile.summaryKey)?.value;
    summary.push({ label: profile.summaryLabel, value: value || '未说明' });
  }
  return {
    title: profile?.title || '产地溯源', summary, facts: [...basics, ...planting, ...specific], legacyFacts,
    production, photos, photoLabel: profile?.photoLabel || '基地 / 生产实拍图'
  };
}
