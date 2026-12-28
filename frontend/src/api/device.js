import http from '../utils/http.js'

export function getCategoryStats() {
  return http.get('/devices/stats/categories')
}

export function pageDevices(query, config = {}) {
  return http.post('/devices/page', query, config)
}

export function getHotDevices(params) {
  return http.get('/devices/hot', { params })
}

export function getDeviceBySlug(slug) {
  return http.get(`/devices/${encodeURIComponent(slug)}`, { silent404: true })
}

export function getDeviceById(id) {
  return http.get(`/devices/id/${id}`)
}

export function compareDevices(ids, options = {}) {
  const params = { ids: Array.isArray(ids) ? ids.join(',') : ids }
  if (options.includeDetail) params.includeDetail = true
  return http.get('/devices/compare', { params })
}