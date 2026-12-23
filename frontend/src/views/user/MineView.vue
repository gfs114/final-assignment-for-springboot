<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Edit, EditPen, Loading, Setting, Star } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { getProfile, updatePassword, updateProfile } from '../../api/auth.js'
import { pageFavorites, removeFavorite } from '../../api/favorite.js'
import DeviceCard from '../../components/device/DeviceCard.vue'
import CorrectionList from '../../components/device/CorrectionList.vue'
import DotMatrixNumber from '../../components/auth/DotMatrixNumber.vue'
import { clearAuth, formatRoleLabel, getToken, isAdmin, updateAuthUserInfo } from '../../utils/auth.js'
import { favoriteMutationSeq, setCachedFavorite } from '../../utils/favorite.js'
import { clearRecentViews, recentViews } from '../../utils/recentViews.js'
import { formatPrice, normalizeAssetUrl } from '../../utils/format.js'
import { theme } from '../../utils/theme.js'
import '../../assets/technical-theme.css'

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
    // 连续翻页或取消收藏时，旧请求不能覆盖当前收藏列表。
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
  <div class="technical-page mine-page page-enter" :class="{ 'is-dark': theme === 'dark' }">
    <div class="mine-container">
      <header class="mine-head" data-enter>
        <div>
          <p class="tech-kicker">PROFILE / 02</p>
          <h1>我的</h1>
        </div>
        <div class="tech-dot-tile" aria-hidden="true">
          <DotMatrixNumber :dot-size="3" :gap="2" />
          <span>5 × 7</span>
        </div>
      </header>

      <section class="account-panel" aria-labelledby="account-title" data-enter v-loading="profileLoading">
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
                  class="tech-primary profile-save-btn"
                  :disabled="profileSaving"
                  :aria-busy="profileSaving ? 'true' : undefined"
                >
                  <el-icon v-if="profileSaving" class="is-loading" aria-hidden="true"><Loading /></el-icon>
                  <span>{{ profileSaving ? '保存中…' : '保存' }}</span>
                </button>
                <button
                  type="button"
                  class="tech-secondary"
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

      <nav class="quick-links" aria-label="快捷入口" data-enter>
        <router-link to="/creator" class="quick-link">
          <span class="quick-link-code">CREATOR / 01</span>
          <el-icon aria-hidden="true"><EditPen /></el-icon>
          <strong>创作中心</strong>
          <el-icon class="quick-link-arrow" aria-hidden="true"><ArrowRight /></el-icon>
        </router-link>
        <router-link v-if="isAdmin" to="/admin" class="quick-link">
          <span class="quick-link-code">ADMIN / 02</span>
          <el-icon aria-hidden="true"><Setting /></el-icon>
          <strong>后台管理</strong>
          <el-icon class="quick-link-arrow" aria-hidden="true"><ArrowRight /></el-icon>
        </router-link>
      </nav>

      <div
        class="mine-tabs"
        role="tablist"
        aria-label="我的功能"
        data-enter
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
        data-enter
        v-show="activeTab === 'favorites'"
      >
        <div class="section-heading">
          <h2>我的收藏</h2>
          <span v-if="!favoritesFailed">TOTAL {{ String(total).padStart(2, '0') }}</span>
        </div>
        <div v-loading="favoritesLoading" class="favorites-content">
          <div v-if="favoritesFailed" class="empty-state" role="status">
            <p>收藏加载失败，请检查网络后重试</p>
            <button type="button" class="tech-secondary" @click="loadFavorites">重新加载收藏</button>
          </div>
          <ul v-else-if="favorites.length" class="favorite-grid">
            <li v-for="device in favorites" :key="device.id" class="favorite-card">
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
                class="tech-secondary remove-button"
                :disabled="removingId !== null"
                @click="cancelFavorite(device)"
              >
                {{ removingId === device.id ? '取消中' : '取消收藏' }}
              </button>
            </li>
          </ul>
          <div v-else-if="!favoritesLoading" class="empty-state empty-guide">
            <el-icon class="empty-guide-icon" aria-hidden="true"><Star /></el-icon>
            <h3 class="empty-guide-title">还没有收藏的机型</h3>
            <router-link to="/devices" class="tech-primary empty-guide-link">去逛逛</router-link>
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
        data-enter
        v-show="activeTab === 'corrections'"
      >
        <CorrectionList v-if="activeTab === 'corrections'" />
      </section>

      <section
        id="password-panel"
        role="tabpanel"
        aria-labelledby="password-tab"
        data-enter
        v-show="activeTab === 'password'"
        class="password-section"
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
            class="tech-primary password-submit"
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
        data-enter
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
          <DeviceCard v-for="device in recentViews" :key="device.id" :device="device" variant="technical" />
        </ul>
        <div v-else class="empty-state empty-guide">
          <p class="empty-guide-desc">最近没有浏览记录</p>
          <router-link to="/devices" class="tech-primary empty-guide-link">去逛逛</router-link>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.mine-page {
  min-block-size: calc(100dvh - var(--header-height));
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 4rem;
}

