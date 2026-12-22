import { ElMessage } from 'element-plus'

export const CATEGORY_LIST = [
  { value: 'phones', label: '手机' },
  { value: 'tablets', label: '平板电脑' },
  { value: 'laptops', label: '电脑' },
  { value: 'headphones', label: '耳机' },
  { value: 'mobile-socs', label: '手机处理器' },
  { value: 'cpus', label: '电脑处理器' },
  { value: 'gpus', label: '显卡' }
]

export const CATEGORY_MAP = Object.fromEntries(
  CATEGORY_LIST.map((item) => [item.value, item.label])
)

export const ARTICLE_CATEGORY_MAP = {
  review: '评测',
  news: '资讯',
  guide: '导购'
}

export const ARTICLE_STATUS_MAP = {
  0: { label: '草稿', tagType: 'info' },
  1: { label: '已发布', tagType: 'success' },
  2: { label: '待审核', tagType: 'warning' },
  3: { label: '已退回', tagType: 'danger' }
}

export const BRAND_RELATION_MAP = {
  independent: '独立品牌',
  subbrand: '旗下子品牌',
  subsidiary: '子公司',
  historical_subbrand: '历史子品牌',
  returned_subbrand: '回归子品牌'
}

const assetOrigin = (import.meta.env.VITE_ASSET_ORIGIN || '').replace(/\/+$/, '')

export function normalizeAssetUrl(url) {
  if (!url) return ''
  if (/^(https?:)?\/\//.test(url) || /^(data|blob):/.test(url)) return url
  const path = url.startsWith('/') ? url : `/${url}`
  return assetOrigin ? `${assetOrigin}${path}` : path
}

export const DEVICE_KEYWORD_LIMIT = 50

// 地址栏和历史记录不受输入框长度限制，截断时避免保留半个表情字符。
export function normalizeDeviceKeyword(value) {
  if (typeof value !== 'string') return ''
  return value.trim().slice(0, DEVICE_KEYWORD_LIMIT).replace(/[\uD800-\uDBFF]$/, '')
}

export function formatPrice(price, priceValue) {
  const cleaned = typeof price === 'string' ? price.trim() : ''
  if (cleaned && cleaned !== '暂无报价' && !/^[-\u2014\u2013]+$/.test(cleaned)) {
    const label = cleaned.match(/^[¥￥]?([\d,.]+)元?( *起)?$/)
    if (!label || priceValue == null || Number(label[1].replace(/,/g, '')) === Number(priceValue)) return cleaned
  }
  if (priceValue != null && Number.isFinite(Number(priceValue))) {
    return `¥${Number(priceValue).toLocaleString()}`
  }
  return '暂无报价'
}

export function formatSkuLabel(sku) {
  if (!sku) return ''
  const raw = typeof sku.label === 'string' ? sku.label.trim() : ''
  if (raw) return raw.replace(/\s*\u00b7\s*/g, ' / ')
  const mem = [sku.ram, sku.rom].filter(Boolean).join('+')
  const edition = typeof sku.edition === 'string' ? sku.edition.trim() : ''
  if (edition && mem) return `${edition} / ${mem}`
  return mem || edition
}

export function formatSkuPrimary(sku) {
  if (!sku) return ''
  const mem = [sku.ram, sku.rom].filter(Boolean).join('+')
  if (mem) return mem
  return formatSkuLabel(sku)
}

export function formatDateTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '暂无'
}

export function formatDateShort(value) {
  return value ? String(value).slice(0, 10) : ''
}

export function formatRelativeTime(value) {
  if (!value) return '暂无'
  const date = new Date(value)
  const timestamp = date.getTime()
  if (!Number.isFinite(timestamp)) return String(value).slice(0, 10)
  const diffMs = Date.now() - timestamp
  if (diffMs < 60 * 1000) return '刚刚'
  const minutes = Math.floor(diffMs / (60 * 1000))
  if (minutes < 60) return `${minutes} 分钟前`
  const hours = Math.floor(diffMs / (60 * 60 * 1000))
  if (hours < 24) return `${hours} 小时前`
  const days = Math.floor(diffMs / (24 * 60 * 60 * 1000))
  if (days < 7) return `${days} 天前`
  return formatDateShort(value)
}

export function validateImageFile(file) {
  const extension = file?.name?.split('.').pop()?.toLowerCase()
  const allowed = ['jpg', 'jpeg', 'png', 'webp', 'svg']
  if (!allowed.includes(extension)) {
    ElMessage.error('仅支持 jpg、jpeg、png、webp、svg 格式')
    return false
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.error('图片大小不能超过 10MB')
    return false
  }
  return true
}

// 创作中心端图片上传校验：禁用 SVG 防止用户侧脚本注入，与后端 CreatorFileController 保持一致
export function validateCreatorImageFile(file) {
  const extension = file?.name?.split('.').pop()?.toLowerCase()
  const allowed = ['jpg', 'jpeg', 'png', 'webp']
  if (!allowed.includes(extension)) {
    ElMessage.error('创作中心仅支持 jpg、jpeg、png、webp 格式图片')
    return false
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.error('图片大小不能超过 10MB')
    return false
  }
  return true
}
