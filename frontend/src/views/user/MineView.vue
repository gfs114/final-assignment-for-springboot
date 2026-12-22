<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Edit, EditPen, Loading, Setting, Star } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getProfile, updatePassword, updateProfile } from '../../api/auth.js'
import { pageFavorites, removeFavorite } from '../../api/favorite.js'
import DeviceCard from '../../components/device/DeviceCard.vue'
import CorrectionList from '../../components/device/CorrectionList.vue'
import { clearAuth, formatRoleLabel, getToken, isAdmin, updateAuthUserInfo } from '../../utils/auth.js'
import { favoriteMutationSeq, setCachedFavorite } from '../../utils/favorite.js'
import { clearRecentViews, recentViews } from '../../utils/recentViews.js'
import { formatPrice, normalizeAssetUrl } from '../../utils/format.js'

const TAB_ORDER = ['favorites', 'corrections', 'password', 'recent']

const router = useRouter()
const pageToken = getToken()
const activeTab = ref('favorites')
const profile = ref(null)
const profileLoading = ref(false)
const editingProfile = ref(false)
const profileSaving = ref(false)
const profileFormRef = ref()
const nicknameInputRef = ref()
const favorites = ref([])
const favoritesLoading = ref(false)
const favoritesFailed = ref(false)
const removingId = ref(null)
const total = ref(0)
const passwordFormRef = ref()
const passwordSaving = ref(false)
const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 40rem)')
const query = reactive({
  pageNum: 1,
  pageSize: 12
})
const profileForm = reactive({
  nickname: '',
  email: ''
})
const passwordForm = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: ''
})

function validateProfileNickname(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入昵称'))
  else if (value.trim().length > 50) callback(new Error('昵称长度不能超过 50 个字符'))
  else callback()
}

function validateProfileEmail(rule, value, callback) {
  const cleaned = typeof value === 'string' ? value.trim() : ''
  if (!cleaned) {
    callback()
    return
  }
  if (cleaned.length > 128) {
    callback(new Error('邮箱长度不能超过 128 个字符'))
    return
  }
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(cleaned)) {
    callback(new Error('请输入正确的邮箱地址'))
    return
  }
  callback()
}

const profileRules = {
  nickname: [
    { required: true, validator: validateProfileNickname, trigger: ['blur', 'change'] }
  ],
  email: [
    { validator: validateProfileEmail, trigger: ['blur', 'change'] }
  ]
}

function validateNewPassword(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入新密码'))
  else if (value.length < 6 || value.length > 64) callback(new Error('新密码长度需为 6 至 64 位'))
  else if (value === passwordForm.oldPassword) callback(new Error('新密码不能与旧密码相同'))
  else callback()
}

function validateConfirm(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请再次输入新密码'))
  else if (value !== passwordForm.newPassword) callback(new Error('两次输入的新密码不一致'))
  else callback()
}

const passwordRules = {
  oldPassword: [
    { required: true, whitespace: true, message: '请输入当前密码', trigger: 'blur' }
  ],
  newPassword: [
    { required: true, validator: validateNewPassword, trigger: ['blur', 'change'] }
  ],
  confirmPassword: [
    { required: true, validator: validateConfirm, trigger: ['blur', 'change'] }
  ]
}

function formatDate(value) {
  return value ? new Date(value).toLocaleDateString('zh-CN') : '暂无'
}

function handleTabKeydown(event) {
  const currentIndex = TAB_ORDER.indexOf(activeTab.value)
  let nextTab = ''
  if (event.key === 'ArrowRight') {
    nextTab = TAB_ORDER[(currentIndex + 1) % TAB_ORDER.length]
  } else if (event.key === 'ArrowLeft') {
    nextTab = TAB_ORDER[(currentIndex - 1 + TAB_ORDER.length) % TAB_ORDER.length]
  } else if (event.key === 'Home') {
    nextTab = TAB_ORDER[0]
  } else if (event.key === 'End') {
    nextTab = TAB_ORDER[TAB_ORDER.length - 1]
  } else {
    return
  }
  event.preventDefault()
  activeTab.value = nextTab
  document.getElementById(`${nextTab}-tab`)?.focus()
}