.mine-container {
  inline-size: min(100%, 76rem);
  margin-inline: auto;
}

.mine-head,
.account-panel-head,
.section-heading,
.profile-edit-actions,
.quick-link,
.mine-tabs,
.device-meta {
  display: flex;
  align-items: center;
}

.mine-head,
.section-heading,
.account-panel-head {
  justify-content: space-between;
  gap: 1rem;
}

.mine-head {
  flex-wrap: wrap;
}

.tech-kicker {
  margin: 0 0 0.5rem;
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.625rem;
  letter-spacing: 0.12em;
  line-height: 1.4;
  text-transform: uppercase;
}

.mine-head h1 {
  margin: 0;
  color: var(--tech-ink);
  font-size: clamp(1.875rem, 3vw, 2.5rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.15;
}

.tech-dot-tile {
  display: grid;
  place-items: center;
  gap: 0.375rem;
  inline-size: 4.5rem;
  block-size: 4.5rem;
  padding: 0.625rem;
  border-radius: 1.125rem;
  background: var(--tech-tile);
}

.tech-dot-tile > span {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5rem;
  letter-spacing: 0.08em;
  line-height: 1;
}

.account-panel {
  margin-block-start: 1.5rem;
  padding: 1.25rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
}

.account-panel-head {
  min-block-size: 2.5rem;
  margin-block-end: 0.75rem;
}

.edit-profile-btn,
.clear-recent-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  min-block-size: 2.25rem;
  padding: 0.25rem 0.5rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
  cursor: pointer;
  transition: color 160ms ease, background-color 160ms ease;
}

.edit-profile-btn:focus-visible,
.clear-recent-btn:focus-visible,
.mine-tabs button:focus-visible,
.quick-link:focus-visible,
.favorite-link:focus-visible,
.tech-primary:focus-visible,
.tech-secondary:focus-visible,
.empty-guide-link:focus-visible {
  outline: 2px solid var(--tech-ink);
  outline-offset: 2px;
}

.account-layout,
.account-fields {
  min-inline-size: 0;
}

.account-fields {
  flex: 1;
}

.profile-edit-form {
  display: grid;
  gap: 1rem;
}

