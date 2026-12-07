/**
 * 把用户选择的头像裁成居中的正方形，并缩小为 256 × 256。
 * 在上传前先压缩小图，减少传输与后端磁盘占用；只提交到本项目后端。
 */
export async function prepareAvatar(file) {
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    throw new Error('请选择 JPG、PNG 或 WebP 格式的图片');
  }
  if (!file.size || file.size > 5 * 1024 * 1024) {
    throw new Error('请选择不超过 5MB 的图片');
  }
  // 第一步：把本地文件读成 Data URL，再交给 Image 解码获取真实尺寸。
  const source = await new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(reader.result);
    reader.onerror = () => reject(new Error('图片读取失败，请重新选择'));
    reader.readAsDataURL(file);
  });
  const image = await new Promise((resolve, reject) => {
    const picture = new Image();
    picture.onload = () => resolve(picture);
    picture.onerror = () => reject(new Error('这张图片无法打开，请换一张试试'));
    picture.src = source;
  });
  if (!image.naturalWidth || !image.naturalHeight || image.naturalWidth * image.naturalHeight > 40000000) {
    throw new Error('图片尺寸过大或无法识别，请选择较小的图片');
  }
  // 第二步：用 Canvas 居中裁成正方形并缩小，减少头像上传大小。
  const canvas = document.createElement('canvas');
  canvas.width = 256;
  canvas.height = 256;
  const context = canvas.getContext('2d');
  if (!context) throw new Error('当前浏览器无法处理图片，请换一个浏览器重试');
  const edge = Math.min(image.naturalWidth, image.naturalHeight);
  context.fillStyle = '#fff';
  context.fillRect(0, 0, 256, 256);
  context.drawImage(image, (image.naturalWidth - edge) / 2, (image.naturalHeight - edge) / 2,
    edge, edge, 0, 0, 256, 256);
  return canvas.toDataURL('image/jpeg', 0.86);
}
