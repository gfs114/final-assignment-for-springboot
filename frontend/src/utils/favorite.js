import { reactive } from 'vue'

const favoritedIds = reactive(new Set())
const unfavoritedIds = reactive(new Set())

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

export function clearFavoriteCache() {
  favoritedIds.clear()
  unfavoritedIds.clear()
}
