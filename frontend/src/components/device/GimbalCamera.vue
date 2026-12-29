<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { Close } from '@element-plus/icons-vue'
import { createGimbalOrientation } from '../../utils/annual/gimbalOrientation.js'

const props = defineProps({ selfie: Boolean })
const emit = defineEmits(['close', 'facing', 'orientation'])
const video = ref(null)
const ready = ref(false)
const error = ref('')
const photo = ref('')
const processing = ref(false)
const facing = ref('')
const opposite = ref(null)
const switching = ref(false)
const notice = ref('')
let stream = null
let deviceId = ''
let filename = ''
let requestId = 0
let scanId = 0
let sensorTimer = null
const needsPermission = ref(typeof window.DeviceOrientationEvent?.requestPermission === 'function')
const canReset = ref(false)
const noOrientation = ref(false)
const orientation = createGimbalOrientation((pitch, yaw, roll) => {
  if (!ready.value) return
  noOrientation.value = false
  canReset.value = true
  emit('orientation', pitch, yaw, roll)
})

async function enableFollow() {
  const current = requestId
  try {
    // 需要单独授权的浏览器必须在用户点击时发起请求。
    const permission = await window.DeviceOrientationEvent.requestPermission()
    if (current !== requestId) return
    if (permission === 'granted') {
      needsPermission.value = false
      notice.value = ''
      orientation.listen(true)
      sensorTimer = window.setTimeout(() => {
        if (!canReset.value) noOrientation.value = true
      }, 2500)
      return
    }
  } catch {
    if (current !== requestId) return
  }
  notice.value = '未获得方向权限，仍可拍照'
}

// 同一侧可能有广角、长焦等多个镜头，不能通过摄像头数量判断是否支持翻转。
function cameraSide(device) {
  const mode = device?.getSettings?.().facingMode
  if (mode === 'user' || mode === 'environment') return mode
  try {
    const modes = device?.getCapabilities?.().facingMode
    if (modes?.length === 1 && ['user', 'environment'].includes(modes[0])) return modes[0]
  } catch {
    // 个别浏览器只允许读取当前视频轨道的能力，继续用设备名称识别。
  }
  const label = device?.label || ''
  if (/\b(front|user|facetime|selfie)\b|前置|前摄|前鏡頭/i.test(label)) return 'user'
  if (/\b(back|rear|environment|world)\b|后置|後置|后摄|後鏡頭/i.test(label)) return 'environment'
  return ''
}

async function detectCameras() {
  const scan = ++scanId
  opposite.value = null
  if (!ready.value || !navigator.mediaDevices.enumerateDevices) return
  const devices = await navigator.mediaDevices.enumerateDevices().catch(() => [])
  if (scan !== scanId || !ready.value) return
  const inputs = devices.filter(d => d.kind === 'videoinput' && d.deviceId)
  const active = inputs.find(d => d.deviceId === deviceId)
  const side = cameraSide(stream.getVideoTracks()[0]) || cameraSide(active)
  if (!side) return
  if (side !== facing.value) {
    facing.value = side
    emit('facing', side === 'user')
  }
  if (!active) return
  const target = side === 'user' ? 'environment' : 'user'
  const other = inputs.find(d => d.deviceId !== deviceId && cameraSide(d) === target)
  if (other) opposite.value = { id: other.deviceId, side: target }
}

function stopCamera() {
  window.clearTimeout(sensorTimer)
  orientation.stop()
  requestId++
  scanId++
  opposite.value = null
  ready.value = false
  stream?.getTracks().forEach(track => track.stop())
  stream = null
  if (video.value) video.value.srcObject = null
}

function clearPhoto() {
  if (photo.value) URL.revokeObjectURL(photo.value)
  photo.value = ''
}

function fail(message) {
  stopCamera()
  error.value = message
}