function startEditProfile() {
  if (!profile.value || editingProfile.value) return
  profileForm.nickname = profile.value.nickname || ''
  profileForm.email = profile.value.email || ''
  editingProfile.value = true
  nextTick(() => {
    profileFormRef.value?.clearValidate()
    nicknameInputRef.value?.focus()
  })
}

function cancelEditProfile() {
  if (profileSaving.value) return
  profileForm.nickname = profile.value?.nickname || ''
  profileForm.email = profile.value?.email || ''
  editingProfile.value = false
  profileFormRef.value?.clearValidate()
}

async function saveProfile() {
  if (profileSaving.value) return
  const valid = await profileFormRef.value?.validate().catch(() => false)
  if (!valid || pageToken !== getToken()) return
  profileSaving.value = true
  try {
    const updated = await updateProfile({
      nickname: profileForm.nickname.trim(),
      email: profileForm.email.trim()
    })
    profile.value = updated
    updateAuthUserInfo({ nickname: updated.nickname })
    editingProfile.value = false
    ElMessage.success('资料已更新')
  } catch {
  } finally {
    profileSaving.value = false
  }
}

function onDocumentKeydown(event) {
  if (event.key === 'Escape' && editingProfile.value && !profileSaving.value) {
    event.preventDefault()
    cancelEditProfile()
  }
}

async function loadProfile() {
  profileLoading.value = true
  try {
    const data = await getProfile()
    profile.value = data
    if (data) {
      updateAuthUserInfo({
        nickname: data.nickname,
        role: data.role,
        authorities: [
          data.role === 'ADMIN'
            ? 'ROLE_ADMIN'
            : data.role === 'REVIEWER'
              ? 'ROLE_REVIEWER'
              : 'ROLE_USER'
        ]
      })
    }
  } catch {
    profile.value = null
  } finally {
    profileLoading.value = false
  }
}

let favoritesRequest = 0

async function loadFavorites() {
  const request = ++favoritesRequest
  favoritesLoading.value = true
  favoritesFailed.value = false
  try {
    const data = await pageFavorites({
      pageNum: query.pageNum,
      pageSize: query.pageSize
    })
    if (request !== favoritesRequest) return
    favorites.value = data?.records || []
    for (const item of favorites.value) {
      setCachedFavorite(item.id, true, { notify: false })
    }
    total.value = Number(data?.total) || 0
    query.pageNum = Number(data?.pageNum) || query.pageNum
    if (favorites.value.length === 0 && query.pageNum > 1 && total.value > 0) {
      query.pageNum -= 1
      loadFavorites()
    }
  } catch {
    if (request === favoritesRequest) favoritesFailed.value = true
  } finally {
    if (request === favoritesRequest) favoritesLoading.value = false
  }
}

async function cancelFavorite(device) {
  if (removingId.value !== null) return
  removingId.value = device.id
  try {
    await removeFavorite(device.id)
    setCachedFavorite(device.id, false)
    ElMessage.success('已取消收藏')
    if (favorites.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadFavorites()
  } catch {
  } finally {
    removingId.value = null
  }
}

// 监听 AI 助手或其他组件触发的收藏变更，自动刷新我的收藏分页列表。
watch(favoriteMutationSeq, () => {
  if (removingId.value !== null || pageToken !== getToken()) return
  loadFavorites()
})

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadFavorites()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadFavorites()
}

