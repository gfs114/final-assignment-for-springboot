import http from '../utils/core/http.js'

export function getBrandTree(category) {
  return http.get('/brands/tree', { params: category ? { category } : {} })
}