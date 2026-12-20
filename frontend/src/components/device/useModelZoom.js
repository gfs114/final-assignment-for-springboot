import { onBeforeUnmount, ref } from 'vue'
import gsap from 'gsap'
import { MathUtils } from 'three'

const MIN_ZOOM = 0.6
const MAX_ZOOM = 3

function pinch(points) {
  const [a, b] = points.values()
  return {
    x: (a.clientX + b.clientX) / 2,
    y: (a.clientY + b.clientY) / 2,
    distance: Math.max(1, Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY))
  }
}

export function useModelZoom(canvas, refresh) {
  const zoom = ref(1)
  const touches = new Map()
  let pendingDrag = null
  let offsetX = 0
  let offsetY = 0
  let zoomTween = null
  let destination = 1

  function stopZoom() {
    zoomTween?.kill()
    zoomTween = null
  }

  onBeforeUnmount(stopZoom)

  function resetZoom() {
    zoom.value = 1
    offsetX = offsetY = 0
    refresh()
  }

  // 连点时在上一次目标倍率上累加，滚轮或双指操作可随时接管。
  function stepZoom(step, reducedMotion) {
    const current = zoomTween ? destination : zoom.value
    stopZoom()
    destination = step ? MathUtils.clamp(Math.round((current + step) * 100) / 100, MIN_ZOOM, MAX_ZOOM) : 1
    const rect = canvas.value.getBoundingClientRect()
    const center = { x: rect.left + rect.width / 2, y: rect.top + rect.height / 2 }
    const state = { scale: zoom.value }
    if (reducedMotion) return zoomAt(destination, center)
    zoomTween = gsap.to(state, {
      scale: destination,
      duration: 0.28,
      ease: 'power2.out',
      onUpdate: () => zoomAt(state.scale, center),
      onComplete: () => { zoomTween = null }
    })
  }

  function zoomAt(scale, from, to = from) {
    const rect = canvas.value.getBoundingClientRect()
    if (!rect.width || !rect.height) return
    const next = MathUtils.clamp(scale, MIN_ZOOM, MAX_ZOOM)
    if (Math.abs(next - 1) < 1e-6) return resetZoom()
    const ratio = next / zoom.value
    // 偏移量以画布宽高为单位。让原来指向的细节跟随光标或双指中点。
    const x = (from.x - rect.left) / rect.width - 0.5
    const y = (from.y - rect.top) / rect.height - 0.5
    offsetX = (offsetX + x) * ratio - x + (from.x - to.x) / rect.width
    offsetY = (offsetY + y) * ratio - y + (from.y - to.y) / rect.height
    zoom.value = next
    refresh()
  }

  function onWheel(event) {
    if (!event.deltaY || event.ctrlKey || event.metaKey) return
    stopZoom()
    event.preventDefault()
    const unit = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? canvas.value.clientHeight : 1
    zoomAt(zoom.value * Math.exp(-event.deltaY * unit * 0.0015), { x: event.clientX, y: event.clientY })
  }

  function applyZoom(camera, widthRatio, heightRatio, closeUp) {
    // 云台升起和收回时有独立特写，特写结束再恢复用户选定的画面。
    camera.zoom = MathUtils.lerp(zoom.value, 1, closeUp)
    // 按机身在画面中的占比限制平移，缩回原始大小时恢复居中。
    const extra = Math.max(0, zoom.value - 1) / 2
    const maxX = Math.min(0.46, widthRatio * extra)
    const maxY = heightRatio * extra
    offsetX = MathUtils.clamp(offsetX, -maxX, maxX)
    offsetY = MathUtils.clamp(offsetY, -maxY, maxY)
    if (offsetX || offsetY) {
      const w = camera.aspect
      camera.setViewOffset(w, 1, offsetX * w * (1 - closeUp), offsetY * (1 - closeUp), w, 1)
    } else {
      camera.clearViewOffset()
    }
  }

  function touchStart(event) {
    stopZoom()
    touches.set(event.pointerId, event)
    // 等待单指真正移动再开始拖动，避免双指落在折页上时中断开合。
    pendingDrag = touches.size === 1 ? event : null
    return touches.size > 1
  }

  function touchMove(event, beginDrag) {
    if (!touches.has(event.pointerId)) return
    const before = touches.size === 2 ? pinch(touches) : null
    touches.set(event.pointerId, event)
    if (before) {
      const after = pinch(touches)
      zoomAt(zoom.value * after.distance / before.distance, before, after)
    } else if (pendingDrag && Math.hypot(event.clientX - pendingDrag.clientX, event.clientY - pendingDrag.clientY) >= 4) {
      beginDrag(pendingDrag)
      pendingDrag = null
    }
  }

  function touchEnd(event) {
    if (event) touches.delete(event.pointerId)
    else touches.clear()
    // 双指变回单指时，等手指全部抬起后再接受新的拖动。
    if (!touches.size) pendingDrag = null
  }

  return { zoom, minZoom: MIN_ZOOM, maxZoom: MAX_ZOOM, stepZoom, applyZoom, onWheel, touchStart, touchMove, touchEnd }
}
