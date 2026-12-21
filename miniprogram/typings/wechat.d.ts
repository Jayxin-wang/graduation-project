type AssistantProduct = { id: string; name: string };
type AppState = { globalData: { assistantProduct?: AssistantProduct; showAllProducts?: boolean } };
type TapEvent = WechatMiniprogram.TouchEvent<never, never, Record<string, string>>;
type InputEvent = WechatMiniprogram.Input;
type ProductEvent = WechatMiniprogram.CustomEvent<{ id: string }>;
