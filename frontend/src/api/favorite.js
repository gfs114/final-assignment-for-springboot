import http from '../utils/http.js'

export function pageFavorites(params) {
  return http.get('/user/favorites', { params })
}

export function listFavoriteIds() {
  return http.get('/user/favorites/ids')
}

export function checkFavorite(deviceId) {
  return http.get(`/user/favorites/check/${deviceId}`)
}

export function addFavorite(deviceId) {
  return http.post(`/user/favorites/${deviceId}`)
}

export function removeFavorite(deviceId) {
  return http.delete(`/user/favorites/${deviceId}`)
}