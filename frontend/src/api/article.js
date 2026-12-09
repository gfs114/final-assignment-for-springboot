import http from '../utils/http.js'

export function pageArticles(params, config = {}) {
  return http.get('/articles', { params, ...config })
}

export function getArticleDetail(id, config = {}) {
  return http.get(`/articles/${id}`, config)
}