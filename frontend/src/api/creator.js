import http from '../utils/core/http.js'

// 创作中心接口（全站登录用户均可访问，后端校验本人稿件归属与状态机）
export function getCreatorStats() {
  return http.get('/creator/stats')
}

export function listCreatorArticles(params) {
  return http.get('/creator/articles', { params })
}

export function getCreatorArticle(id) {
  return http.get(`/creator/articles/${id}`)
}

export function createCreatorArticle(data) {
  return http.post('/creator/articles', data)
}

export function updateCreatorArticle(id, data) {
  return http.put(`/creator/articles/${id}`, data)
}

export function submitCreatorArticle(id) {
  return http.put(`/creator/articles/${id}/submit`)
}

export function withdrawCreatorArticle(id) {
  return http.put(`/creator/articles/${id}/withdraw`)
}

export function unpublishCreatorArticle(id) {
  return http.put(`/creator/articles/${id}/unpublish`)
}

export function deleteCreatorArticle(id) {
  return http.delete(`/creator/articles/${id}`)
}

export function uploadCreatorImage(file) {
  const data = new FormData()
  data.append('file', file)
  return http.post('/creator/files/upload', data, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}