async function submitPassword() {
  const valid = await passwordFormRef.value.validate().catch(() => false)
  if (!valid || pageToken !== getToken()) return
  passwordSaving.value = true
  try {
    await updatePassword({
      oldPassword: passwordForm.oldPassword,
      newPassword: passwordForm.newPassword,
      confirmPassword: passwordForm.confirmPassword
    })
    ElMessage.success('密码已修改，请重新登录')
    if (!clearAuth(pageToken)) return
    await router.replace('/login')
  } catch {
  } finally {
    passwordSaving.value = false
  }
}

// 最近浏览卡片也能增删收藏，切回列表时重新读取分页和总数。
watch(activeTab, (tab) => {
  if (tab === 'favorites') loadFavorites()
})

function onNarrowChange(event) {
  narrow.value = event.matches
}

onMounted(() => {
  narrow.value = narrowQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  document.addEventListener('keydown', onDocumentKeydown)
  loadProfile()
  loadFavorites()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
  document.removeEventListener('keydown', onDocumentKeydown)
})
</script>

<template>
  <div class="page-container mine-page">
    <header class="page-heading">
      <h1>我的</h1>
    </header>

    <section class="account-panel surface-panel" aria-labelledby="account-title" v-loading="profileLoading">
      <div class="account-panel-head">
        <h2 id="account-title" class="visually-hidden">账号信息</h2>
        <button
          v-if="!editingProfile && profile"
          type="button"
          class="edit-profile-btn"
          @click="startEditProfile"
        >
          <el-icon aria-hidden="true"><Edit /></el-icon>
          <span>编辑资料</span>
        </button>
      </div>
      <div class="account-layout">
        <div class="account-fields">
          <el-form
            v-if="editingProfile"
            ref="profileFormRef"
            class="profile-edit-form"
            :model="profileForm"
            :rules="profileRules"
            @submit.prevent="saveProfile"
          >
            <dl class="account-grid">
              <div>
                <dt>用户名</dt>
                <dd>{{ profile?.username || '暂无' }}</dd>
              </div>
              <div>
                <dt><label for="mine-edit-nickname" class="edit-field-label">昵称</label></dt>
                <dd>
                  <el-form-item prop="nickname" class="inline-form-item">
                    <el-input
                      id="mine-edit-nickname"
                      ref="nicknameInputRef"
                      v-model="profileForm.nickname"
                      maxlength="50"
                      placeholder="请输入昵称"
                    />
                  </el-form-item>
                </dd>
              </div>
              <div>
                <dt><label for="mine-edit-email" class="edit-field-label">邮箱</label></dt>
                <dd>
                  <el-form-item prop="email" class="inline-form-item">
                    <el-input
                      id="mine-edit-email"
                      v-model="profileForm.email"
                      type="email"
                      maxlength="128"
                      placeholder="留空表示清空邮箱"
                    />
                  </el-form-item>
                </dd>
              </div>
              <div>
                <dt>角色</dt>
                <dd>{{ profile ? (profile.role === 'ADMIN' ? '管理员' : '用户') : '暂无' }}</dd>
              </div>
              <div>
                <dt>注册时间</dt>
                <dd>{{ formatDate(profile?.createdAt) }}</dd>
              </div>
            </dl>
            <div class="profile-edit-actions">
              <button
                type="submit"
                class="primary-action profile-save-btn"
                :disabled="profileSaving"
                :aria-busy="profileSaving ? 'true' : undefined"
              >
                <el-icon v-if="profileSaving" class="is-loading" aria-hidden="true"><Loading /></el-icon>
                <span>{{ profileSaving ? '保存中…' : '保存' }}</span>
              </button>
              <button
                type="button"
                class="secondary-action"
                :disabled="profileSaving"
                @click="cancelEditProfile"
              >取消</button>
            </div>
          </el-form>
          <dl v-else class="account-grid">
            <div>
              <dt>用户名</dt>
              <dd>{{ profile?.username || '暂无' }}</dd>
            </div>
            <div>
              <dt>昵称</dt>
              <dd>{{ profile?.nickname || '暂无' }}</dd>
            </div>
            <div>
              <dt>邮箱</dt>
              <dd>{{ profile?.email || '未填写' }}</dd>
            </div>
            <div>
              <dt>角色</dt>
              <dd>{{ profile ? formatRoleLabel(profile.role) : '暂无' }}</dd>
            </div>
            <div>
              <dt>注册时间</dt>
              <dd>{{ formatDate(profile?.createdAt) }}</dd>
            </div>
          </dl>
        </div>
      </div>
    </section>

    <router-link to="/creator" class="admin-entry surface-panel">
      <span class="admin-entry-icon" aria-hidden="true">
        <el-icon><EditPen /></el-icon>
      </span>
      <strong class="admin-entry-title">创作中心</strong>
      <el-icon class="admin-entry-arrow" aria-hidden="true"><ArrowRight /></el-icon>
    </router-link>

    <router-link v-if="isAdmin" to="/admin" class="admin-entry surface-panel">
      <span class="admin-entry-icon" aria-hidden="true">
        <el-icon><Setting /></el-icon>
      </span>
      <strong class="admin-entry-title">后台管理</strong>
      <el-icon class="admin-entry-arrow" aria-hidden="true"><ArrowRight /></el-icon>
    </router-link>

    <div
      class="mine-tabs"
      role="tablist"
      aria-label="我的功能"
      @keydown="handleTabKeydown"
    >
      <button
        id="favorites-tab"
        type="button"
        role="tab"
        :aria-selected="activeTab === 'favorites'"
        :tabindex="activeTab === 'favorites' ? 0 : -1"
        aria-controls="favorites-panel"
        :class="{ active: activeTab === 'favorites' }"
        @click="activeTab = 'favorites'"
      >
        我的收藏
      </button>
      <button
        id="corrections-tab"
        type="button"
        role="tab"
        :aria-selected="activeTab === 'corrections'"
        :tabindex="activeTab === 'corrections' ? 0 : -1"
        aria-controls="corrections-panel"
        :class="{ active: activeTab === 'corrections' }"
        @click="activeTab = 'corrections'"
      >
        我的纠错
      </button>
      <button
        id="password-tab"
        type="button"
        role="tab"
        :aria-selected="activeTab === 'password'"
        :tabindex="activeTab === 'password' ? 0 : -1"
        aria-controls="password-panel"
        :class="{ active: activeTab === 'password' }"
        @click="activeTab = 'password'"
      >
        修改密码
      </button>
      <button
        id="recent-tab"
        type="button"
        role="tab"
        :aria-selected="activeTab === 'recent'"
        :tabindex="activeTab === 'recent' ? 0 : -1"
        aria-controls="recent-panel"
        :class="{ active: activeTab === 'recent' }"
        @click="activeTab = 'recent'"
      >
        最近浏览
      </button>
    </div>

    <section
      id="favorites-panel"
      role="tabpanel"
      aria-labelledby="favorites-tab"
      v-show="activeTab === 'favorites'"
    >
      <div class="section-heading">
        <h2>我的收藏</h2>
        <span v-if="!favoritesFailed">{{ total }} 台设备</span>
      </div>
      <div v-loading="favoritesLoading" class="favorites-content">
        <div v-if="favoritesFailed" class="empty-state surface-panel" role="status">
          <p>收藏加载失败，请检查网络后重试</p>
          <button type="button" class="secondary-action" @click="loadFavorites">重新加载收藏</button>
        </div>
        <ul v-else-if="favorites.length" class="favorite-grid">
          <li v-for="device in favorites" :key="device.id" class="favorite-card surface-panel">
            <router-link :to="`/device/${encodeURIComponent(device.slug)}`" class="favorite-link">
              <div class="favorite-image">
                <img
                  v-if="device.image"
                  class="product-stage-img"
                  :src="normalizeAssetUrl(device.image)"
                  :alt="`${device.name} 产品图`"
                  loading="lazy"
                  @error="device.image = ''"
                >
                <span v-else aria-hidden="true">{{ device.brand }}</span>
              </div>
              <div class="favorite-info">
                <div class="device-meta">
                  <span>{{ device.brand }}</span>
                  <span>{{ device.released || '发布日期待定' }}</span>
                </div>
                <h3>{{ device.name }}</h3>
                <strong>{{ formatPrice(device.price, device.priceValue) }}</strong>
              </div>
            </router-link>
            <button
              type="button"
              class="secondary-action remove-button"
              :disabled="removingId !== null"
              @click="cancelFavorite(device)"
            >
              {{ removingId === device.id ? '取消中' : '取消收藏' }}
            </button>
          </li>
        </ul>
        <div v-else-if="!favoritesLoading" class="empty-state empty-guide surface-panel">
          <el-icon class="empty-guide-icon" aria-hidden="true"><Star /></el-icon>
          <h3 class="empty-guide-title">还没有收藏的机型</h3>
          <router-link to="/devices" class="primary-action empty-guide-link">去逛逛</router-link>
        </div>
      </div>
      <div v-if="!favoritesFailed && total > 0" class="pagination-row">
        <el-pagination
          :current-page="query.pageNum"
          :page-size="query.pageSize"
          :total="total"
          :page-sizes="[12, 24, 48]"
          :pager-count="5"
          :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next'"
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </section>

    <section
      id="corrections-panel"
      role="tabpanel"
      aria-labelledby="corrections-tab"
      v-show="activeTab === 'corrections'"
    >
      <CorrectionList v-if="activeTab === 'corrections'" />
    </section>

    <section
      id="password-panel"
      role="tabpanel"
      aria-labelledby="password-tab"
      v-show="activeTab === 'password'"
      class="password-section surface-panel"
    >
      <h2>修改密码</h2>
      <el-form
        ref="passwordFormRef"
        :model="passwordForm"
        :rules="passwordRules"
        autocomplete="on"
        @submit.prevent="submitPassword"
      >
        <el-form-item prop="oldPassword">
          <label for="mine-old-password">当前密码</label>
          <el-input
            id="mine-old-password"
            v-model="passwordForm.oldPassword"
            type="password"
            autocomplete="current-password"
            placeholder="请输入当前密码"
            show-password
          />
        </el-form-item>
        <el-form-item prop="newPassword">
          <label for="mine-new-password">新密码</label>
          <el-input
            id="mine-new-password"
            v-model="passwordForm.newPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请输入 6 至 64 位新密码"
            maxlength="64"
            show-password
          />
        </el-form-item>
        <el-form-item prop="confirmPassword">
          <label for="mine-confirm-password">确认新密码</label>
          <el-input
            id="mine-confirm-password"
            v-model="passwordForm.confirmPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请再次输入新密码"
            maxlength="64"
            show-password
          />
        </el-form-item>
        <button
          type="submit"
          class="primary-action password-submit"
          :disabled="passwordSaving"
          :aria-busy="passwordSaving ? 'true' : undefined"
        >
          <el-icon v-if="passwordSaving" class="is-loading" aria-hidden="true"><Loading /></el-icon>
          <span>{{ passwordSaving ? '提交中…' : '确认修改' }}</span>
        </button>
      </el-form>
    </section>

    <section
      id="recent-panel"
      role="tabpanel"
      aria-labelledby="recent-tab"
      v-show="activeTab === 'recent'"
    >
      <div class="section-heading">
        <h2>最近浏览</h2>
        <button
          v-if="recentViews.length"
          type="button"
          class="clear-recent-btn"
          @click="clearRecentViews"
        >清空</button>
      </div>
      <ul v-if="recentViews.length" class="recent-grid">
        <DeviceCard v-for="device in recentViews" :key="device.id" :device="device" />
      </ul>
      <div v-else class="empty-state empty-guide surface-panel">
        <p class="empty-guide-desc">最近没有浏览记录</p>
        <router-link to="/devices" class="primary-action empty-guide-link">去逛逛</router-link>
      </div>
    </section>
  </div>
