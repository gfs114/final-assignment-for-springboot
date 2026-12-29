import { computed, ref, watch } from 'vue'
import { authState } from '../core/auth.js'

const LEGACY_RECENT_VIEWS_KEY = 'recentViews'
const RECENT_VIEWS_PREFIX = 'recentViews:'
const MAX_RECENT_VIEWS = 10

// 按登录账号隔离浏览记录存储键，避免同一浏览器切换账号后看到上一账号的浏览历史
const storageKey = computed(() => {
  const info = authState.value.userInfo
  if (authState.value.token && info) {
    const accountId = info.userId ?? info.username
    if (accountId != null && String(accountId).trim()) {
      return `${RECENT_VIEWS_PREFIX}user:${accountId}`
    }
  }
  return `${RECENT_VIEWS_PREFIX}guest`
})

function toRecentItem(device) {
  return {
    id: device.id,
    slug: device.slug,
    name: device.name,
    brand: device.brand,
    image: device.image,
    price: device.price,
    priceValue: device.priceValue,
    released: device.released,
    category: device.category
  }
}

function readRecentViews(key) {
  const raw = localStorage.getItem(key)
  if (!raw) return []
  try {
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      localStorage.removeItem(key)
      return []
    }
    return parsed
      .filter((item) => item && item.id != null && item.slug && item.name)
      .map(toRecentItem)
      .slice(0, MAX_RECENT_VIEWS)
  } catch {
    localStorage.removeItem(key)
    return []
  }
}

function persistRecentViews(key, list) {
  localStorage.setItem(key, JSON.stringify(list))
}

// 清理旧版未隔离账号的共享键，防止历史遗留数据串号
localStorage.removeItem(LEGACY_RECENT_VIEWS_KEY)

export const recentViews = ref(readRecentViews(storageKey.value))

watch(storageKey, (nextKey) => {
  recentViews.value = readRecentViews(nextKey)
})

export function addRecentView(device) {
  if (!device || device.id == null || !device.slug || !device.name) return
  const item = toRecentItem(device)
  const next = [item, ...recentViews.value.filter((entry) => entry.id !== item.id)].slice(0, MAX_RECENT_VIEWS)
  recentViews.value = next
  persistRecentViews(storageKey.value, next)
}

export function clearRecentViews() {
  recentViews.value = []
  localStorage.removeItem(storageKey.value)
}
