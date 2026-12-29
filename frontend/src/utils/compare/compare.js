import { computed, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CATEGORY_MAP } from '../core/format.js'

function readCompareList() {
  const value = sessionStorage.getItem('compare_devices')
  if (!value) return []
  try {
    const list = JSON.parse(value)
    if (!Array.isArray(list)) return []
    // 防御性清洗：若本地缓存混入不同品类或缺少品类字段，仅保留与首台同品类的有效设备
    const valid = list.filter((item) => item && item.id != null && item.category)
    if (!valid.length) return []
    const baseCategory = valid[0].category
    const sanitized = valid.filter((item) => item.category === baseCategory).slice(0, 4)
    if (sanitized.length !== list.length) {
      sessionStorage.setItem('compare_devices', JSON.stringify(sanitized))
    }
    return sanitized
  } catch {
    sessionStorage.removeItem('compare_devices')
    return []
  }
}

export const compareList = ref(readCompareList())
export const compareCategory = computed(() => compareList.value[0]?.category || '')
export const compareCategoryLabel = computed(() => CATEGORY_MAP[compareCategory.value] || compareCategory.value)
export const compareIds = computed(() => compareList.value.map((item) => item.id))

/** 判断指定品类是否与当前对比栏已锁定的品类冲突（参数对比仅支持同品类）。 */
export function isCompareCategoryLocked(category) {
  return Boolean(compareCategory.value && category && compareCategory.value !== category)
}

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
  if (!device?.id || !device?.category) {
    ElMessage.warning('设备品类信息缺失，无法加入对比')
    return false
  }
  if (isInCompare(device.id)) return true
  if (compareList.value.length >= 4) {
    ElMessage.warning('最多同时对比 4 台设备')
    return false
  }
  if (compareCategory.value && compareCategory.value !== device.category) {
    const currentLabel = CATEGORY_MAP[compareCategory.value] || compareCategory.value
    const nextLabel = CATEGORY_MAP[device.category] || device.category
    ElMessageBox.confirm(
      `参数对比仅支持同品类设备。当前对比栏已锁定【${currentLabel}】，无法加入【${nextLabel}】的 ${device.name}。是否清空当前对比栏并改比【${nextLabel}】？`,
      '仅支持同品类对比',
      {
        confirmButtonText: `清空并改比${nextLabel}`,
        cancelButtonText: '保持当前',
        type: 'warning'
      }
    ).then(() => {
      replaceCompareWith(device)
      ElMessage.success(`已切换对比品类为【${nextLabel}】并加入 ${device.name}`)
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
