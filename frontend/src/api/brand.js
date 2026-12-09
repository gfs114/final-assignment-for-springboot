import http from '../utils/http.js'

export function getBrandTree(category) {
  return http.get('/brands/tree', { params: category ? { category } : {} })
}