</template>

<style scoped>
.mine-page {
  display: grid;
  gap: 1.5rem;
}

.page-heading,
.section-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.account-panel {
  display: grid;
  gap: 0.75rem;
  padding: 1.25rem;
}

.account-panel-head {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  min-block-size: 0;
}

.edit-profile-btn,
.clear-recent-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  padding: 0.25rem 0.5rem;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: var(--text-sm);
  font-weight: 600;
  cursor: pointer;
  transition: color var(--dur-fast) ease;
}

.edit-profile-btn:focus-visible,
.clear-recent-btn:focus-visible,
.mine-tabs button:focus-visible,
.empty-guide-link:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.account-layout {
  display: flex;
  align-items: flex-start;
  gap: 1.25rem;
  min-inline-size: 0;
}

.account-fields {
  flex: 1;
  min-inline-size: 0;
}

.profile-edit-form {
  display: grid;
  gap: 1rem;
}

.edit-field-label {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.inline-form-item :deep(.el-input__wrapper) {
  min-block-size: 2.125rem;
}

.profile-edit-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.625rem;
}

.profile-save-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
}

.account-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 1rem;
  margin: 0;
}

.account-grid div {
  min-inline-size: 0;
}

.account-grid dt {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.account-grid dd {
  margin: 0.35rem 0 0;
  overflow-wrap: break-word;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.admin-entry {
  display: flex;
  align-items: center;
  gap: 1rem;
  min-inline-size: 0;
  padding: 1.25rem;
  color: inherit;
  text-decoration: none;
  transition:
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-fast) var(--ease-out);
}

.admin-entry:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 3px;
}

