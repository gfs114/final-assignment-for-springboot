import { reactive } from 'vue'
import { listFavoriteIds } from '../api/favorite.js'

const favoritedIds = reactive(new Set())
const unfavoritedIds = reactive(new Set())

let hydrated = false
let loadingPromise = null
let sessionVersion = 0

// 合并本次会话内的即时操作状态与接口返回的 favorited 字段，避免列表刷新后星标回退为空心
export function resolveFavorited(device) {
  const id = Number(device?.id)
  if (Number.isFinite(id)) {
    if (favoritedIds.has(id)) return true
    if (unfavoritedIds.has(id)) return false
  }
  if (typeof device?.favorited === 'boolean') return device.favorited
  return false
}

export function setCachedFavorite(deviceId, favorited) {
  const id = Number(deviceId)
  if (!Number.isFinite(id)) return
  if (favorited) {
    unfavoritedIds.delete(id)
    favoritedIds.add(id)
  } else {
    favoritedIds.delete(id)
    unfavoritedIds.add(id)
  }
}

// 已登录会话启动时一次性拉取全部收藏 ID，兼容未带 favorited 的缓存子列表与最近浏览卡片
export function ensureFavoritesLoaded() {
  if (hydrated) return Promise.resolve()
  if (loadingPromise) return loadingPromise
  const version = sessionVersion
  loadingPromise = listFavoriteIds()
    .then((ids) => {
      if (version !== sessionVersion) return
      if (Array.isArray(ids)) {
        for (const rawId of ids) {
          const id = Number(rawId)
          if (Number.isFinite(id) && !unfavoritedIds.has(id)) {
            favoritedIds.add(id)
          }
        }
      }
      hydrated = true
    })
    .catch(() => {
    })
    .finally(() => {
      if (version === sessionVersion) {
        loadingPromise = null
      }
    })
  return loadingPromise
}

export function clearFavoriteCache() {
  sessionVersion += 1
  hydrated = false
  loadingPromise = null
  favoritedIds.clear()
  unfavoritedIds.clear()
}
