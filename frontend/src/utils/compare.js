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
  compareList.value.push(toCompareItem(device))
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
