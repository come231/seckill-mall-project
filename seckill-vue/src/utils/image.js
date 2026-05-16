/**
 * 商品图：外链不可用时（如 picsum 被墙、历史 Windows 路径）回退到本地静态资源。
 * 图片位于 src/static/images，通过 import.meta.url 打包为可访问 URL。
 */
const FALLBACK = new URL('../static/images/show.jpg', import.meta.url).href

const BY_PRODUCT_ID = {
  7: new URL('../static/images/iphone.jpg', import.meta.url).href,
  8: new URL('../static/images/huawei.png', import.meta.url).href,
  9: new URL('../static/images/xiaomi.png', import.meta.url).href,
  10: new URL('../static/images/sound.jpg', import.meta.url).href,
  11: new URL('../static/images/jianpan.jpg', import.meta.url).href,
  12: new URL('../static/images/show.jpg', import.meta.url).href,
}

export function resolveProductImage(src, productId) {
  const fb = (productId != null && BY_PRODUCT_ID[Number(productId)]) || FALLBACK
  if (src == null || typeof src !== 'string') return fb
  const s = src.trim()
  if (!s) return fb
  if (/^https?:\/\//i.test(s)) return s
  if (s.startsWith('//')) return `https:${s}`
  if (/^[a-zA-Z]:\\/.test(s) || s.includes('\\Users\\') || s.includes('\\\\')) return fb
  if (s.startsWith('/')) return s
  return fb
}

export function onProductImgError(e, productId) {
  const fb = (productId != null && BY_PRODUCT_ID[Number(productId)]) || FALLBACK
  if (e?.target && e.target.src !== fb) {
    e.target.src = fb
  }
}
