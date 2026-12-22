<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { addFavorite, removeFavorite } from '../../api/favorite.js'
import { isLoggedIn } from '../../utils/auth.js'
import { addCompareBatch, compareIds, parseCompareIds, syncCompareUrl, undoCompareBatch } from '../../utils/compare.js'
import { getFavoriteMutationVersion, setCachedFavorite } from '../../utils/favorite.js'

const props = defineProps({
  action: {
    type: Object,
    required: true
  }
})

const emit = defineEmits(['close-drawer'])

const route = useRoute()
const router = useRouter()

// 状态机：pending -> executed（支持撤销）/ settled（服务端已处于目标状态，无需撤销）/ undone / skipped / cancelled
const status = ref('pending')
const busy = ref(false)
const snapshot = ref(null)

// 打开分享链接时，对比页可能还在请求数据，不能用上个页面的列表覆盖链接。
function compareReady() {
  if (route.path !== '/compare' || !route.query.ids) return true
  if (parseCompareIds(route.query.ids).join(',') === compareIds.value.join(',')) return true
  ElMessage.info('对比列表尚未同步，请在加载成功后重试')
  return false
}

async function confirmAction() {
  if (busy.value) return
  const act = props.action
  const devices = act.devices || []
  if (!devices.length) return

  if (act.requiresLogin && !isLoggedIn.value) {
    ElMessage.info('该操作需要先登录账号')
    emit('close-drawer')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }

  busy.value = true
  try {
    const first = devices[0]
    if (act.actionType === 'FAVORITE_DEVICE') {
      // 直接以服务端原子返回的 changed / favoriteId / version 判定归属，避免预查与提交之间的竞态误判。
      const result = await addFavorite(first.id)
      const favorited = Boolean(result?.favorited)
      if (!result?.changed) {
        setCachedFavorite(first.id, favorited, { notify: false })
        snapshot.value = null
        status.value = 'settled'
        ElMessage.info(`${first.name} 已在收藏列表中`)
        return
      }
      setCachedFavorite(first.id, true)
      snapshot.value = {
        type: 'favorite',
        deviceId: first.id,
        favoriteId: result?.favoriteId ?? null,
        version: result?.version ?? null,
        expectedLocalVersion: getFavoriteMutationVersion(first.id)
      }
      ElMessage.success(`已收藏 ${first.name}`)
      status.value = 'executed'
    } else if (act.actionType === 'UNFAVORITE_DEVICE') {
      const result = await removeFavorite(first.id)
      const favorited = Boolean(result?.favorited)
      if (!result?.changed) {
        setCachedFavorite(first.id, favorited, { notify: false })
        snapshot.value = null
        status.value = 'settled'
        ElMessage.info(result?.conflict ? '该设备收藏状态已在其他页面变更' : `${first.name} 当前未收藏`)
        return
      }
      setCachedFavorite(first.id, false)
      snapshot.value = {
        type: 'unfavorite',
        deviceId: first.id,
        version: result?.version ?? null,
        expectedLocalVersion: getFavoriteMutationVersion(first.id)
      }
      ElMessage.success(`已取消收藏 ${first.name}`)
      status.value = 'executed'
    } else if (act.actionType === 'ADD_TO_COMPARE') {
      if (!compareReady()) return
      const added = addCompareBatch(devices)
      if (!added.length) return
      snapshot.value = { type: 'compare', added }
      await syncCompareUrl(router)
      ElMessage.success(`已加入 ${added.length} 台设备（当前 ${compareIds.value.length} / 4）`)
      status.value = 'executed'
    } else if (act.actionType === 'OPEN_CORRECTION') {
      snapshot.value = { type: 'navigate', previousPath: route.fullPath }
      status.value = 'executed'
      emit('close-drawer')
      router.push({ path: `/device/${first.slug}`, query: { openCorrection: '1' } })
    } else if (act.actionType === 'NAVIGATE_DEVICE') {
      snapshot.value = { type: 'navigate', previousPath: route.fullPath }
      status.value = 'executed'
      emit('close-drawer')
      router.push(`/device/${first.slug}`)
    }
  } catch {
    // 业务接口错误已由全局拦截器提示
  } finally {
    busy.value = false
  }
}