.admin-entry:active {
  transform: scale(0.99);
}

.admin-entry-icon {
  display: grid;
  place-items: center;
  flex: none;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  border-radius: var(--radius-md);
  background: var(--color-primary-soft);
  color: var(--color-primary-ink);
  font-size: 1.125rem;
}

.admin-entry-title {
  flex: 1;
  min-inline-size: 0;
  color: var(--text-primary);
  font-size: var(--text-base);
  font-weight: 700;
  letter-spacing: 0;
  line-height: 1.3;
}

.admin-entry-arrow {
  flex: none;
  color: var(--text-muted);
  font-size: 1rem;
  transition:
    color var(--dur-fast) ease,
    transform var(--dur-fast) var(--ease-out);
}

.mine-tabs {
  display: flex;
  overflow-x: auto;
  white-space: nowrap;
  gap: 0.375rem;
  border-block-end: 1px solid var(--border-color);
}

.mine-tabs button {
  min-block-size: 2.5rem;
  padding: 0.5rem clamp(0.375rem, 1.6vw, 1rem);
  border: 0;
  border-block-end: 2px solid transparent;
  background: transparent;
  color: var(--text-secondary);
  font-weight: 600;
  transition:
    color var(--dur-fast) ease,
    border-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

.mine-tabs button.active {
  border-block-end-color: var(--color-selection);
  color: var(--color-selection-strong);
}

.mine-tabs button:active {
  transform: scale(0.97);
}

.section-heading {
  margin-block-end: 1rem;
}

.section-heading span {
  color: var(--text-muted);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.favorites-content {
  min-block-size: 8rem;
}

.favorite-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 15rem), 1fr));
  gap: 1rem;
  list-style: none;
}

