import axios from 'axios'

const http = axios.create({
  baseURL: '/api/',
  timeout: 10000
})

http.interceptors.request.use(
  (config) => {
    const token = sessionStorage.getItem('Authorization')
    if (token) {
      config.headers['Authorization'] = `Bearer ${token}`
    }
    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

http.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response && error.response.status === 401) {
      sessionStorage.removeItem('Authorization')
    }
    return Promise.reject(error)
  }
)

export default http
