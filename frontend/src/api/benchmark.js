import http from '../utils/core/http.js'

/** 获取全部 14 张基准测试图表元数据。 */
export function getBenchmarkCharts() {
  return http.get('/benchmarks/charts')
}

/** 获取指定榜单的排行条目（支持按 metric 如 single / multi / 1080p 过滤）。 */
export function getBenchmarkRankings(slug, metric = '') {
  const params = metric ? { metric } : {}
  return http.get(`/benchmarks/charts/${encodeURIComponent(slug)}/rankings`, { params })
}

/** 获取指定曲线图表的可选芯片/设备序列清单。 */
export function getBenchmarkSeries(slug) {
  return http.get(`/benchmarks/charts/${encodeURIComponent(slug)}/series`)
}

/** 按 seriesId 拉取单条清洗后的曲线点位。 */
export function getBenchmarkCurve(seriesId) {
  return http.get(`/benchmarks/curves/${encodeURIComponent(seriesId)}`)
}

/** 批量拉取多条曲线点位（最多 16 条）。 */
export function getBenchmarkCurvesBatch(ids = []) {
  const clean = ids.filter((id) => Number(id) > 0)
  if (!clean.length) return Promise.resolve([])
  return http.get('/benchmarks/curves/batch', { params: { ids: clean.join(',') } })
}

/** 调用后端 BenchmarkCurve 统一执行同功耗（power）或同性能反向多解（score）校验。 */
export function analyzeBenchmarkCurves(ids = [], mode = 'power', value = 0) {
  const clean = ids.filter((id) => Number(id) > 0)
  if (!clean.length) return Promise.resolve(null)
  return http.get('/benchmarks/curves/analyze', {
    params: { ids: clean.join(','), mode, value }
  })
}

/** 获取单个设备的全维度实验室实测档案（benchmark_* + 2026 大横评游戏/电池/影像）。 */
export function getDeviceLabProfile(deviceId) {
  return http.get(`/benchmarks/devices/${encodeURIComponent(deviceId)}`)
}

/** 批量获取多台对比设备的实验室实测档案（最多 4 台）。 */
export function getDeviceLabBatch(deviceIds = []) {
  const clean = deviceIds.filter((id) => Number(id) > 0)
  if (!clean.length) return Promise.resolve([])
  return http.get('/benchmarks/devices/batch', { params: { ids: clean.join(',') } })
}

/** 获取 2026 手机大横评总览数据（游戏帧率功耗、触控音频延迟、国标锁容、前50%均功、影像实验室）。 */
export function getShootoutOverview(params = {}) {
  return http.get('/benchmarks/shootout/overview', { params })
}