.favorite-card {
  display: grid;
  grid-template-rows: minmax(0, 1fr) auto;
  min-inline-size: 0;
  overflow: clip;
}

.favorite-card:focus-within {
  border-color: var(--color-selection);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
}

.favorite-link {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  min-inline-size: 0;
  color: inherit;
  text-decoration: none;
}

.favorite-link:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: -3px;
}

.favorite-image {
  position: relative;
  display: block;
  inline-size: 100%;
  aspect-ratio: 4 / 3;
  background: var(--bg-image-stage);
  color: var(--text-muted);
  font-weight: 700;
  overflow: clip;
}

.favorite-image img {
  position: absolute;
  inset: 0.75rem;
  inline-size: calc(100% - 1.5rem);
  block-size: calc(100% - 1.5rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.favorite-image span {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
}

.favorite-info {
  display: grid;
  align-content: start;
  gap: 0.625rem;
  min-inline-size: 0;
  padding: 1rem;
}

.device-meta {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 0.5rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.favorite-info h3 {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow-wrap: break-word;
}

.favorite-info strong {
  color: var(--color-primary-ink);
  font-size: var(--text-base);
  font-variant-numeric: tabular-nums;
}

.remove-button {
  margin: 0 1rem 1rem;
}

.empty-state {
  padding: 3rem 1rem;
  color: var(--text-muted);
  text-align: center;
}

.empty-guide {
  display: grid;
  justify-items: center;
  gap: 0.75rem;
}

.empty-guide-icon {
  color: var(--text-muted);
  font-size: 2.25rem;
}

.empty-guide-title {
  margin: 0;
  color: var(--text-primary);
  font-size: var(--text-base);
  font-weight: 700;
  letter-spacing: 0;
}

.empty-guide-desc {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.empty-guide-link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-block-start: 0.25rem;
  text-decoration: none;
}

.recent-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 15rem), 1fr));
  gap: 1rem;
  list-style: none;
}