// 撤销前同时校验本页操作版本与后端主键/业务版本号（双向 CAS），冲突或缺失关键标识时拒绝改写并标记为已跳过。
async function undoAction() {
  if (busy.value || status.value !== 'executed' || !snapshot.value) return
  busy.value = true
  try {
    const snap = snapshot.value
    if (snap.type === 'favorite' || snap.type === 'unfavorite') {
      if (getFavoriteMutationVersion(snap.deviceId) !== snap.expectedLocalVersion) {
        ElMessage.info('该设备收藏状态已被手动修改，已跳过旧操作撤销')
        status.value = 'skipped'
        return
      }
      if (snap.type === 'favorite') {
        if (snap.favoriteId == null) {
          ElMessage.info('缺少有效收藏记录标识，已跳过撤销')
          status.value = 'skipped'
          return
        }
        const params = { expectedFavoriteId: snap.favoriteId }
        if (snap.version != null) params.expectedVersion = snap.version
        const result = await removeFavorite(snap.deviceId, params)
        if (result?.conflict || !result?.changed) {
          setCachedFavorite(snap.deviceId, Boolean(result?.favorited), { notify: false })
          ElMessage.info(result?.favorited ? '该设备收藏状态已在其他页面修改，已跳过旧操作撤销' : '该设备已不在收藏列表中，已跳过撤销')
          status.value = 'skipped'
          return
        }
        setCachedFavorite(snap.deviceId, false)
        ElMessage.success('已撤销收藏操作')
        status.value = 'undone'
      } else {
        if (snap.version == null) {
          ElMessage.info('缺少有效收藏版本标识，已跳过撤销')
          status.value = 'skipped'
          return
        }
        const result = await addFavorite(snap.deviceId, { onlyIfAbsent: true, expectedVersion: snap.version })
        if (result?.conflict || !result?.changed) {
          setCachedFavorite(snap.deviceId, Boolean(result?.favorited), { notify: false })
          ElMessage.info('该设备收藏状态已在其他页面修改，已跳过旧操作撤销')
          status.value = 'skipped'
          return
        }
        setCachedFavorite(snap.deviceId, true)
        ElMessage.success('已恢复收藏状态')
        status.value = 'undone'
      }
    } else if (snap.type === 'compare') {
      if (!compareReady()) return
      if (undoCompareBatch(snap.added)) {
        await syncCompareUrl(router)
        ElMessage.success('已撤销本次加入对比的设备')
        status.value = 'undone'
      } else {
        ElMessage.info('本次加入的设备已移除，已跳过撤销')
        status.value = 'skipped'
      }
    } else if (snap.type === 'navigate' && snap.previousPath) {
      status.value = 'undone'
      router.push(snap.previousPath)
    }
  } catch {
  } finally {
    busy.value = false
  }
}

function cancelAction() {
  if (busy.value) return
  status.value = 'cancelled'
}
</script>

<template>
  <div class="ai-action-card" :class="`is-${status}`">
    <div class="ai-action-head">
      <strong class="ai-action-title">{{ action.title }}</strong>
      <el-tag v-if="status === 'executed'" size="small" type="success" effect="plain">已执行</el-tag>
      <el-tag v-else-if="status === 'settled'" size="small" type="info" effect="plain">无需变更</el-tag>
      <el-tag v-else-if="status === 'undone'" size="small" type="info" effect="plain">已撤销</el-tag>
      <el-tag v-else-if="status === 'skipped'" size="small" type="warning" effect="plain">已跳过</el-tag>
      <el-tag v-else-if="status === 'cancelled'" size="small" type="info" effect="plain">已取消</el-tag>
    </div>

    <div class="ai-action-devices">
      <span v-for="dev in action.devices" :key="dev.id" class="ai-action-chip">{{ dev.name }}</span>
    </div>

    <div class="ai-action-buttons">
      <template v-if="status === 'pending' || status === 'undone'">
        <button
          type="button"
          class="primary-action action-btn"
          :disabled="busy"
          @click="confirmAction"
        >{{ status === 'undone' ? '重新执行' : '确认执行' }}</button>
        <button
          v-if="status === 'pending'"
          type="button"
          class="secondary-action action-btn"
          :disabled="busy"
          @click="cancelAction"
        >取消</button>
      </template>

      <template v-else-if="status === 'executed'">
        <button
          type="button"
          class="secondary-action action-btn undo-btn"
          :disabled="busy"
          @click="undoAction"
        >{{ snapshot?.type === 'navigate' ? '返回原页面' : '撤销' }}</button>
      </template>
    </div>
  </div>
</template>

<style scoped>
.ai-action-card {
  display: grid;
  gap: 0.5rem;
  margin-block-start: 0.625rem;
  padding: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
}

.ai-action-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.ai-action-title {
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
}

.ai-action-devices {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem;
}

.ai-action-chip {
  padding: 0.15rem 0.5rem;
  border-radius: 999px;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-size: var(--text-xs);
}

.ai-action-buttons {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-block-start: 0.125rem;
}

.action-btn {
  min-block-size: 2rem;
  padding: 0.25rem 0.75rem;
  font-size: var(--text-xs);
}

.undo-btn {
  border-color: var(--color-primary);
  color: var(--color-primary-ink);
}
</style>