.edit-field-label,
.account-grid dt,
.password-section label {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.625rem;
  font-weight: 400;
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

.account-grid dd {
  margin: 0.4rem 0 0;
  color: var(--tech-ink);
  font-size: 0.875rem;
  font-weight: 400;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.inline-form-item :deep(.el-input__wrapper),
.password-section :deep(.el-input__wrapper) {
  min-block-size: 2.5rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
  box-shadow: none;
}

.inline-form-item :deep(.el-input__wrapper.is-focus),
.password-section :deep(.el-input__wrapper.is-focus) {
  border-color: var(--tech-ink);
  box-shadow: 0 0 0 1px var(--tech-ink);
}

.inline-form-item :deep(.el-input__inner),
.password-section :deep(.el-input__inner) {
  color: var(--tech-ink);
  font-size: 0.8125rem;
}

.inline-form-item :deep(.el-input__inner::placeholder),
.password-section :deep(.el-input__inner::placeholder) {
  color: var(--tech-ink-3);
}

.profile-edit-actions {
  flex-wrap: wrap;
  gap: 0.625rem;
}

.tech-primary,
.tech-secondary {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
  min-block-size: 2.5rem;
  padding: 0 1rem;
  border-radius: 999px;
  font-size: 0.8125rem;
  line-height: 1;
  text-decoration: none;
  cursor: pointer;
  transition: background-color 160ms ease, border-color 160ms ease, transform 140ms var(--ease-out);
}

.tech-primary {
  border: 1px solid var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.tech-secondary {
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink);
}

.tech-primary:hover:not(:disabled),
.tech-secondary:hover:not(:disabled) {
  opacity: 0.88;
}

.tech-primary:active:not(:disabled),
.tech-secondary:active:not(:disabled) {
  transform: scale(0.98);
}

.tech-primary:disabled,
.tech-secondary:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.quick-links {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 18rem), 1fr));
  gap: 0.75rem;
  margin-block: 1rem 1.5rem;
}

.quick-link {
  display: grid;
  grid-template-columns: auto auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 0.625rem;
  min-inline-size: 0;
  padding: 0.875rem 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
  color: var(--tech-ink);
  text-decoration: none;
  transition: border-color 160ms ease, background-color 160ms ease, transform 140ms var(--ease-out);
}

.quick-link-code {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5rem;
  letter-spacing: 0.08em;
  white-space: nowrap;
}

.quick-link strong {
  min-inline-size: 0;
  font-size: 0.875rem;
  font-weight: 500;
}

.quick-link-arrow {
  color: var(--tech-ink-3);
  transition: transform 160ms var(--ease-out), color 160ms ease;
}

.quick-link:active {
  transform: scale(0.99);
}

.mine-tabs {
  gap: 0.375rem;
  padding: 0.375rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  overflow-x: auto;
  scrollbar-width: none;
}

.mine-tabs::-webkit-scrollbar {
  display: none;
}

.mine-tabs button {
  flex: 1 0 auto;
  min-block-size: 2.5rem;
  padding: 0 0.875rem;
  border: 1px solid transparent;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
  white-space: nowrap;
  cursor: pointer;
  transition: color 160ms ease, background-color 160ms ease, border-color 160ms ease, transform 140ms var(--ease-out);
}

.mine-tabs button.active {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.mine-tabs button:active {
  transform: scale(0.97);
}

.section-heading {
  margin-block: 1.5rem 1rem;
  padding-block-end: 0.625rem;
  border-block-end: 1px solid var(--tech-ink);
}

.section-heading h2,
.password-section h2 {
  margin: 0;
  color: var(--tech-ink);
  font-size: 1.125rem;
  font-weight: 400;
  letter-spacing: 0;
  line-height: 1.3;
}

.section-heading span {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5625rem;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.08em;
}

.favorites-content {
  min-block-size: 8rem;
}

.favorite-grid,
.recent-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 15rem), 1fr));
  gap: 1rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.favorite-card {
  display: grid;
  grid-template-rows: minmax(0, 1fr) auto;
  min-inline-size: 0;
  overflow: hidden;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
  transition: border-color 180ms ease, transform 180ms var(--ease-out);
}

.favorite-card:focus-within {
  border-color: var(--tech-ink-3);
}

.favorite-link {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  min-inline-size: 0;
  color: inherit;
  text-decoration: none;
}

.favorite-link:focus-visible {
  outline-offset: -3px;
}

.favorite-image {
  position: relative;
  display: block;
  inline-size: 100%;
  aspect-ratio: 4 / 3;
  border-block-end: 1px solid var(--tech-rule);
  background: var(--tech-tile);
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.625rem;
  overflow: clip;
}

.favorite-image img {
  position: absolute;
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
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
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 0.5rem;
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5625rem;
  font-variant-numeric: tabular-nums;
}

.favorite-info h3 {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  margin: 0;
  color: var(--tech-ink);
  font-size: 0.9375rem;
  font-weight: 500;
  line-height: 1.45;
  overflow-wrap: anywhere;
}