.pagination-row {
  display: flex;
  justify-content: flex-end;
  margin-block-start: 1.25rem;
  padding-block: 0.25rem;
  overflow: auto;
  scrollbar-gutter: stable;
}

:deep(.el-pagination button) {
  transition: transform var(--dur-press) var(--ease-out);
}

:deep(.el-pagination button):active {
  transform: scale(0.97);
}

.password-section {
  inline-size: min(100%, 30rem);
  padding: 1.5rem;
}

.password-section h2 {
  margin-block-end: 1.25rem;
}

.el-form {
  display: grid;
  gap: 1rem;
}

:deep(.el-form-item) {
  margin-block-end: 0;
}

:deep(.el-form-item__content) {
  display: grid;
  gap: 0.4rem;
}

:deep(.el-form-item__error) {
  position: static;
  padding-block-start: 0.125rem;
  line-height: 1.4;
}

label {
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 600;
}

.password-submit {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.5rem;
}

@media (hover: hover) and (pointer: fine) {
  .admin-entry:hover {
    border-color: var(--color-primary);
    background: var(--bg-surface-muted);
  }

  .admin-entry:hover .admin-entry-title,
  .admin-entry:hover .admin-entry-arrow {
    color: var(--color-primary-ink);
  }

  .admin-entry:hover .admin-entry-arrow {
    transform: translateX(0.2rem);
  }

  .edit-profile-btn:hover,
  .clear-recent-btn:hover,
  .mine-tabs button:hover {
    color: var(--color-primary-ink);
  }

  .empty-guide-link:hover {
    color: var(--color-on-primary);
  }

  .favorite-link:hover h3 {
    color: var(--color-primary-ink);
  }
}

@media (max-width: 60rem) {
  .account-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 36rem) {
  .account-layout {
    flex-direction: column;
  }

  .account-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .favorite-grid,
  .recent-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (prefers-reduced-motion: reduce) {
  .admin-entry,
  .admin-entry-arrow,
  .mine-tabs button,
  :deep(.el-pagination button) {
    transition-property: opacity, color, background-color, border-color;
  }

  .admin-entry:active,
  .admin-entry:hover .admin-entry-arrow,
  .mine-tabs button:active,
  :deep(.el-pagination button):active {
    transform: none;
  }
}
</style>
