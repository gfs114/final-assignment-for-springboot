import http from '../utils/core/http.js'

export function getCorrectionFields(deviceId) {
  return http.get(`/user/corrections/fields/${deviceId}`)
}

export function submitCorrection(data) {
  return http.post('/user/corrections', data)
}

export function pageCorrections(params) {
  return http.get('/user/corrections', { params })
}

export function withdrawCorrection(id) {
  return http.put(`/user/corrections/${id}/withdraw`)
}

export function pageReviewQueue(params) {
  return http.get('/admin/corrections', { params })
}

export function pageReviewLogs(params) {
  return http.get('/admin/corrections/logs', { params })
}

export function reviewCorrection(id, data) {
  return http.put(`/admin/corrections/${id}/review`, data)
}
