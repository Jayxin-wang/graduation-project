/** 按实际容器宽度绘制 SVG，保证手机上的坐标和标签清晰可读。 */
import { ref, onMounted, onBeforeUnmount } from 'vue';
export function useChartWidth() {
  const element = ref(null), width = ref(600);
  let observer;
  onMounted(() => {
    const measure = () => { if (element.value) width.value = Math.max(240, Math.floor(element.value.getBoundingClientRect().width)); };
    measure();
    observer = new ResizeObserver(measure);
    observer.observe(element.value);
  });
  onBeforeUnmount(() => observer?.disconnect());
  return { element, width };
}
