import { ref } from 'vue'

const RECENT_VIEWS_KEY = 'recentViews'
const MAX_RECENT_VIEWS = 10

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

function readRecentViews() {
  try {
    const raw = localStorage.getItem(RECENT_VIEWS_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      localStorage.removeItem(RECENT_VIEWS_KEY)
      return []
    }
    return parsed
      .filter((item) => item && item.id != null && item.slug && item.name)
      .map(toRecentItem)
      .slice(0, MAX_RECENT_VIEWS)
  } catch {
    try {
      localStorage.removeItem(RECENT_VIEWS_KEY)
    } catch {
    }
    return []
  }
}

function persistRecentViews(list) {
  try {
    localStorage.setItem(RECENT_VIEWS_KEY, JSON.stringify(list))
  } catch {
  }
}

export const recentViews = ref(readRecentViews())

export function addRecentView(device) {
  if (!device || device.id == null || !device.slug || !device.name) return
  const item = toRecentItem(device)
  const next = [item, ...recentViews.value.filter((entry) => entry.id !== item.id)].slice(0, MAX_RECENT_VIEWS)
  recentViews.value = next
  persistRecentViews(next)
}

export function clearRecentViews() {
  recentViews.value = []
  try {
    localStorage.removeItem(RECENT_VIEWS_KEY)
  } catch {
  }
}