.favorite-info strong {
  color: var(--tech-ink);
  font-size: 1rem;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.remove-button {
  margin: 0 1rem 1rem;
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 0.75rem;
  padding: 3rem 1rem;
  border: 1px dashed var(--tech-rule-strong);
  border-radius: 1.125rem;
  color: var(--tech-ink-2);
  text-align: center;
}

.empty-guide-icon {
  color: var(--tech-ink-3);
  font-size: 2rem;
}

.empty-guide-title,
.empty-guide-desc {
  margin: 0;
}

.empty-guide-title {
  color: var(--tech-ink);
  font-size: 1rem;
  font-weight: 400;
}

.empty-guide-desc {
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
}

.empty-guide-link {
  margin-block-start: 0.25rem;
}

.pagination-row {
  display: flex;
  justify-content: flex-end;
  margin-block-start: 1.25rem;
  padding-block: 0.25rem;
  overflow: auto;
  scrollbar-gutter: stable;
  --el-pagination-bg-color: var(--tech-surface);
  --el-pagination-text-color: var(--tech-ink-2);
  --el-pagination-button-color: var(--tech-ink-2);
  --el-pagination-hover-color: var(--tech-ink);
  --el-pagination-active-color: var(--tech-page);
  --el-pagination-active-bg-color: var(--tech-ink);
  --el-pagination-border-color: var(--tech-rule);
}

.pagination-row :deep(.el-pager li),
.pagination-row :deep(.btn-prev),
.pagination-row :deep(.btn-next) {
  border-radius: 999px;
}

.pagination-row :deep(.el-pager li.is-active) {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.password-section {
  inline-size: min(100%, 32rem);
  margin-block-start: 1.5rem;
  padding: 1.25rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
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
  color: var(--tech-danger);
  line-height: 1.4;
}

.password-submit {
  justify-self: start;
}

@media (hover: hover) and (pointer: fine) {
  .quick-link:hover {
    border-color: var(--tech-ink-3);
    background: var(--tech-tile);
  }

  .quick-link:hover .quick-link-arrow {
    color: var(--tech-ink);
    transform: translateX(2px);
  }

  .edit-profile-btn:hover,
  .clear-recent-btn:hover,
  .mine-tabs button:hover:not(.active) {
    background: var(--tech-tile);
    color: var(--tech-ink);
  }

  .favorite-card:hover {
    border-color: var(--tech-ink-3);
    transform: translateY(-2px);
  }
}

@media (max-width: 60rem) {
  .account-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 40rem) {
  .mine-page {
    padding: 1.25rem 0.75rem 2.5rem;
  }

  .tech-dot-tile {
    inline-size: 4rem;
    block-size: 4rem;
  }

  .account-panel {
    padding: 1rem;
  }

  .account-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .account-grid > div:nth-child(3) {
    grid-column: 1 / -1;
  }

  .account-grid dd {
    font-size: 0.8125rem;
  }

  .quick-links,
  .favorite-grid,
  .recent-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .mine-tabs button {
    padding-inline: 0.75rem;
  }

  .favorite-image img {
    inset: 0.75rem;
    inline-size: calc(100% - 1.5rem);
    block-size: calc(100% - 1.5rem);
  }
}

@media (pointer: coarse) {
  .tech-primary,
  .tech-secondary,
  .mine-tabs button,
  .edit-profile-btn,
  .clear-recent-btn {
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .quick-link,
  .quick-link-arrow,
  .mine-tabs button,
  .favorite-card,
  .tech-primary,
  .tech-secondary {
    transition-property: color, background-color, border-color;
  }

  .quick-link:active,
  .quick-link:hover .quick-link-arrow,
  .mine-tabs button:active,
  .favorite-card:hover,
  .tech-primary:active,
  .tech-secondary:active {
    transform: none;
  }
}

@media (forced-colors: active) {
  .account-panel,
  .quick-link,
  .mine-tabs,
  .favorite-card,
  .empty-state,
  .password-section {
    border-color: ButtonText;
  }
}
</style>