async function startCamera(id = '', targetSide = '') {
  const previousId = deviceId
  stopCamera()
  clearPhoto()
  error.value = ''
  switching.value = Boolean(targetSide)
  notice.value = ''
  if (!window.isSecureContext) {
    error.value = '请通过 HTTPS 或 localhost 打开页面后拍照。'
    return
  }
  if (!navigator.mediaDevices?.getUserMedia) {
    error.value = '当前浏览器不支持相机，请用系统浏览器打开。'
    return
  }
  const current = requestId
  const source = id
    ? { deviceId: { exact: id } }
    : { facingMode: { ideal: props.selfie ? 'user' : 'environment' } }
  try {
    const input = await navigator.mediaDevices.getUserMedia({
      video: { ...source, width: { ideal: 1920 }, height: { ideal: 1080 } },
      audio: false
    })
    // 权限弹窗可能比取景框停留更久，过期请求不能重新开启摄像头。
    if (current !== requestId || document.hidden) {
      input.getTracks().forEach(track => track.stop())
      if (current === requestId) fail('页面已离开前台，请重新开启相机。')
      return
    }
    stream = input
    const [track] = input.getVideoTracks()
    const actualId = track.getSettings().deviceId || id
    const actualSide = cameraSide(track)
    if (targetSide && (actualId !== id || (actualSide && actualSide !== targetSide))) {
      throw new Error('镜头方向不匹配')
    }
    track.onended = () => {
      if (current === requestId) fail('摄像头已断开，请检查设备后重试。')
    }
    video.value.srcObject = input
    await video.value.play()
    if (current !== requestId) return
    deviceId = actualId
    switching.value = false
    ready.value = true
    orientation.listen(!needsPermission.value)
    // 真实取景就绪后再转动模型，避免设备切换失败时云台朝向错误。
    facing.value = actualSide || targetSide
    if (facing.value) emit('facing', facing.value === 'user')
    detectCameras()
  } catch (err) {
    if (current !== requestId) return
    if (targetSide && previousId && err.name !== 'NotAllowedError' && !document.hidden) {
      startCamera(previousId)
      notice.value = '切换失败，已尝试恢复原镜头'
      return
    }
    const messages = {
      NotAllowedError: '未获得摄像头权限，请在浏览器的网站设置中允许访问后重试。',
      NotFoundError: '没有找到摄像头，请连接设备后重试。',
      NotReadableError: '摄像头无法使用，请检查是否被其他应用占用。'
    }
    fail(messages[err.name] || '无法打开摄像头，请检查设备和浏览器权限。')
  }
}

function switchCamera() {
  if (ready.value && opposite.value) startCamera(opposite.value.id, opposite.value.side)
}

function capture() {
  const frame = video.value
  if (!ready.value || !frame.videoWidth || !frame.videoHeight) return
  // 按视频原始尺寸截取完整画面，拍完立即释放摄像头。照片只在本页生成。
  const canvas = document.createElement('canvas')
  canvas.width = frame.videoWidth
  canvas.height = frame.videoHeight
  const context = canvas.getContext('2d')
  if (!context) return fail('无法生成照片，请重试。')
  context.drawImage(frame, 0, 0)
  processing.value = true
  stopCamera()
  const current = requestId
  canvas.toBlob(blob => {
    if (current !== requestId) return
    processing.value = false
    if (!blob) return fail('照片生成失败，请重试。')
    filename = 'Robot-Phone-' + Date.now() + '.jpg'
    photo.value = URL.createObjectURL(blob)
  }, 'image/jpeg', 0.95)
}

function onVisibilityChange() {
  if (document.hidden && stream) fail('页面已离开前台，摄像头已关闭。')
}

onMounted(() => {
  document.addEventListener('visibilitychange', onVisibilityChange)
  navigator.mediaDevices?.addEventListener?.('devicechange', detectCameras)
  startCamera()
})

onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', onVisibilityChange)
  navigator.mediaDevices?.removeEventListener?.('devicechange', detectCameras)
  stopCamera()
  clearPhoto()
})
</script>

<template>
  <div class="phone-screen">
    <div class="camera-bar">
      <button type="button" aria-label="关闭相机" autofocus @click="emit('close')">
        <Close aria-hidden="true" />
      </button>
      <span>{{ photo ? '照片预览' : '云台相机' }}</span>
      <button
        v-if="ready && (needsPermission || canReset)"
        type="button"
        class="follow"
        :title="needsPermission ? '允许云台跟随设备转动' : '以当前握姿为基准'"
        @click="needsPermission ? enableFollow() : orientation.reset()"
      >{{ needsPermission ? '跟随' : '回正' }}</button>
      <i v-else-if="ready" class="live" aria-hidden="true"></i>
    </div>
    <div class="viewfinder">
      <video v-show="ready" ref="video" muted playsinline aria-label="实时取景"></video>
      <img v-if="photo" :src="photo" alt="刚拍摄的照片">
      <p v-else-if="!ready" role="status">
        {{ error || (processing ? '正在生成照片…' : switching ? '正在切换镜头…' : '正在打开摄像头，请允许浏览器访问。') }}
      </p>
    </div>
    <div class="camera-actions">
      <template v-if="photo">
        <button type="button" @click="startCamera(deviceId)">重拍</button>
        <a :href="photo" :download="filename">保存照片</a>
      </template>
      <button v-else-if="error" type="button" @click="startCamera()">重试</button>
      <template v-else>
        <span class="mode">{{ opposite ? (facing === 'user' ? '前置' : '后置') : '照片' }}</span>
        <button type="button" class="shutter" :disabled="!ready" aria-label="拍摄照片" @click="capture"></button>
        <button
          v-if="ready && opposite"
          type="button"
          class="switch-camera"
          aria-label="翻转云台"
          :title="facing === 'user' ? '切换到后置摄像头' : '切换到前置摄像头'"
          @click="switchCamera"
        >
          <svg viewBox="0 0 48 48" aria-hidden="true" fill="none" stroke="currentColor" stroke-linejoin="round" stroke-linecap="round">
            <path d="M4 18.5A20.8 20.8 0 0 1 41.6 13 M44 29.5A20.8 20.8 0 0 1 6.4 35" stroke-width="2.9" />
            <path d="M40.8 10.4 44 18.5 36.6 14.7Z M7.2 37.6 4 29.5 11.4 33.3Z" fill="currentColor" stroke-width="1.8" />
          </svg>
        </button>
      </template>
    </div>
    <p class="camera-note" role="status">
      {{ ready && notice ? notice : ready && noOrientation ? '未收到方向数据，仍可拍照' : '照片仅保存在本机' }}
    </p>
  </div>
