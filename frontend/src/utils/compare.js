import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CATEGORY_MAP } from './format.js'

function readCompareList() {
  const value = sessionStorage.getItem('compare_devices')
  if (!value) return []
  try {
    const list = JSON.parse(value)
    return Array.isArray(list) ? list.slice(0, 4) : []
  } catch {
    sessionStorage.removeItem('compare_devices')
    return []
  }
}

export const compareList = ref(readCompareList())
export const compareCategory = computed(() => compareList.value[0]?.category || '')
export const compareIds = computed(() => compareList.value.map((item) => item.id))

function persist() {
  sessionStorage.setItem('compare_devices', JSON.stringify(compareList.value))
}

export function parseCompareIds(value) {
  if (typeof value !== 'string' || !value) return []
  return value
    .split(',')
    .map((item) => item.trim())
    .filter((item) => /^\d+$/.test(item))
    .map((item) => Number(item))
    .filter((item, index, list) => list.indexOf(item) === index)
    .slice(0, 4)
}

// 对比页按地址中的 ids 加载，手动操作和助手卡片都从同一份列表更新地址。
export function syncCompareUrl(router) {
  const route = router.currentRoute.value
  if (route.path !== '/compare') return
  const query = { ...route.query }
  if (compareIds.value.length) query.ids = compareIds.value.join(',')
  else delete query.ids
  return router.replace({ path: route.path, query, hash: route.hash })
}

function toCompareItem(device) {
  return {
    id: device.id,
    slug: device.slug,
    category: device.category,
    name: device.name,
    brand: device.brand,
    image: device.image,
    price: device.price
  }
}

export function isInCompare(id) {
  return compareList.value.some((item) => item.id === id)
}

export function replaceCompareWith(device) {
  compareList.value = [toCompareItem(device)]
  persist()
}

export function addToCompare(device) {
  if (isInCompare(device.id)) return true
  if (compareList.value.length >= 4) {
    ElMessage.warning('最多同时对比 4 台设备')
    return false
  }
  if (compareCategory.value && compareCategory.value !== device.category) {
    const currentLabel = CATEGORY_MAP[compareCategory.value] || compareCategory.value
    const nextLabel = CATEGORY_MAP[device.category] || device.category
    ElMessageBox.confirm(
      `当前对比栏已选【${currentLabel}】，仅支持同品类对比。是否清空并切换为对比【${nextLabel}】的 ${device.name}？`,
      '切换对比品类',
      {
        confirmButtonText: '切换对比',
        cancelButtonText: '取消',
        type: 'info'
      }
    ).then(() => {
      replaceCompareWith(device)
      ElMessage.success(`已切换对比栏为 ${device.name}`)
    }).catch(() => {})
    return false
  }
  return addCompareBatch([device]).length > 0
}

// 先校验整批设备，避免只加入前几台，或清空用户已经选好的其他品类。
export function addCompareBatch(devices) {
  const category = compareCategory.value || devices[0]?.category
  if (!category || devices.some((item) => item.category !== category)) {
    ElMessage.warning('仅支持同品类设备对比')
    return []
  }
  const unique = new Map(devices.map((item) => [item.id, item]))
  const additions = [...unique.values()].filter((item) => !isInCompare(item.id))
  if (!additions.length) {
    ElMessage.info('这些设备已在对比栏中')
    return []
  }
  const start = compareList.value.length
  if (start + additions.length > 4) {
    ElMessage.warning('最多同时对比 4 台设备，请先移除部分设备')
    return []
  }
  compareList.value.push(...additions.map(toCompareItem))
  persist()
  return compareList.value.slice(start)
}

// 按条目引用撤销，手动移除后又重新加入的同款设备也应保留。
export function undoCompareBatch(added) {
  const remaining = compareList.value.filter((item) => !added.includes(item))
  if (remaining.length === compareList.value.length) return false
  compareList.value = remaining
  persist()
  return true
}

export function removeFromCompare(id) {
  compareList.value = compareList.value.filter((item) => item.id !== id)
  persist()
}

export function clearCompare() {
  compareList.value = []
  persist()
}
