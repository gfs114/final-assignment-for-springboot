import http from '../utils/http.js'

export function getDashboard() {
  return http.get('/admin/dashboard')
}

export function getDashboardHot(params) {
  return http.get('/admin/dashboard/hot', { params })
}

export function getPriceDistribution(category) {
  return http.get('/admin/dashboard/price-distribution', { params: { category } })
}

export function getAdminDevice(id) {
  return http.get(`/admin/devices/${id}`)
}

export function createDevice(data) {
  return http.post('/admin/devices', data)
}

export function updateDevice(id, data) {
  return http.put(`/admin/devices/${id}`, data)
}

export function deleteDevice(id) {
  return http.delete(`/admin/devices/${id}`)
}

export function batchDeleteDevices(ids) {
  return http.delete('/admin/devices/batch', { data: { ids } })
}

export function listBrands(params) {
  return http.get('/admin/brands', { params: { pageSize: 100, ...params } })
}

// 后端每页最多返回 100 条，编辑器需要完整品牌集合来推导父子关系。
export async function listAllBrands() {
  const records = []
  for (let pageNum = 1; ; pageNum++) {
    const page = await listBrands({ pageNum, pageSize: 100 })
    const rows = page?.records || []
    records.push(...rows)
    if (!rows.length || records.length >= (page?.total ?? 0)) return records
  }
}

export function createBrand(data) {
  return http.post('/admin/brands', data)
}

export function updateBrand(id, data) {
  return http.put(`/admin/brands/${id}`, data)
}

export function deleteBrand(id) {
  return http.delete(`/admin/brands/${id}`)
}

export function listArticles(params) {
  return http.get('/admin/articles', { params })
}

export function getAdminArticle(id) {
  return http.get(`/admin/articles/${id}`)
}

export function createArticle(data) {
  return http.post('/admin/articles', data)
}

export function updateArticle(id, data) {
  return http.put(`/admin/articles/${id}`, data)
}

export function deleteArticle(id) {
  return http.delete(`/admin/articles/${id}`)
}

export function batchDeleteArticles(ids) {
  return http.delete('/admin/articles/batch', { data: { ids } })
}

export function batchUpdateArticleStatus(ids, status) {
  return http.put('/admin/articles/batch/status', { ids, status })
}

export function reviewArticle(id, data) {
  return http.put(`/admin/articles/${id}/review`, data)
}

export function listArticleReviewLogs(params) {
  return http.get('/admin/articles/review-logs', { params })
}

export function listUsers(params) {
  return http.get('/admin/users', { params })
}

export function updateUserRole(id, role) {
  return http.put(`/admin/users/${id}/role`, { role })
}

export function updateUserStatus(id, status) {
  return http.put(`/admin/users/${id}/status`, { status })
}

export function uploadFile(file) {
  const data = new FormData()
  data.append('file', file)
  return http.post('/admin/files/upload', data, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

export function getCacheStats() {
  return http.get('/admin/cache/stats')
}

export function flushCache() {
  return http.delete('/admin/cache/flush')
}