</template>

<style scoped>
.phone-screen {
  position: absolute;
  z-index: 1;
  left: var(--screen-left);
  top: var(--screen-top);
  width: var(--screen-width);
  aspect-ratio: 68.66 / 147.23;
  border-radius: 12.67% / 5.91%;
  overflow: hidden;
  container-type: inline-size;
  display: grid;
  grid-template-rows: 16% 55% 22% 7%;
  color: #eaf8ff;
  background: #101014;
  text-align: center;
  user-select: none;
}

.phone-screen::before, .phone-screen::after {
  content: '';
  position: absolute;
  left: 50%;
  transform: translateX(-50%);
  pointer-events: none;
}

.phone-screen::before {
  top: 1.8%;
  width: 4.65%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: #020204;
  box-shadow: 0 0 0 1px #ffffff0c;
}

.phone-screen::after {
  bottom: 1.1%;
  width: 32%;
  height: 0.6%;
  background: #eee;
  border-radius: 10px;
}

.camera-bar, .camera-actions, .phone-screen button, .phone-screen a {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4cqw;
}

.camera-bar {
  position: relative;
  padding-top: 9cqw;
  font-size: clamp(11px, 5.1cqw, 18px);
  font-weight: 600;
}

.phone-screen button, .phone-screen a {
  box-sizing: border-box;
  padding: 4cqw 6cqw;
  border: 0;
  border-radius: 999px;
  font: inherit;
  font-size: clamp(11px, 4.9cqw, 17px);
  text-decoration: none;
  cursor: pointer;
  color: #eaf8ff;
  background: #ffffff1a;
  white-space: nowrap;
}

.phone-screen svg {
  width: 7cqw;
  height: 7cqw;
}

.camera-bar button, .phone-screen .switch-camera {
  position: absolute;
  width: 15cqw;
  height: 15cqw;
  padding: 0;
}

.camera-bar button {
  left: 6cqw;
}

.camera-bar .follow {
  left: auto;
  right: 6cqw;
  width: 19cqw;
  font-size: clamp(10px, 4.5cqw, 16px);
}

.live {
  position: absolute;
  right: 10cqw;
  width: 2.5cqw;
  aspect-ratio: 1;
  border-radius: 50%;
  background: #61da9a;
}

.viewfinder {
  display: grid;
  place-items: center;
  grid-template-rows: minmax(0, 1fr);
  background: #050507;
}

.viewfinder video, .viewfinder img {
  width: 100%;
  height: 100%;
  min-height: 0;
  min-width: 0;
  object-fit: contain;
}

.viewfinder p {
  margin: 0 8cqw;
  font-size: clamp(11px, 5cqw, 17px);
  line-height: 1.65;
}

.camera-actions {
  position: relative;
  padding-top: 7cqw;
}

.mode {
  position: absolute;
  top: 3cqw;
  font-size: 4.5cqw;
  color: #9fdcff;
}

.phone-screen a, .phone-screen .shutter {
  background: white;
  color: #14384a;
}

.phone-screen .shutter {
  width: 23cqw;
  height: 23cqw;
  padding: 0;
  border: 1.3cqw solid #101014;
  outline: 0.75cqw solid white;
}

.phone-screen .shutter:focus-visible {
  box-shadow: 0 0 0 1.8cqw #72baff;
}

.phone-screen .shutter:disabled {
  opacity: 0.3;
  cursor: wait;
}

.phone-screen .switch-camera {
  right: 8cqw;
  width: 17cqw;
  height: 17cqw;
  background: #282828;
  border-radius: 50%;
}

.switch-camera svg {
  width: 52%;
  height: 52%;
}

.switch-camera:active {
  background: #3b3b3b;
}

.camera-note {
  margin: 0;
  color: #9fc9df;
  font-size: clamp(9px, 4cqw, 14px);
}
</style>
