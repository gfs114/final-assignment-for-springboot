import http from '../utils/core/http.js'

export function pageFavorites(params) {
  return http.get('/user/favorites', { params })
}

export function listFavoriteIds() {
  return http.get('/user/favorites/ids')
}

export function checkFavorite(deviceId) {
  return http.get(`/user/favorites/check/${deviceId}`)
}

export function addFavorite(deviceId, params) {
  return http.post(`/user/favorites/${deviceId}`, null, { params })
}

export function removeFavorite(deviceId, params) {
  return http.delete(`/user/favorites/${deviceId}`, { params })
}
