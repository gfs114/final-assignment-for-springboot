<script setup>
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listUsers, updateUserRole, updateUserStatus } from '../../api/admin.js'
import { getUserInfo } from '../../utils/auth.js'
import { formatDateTime } from '../../utils/format.js'

const loading = ref(false)
const updatingKey = ref('')
const records = ref([])
const total = ref(0)
const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  keyword: '',
  role: '',
  status: ''
})

function isSelf(row) {
  return String(row.userId) === String(getUserInfo()?.userId)
}

let listRequest = 0

async function loadUsers() {
  const request = ++listRequest
  loading.value = true
  try {
    const data = await listUsers({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      keyword: query.keyword.trim() || undefined,
      role: query.role || undefined,
      status: query.status === '' ? undefined : query.status
    })
    if (request !== listRequest) return
    records.value = data?.records || []
    total.value = Number(data?.total) || 0
    query.pageNum = Number(data?.pageNum) || query.pageNum
  } catch {
    if (request === listRequest) {
      records.value = []
      total.value = 0
    }
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function search() {
  query.pageNum = 1
  loadUsers()
}

function resetFilters() {
  query.keyword = ''
  query.role = ''
  query.status = ''
  search()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadUsers()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadUsers()
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

async function changeRole(row, role) {
  if (role === row.role || isSelf(row)) return
  const filteredOut = Boolean(query.role && query.role !== role)
  updatingKey.value = `role-${row.userId}`
  try {
    await updateUserRole(row.userId, role)
    row.role = role
    ElMessage.success('用户角色已更新')
    if (filteredOut && records.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadUsers()
  } catch {
    await loadUsers()
  } finally {
    updatingKey.value = ''
  }
}

async function changeStatus(row, status) {
  if (isSelf(row)) return
  const filteredOut = query.status !== '' && query.status !== status
  updatingKey.value = `status-${row.userId}`
  try {
    await updateUserStatus(row.userId, status)
    row.status = status
    ElMessage.success(status === 1 ? '用户已启用' : '用户已禁用')
    if (filteredOut && records.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadUsers()
  } catch {
    await loadUsers()
  } finally {
    updatingKey.value = ''
  }
}

onMounted(() => {
  narrow.value = narrowQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  loadUsers()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
})
</script>

<template>
  <div class="admin-page">
    <form class="filters surface-panel" @submit.prevent="search">
      <div class="filter-field keyword-field">
        <label for="user-filter-keyword">关键词</label>
        <el-input
          id="user-filter-keyword"
          v-model="query.keyword"
          clearable
          autocomplete="off"
          placeholder="用户名、昵称或邮箱"
          @clear="search"
          @keydown.enter.prevent="search"
        />
      </div>
      <div class="filter-field">
        <label for="user-filter-role">角色</label>
        <el-select
          id="user-filter-role"
          v-model="query.role"
          :empty-values="[null, undefined]"
          placeholder="全部角色"
          @change="search"
        >
          <el-option value="" label="全部角色" />
          <el-option value="USER" label="用户" />
          <el-option value="ADMIN" label="管理员" />
        </el-select>
      </div>
      <div class="filter-field">
        <label for="user-filter-status">状态</label>
        <el-select
          id="user-filter-status"
          v-model="query.status"
          :empty-values="[null, undefined]"
          placeholder="全部状态"
          @change="search"
        >
          <el-option value="" label="全部状态" />
          <el-option :value="1" label="已启用" />
          <el-option :value="0" label="已禁用" />
        </el-select>
      </div>
      <div class="filter-actions">
        <button type="submit" class="primary-action">查询</button>
        <button type="button" class="secondary-action" @click="resetFilters">重置</button>
      </div>
    </form>

    <section class="table-panel surface-panel" aria-label="用户列表">
      <el-table :data="records" v-loading="loading" row-key="userId">
        <el-table-column prop="userId" label="ID" width="80" />
        <el-table-column prop="username" label="用户名" min-width="130" show-overflow-tooltip />
        <el-table-column prop="nickname" label="昵称" min-width="130" show-overflow-tooltip />
        <el-table-column prop="email" label="邮箱" min-width="200" show-overflow-tooltip>
          <template #default="{ row }">
            {{ row.email || '未填写' }}
          </template>
        </el-table-column>
        <el-table-column label="角色" width="105">
          <template #default="{ row }">
            <el-tag :type="row.role === 'ADMIN' ? 'success' : 'info'" effect="plain">
              {{ row.role === 'ADMIN' ? '管理员' : '用户' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="95">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" effect="plain">
              {{ row.status === 1 ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="注册时间" min-width="170">
          <template #default="{ row }">
            {{ formatDateTime(row.createdAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" min-width="230" :fixed="narrow ? false : 'right'">
          <template #default="{ row }">
            <div class="user-actions">
              <div class="role-control">
                <label class="visually-hidden" :for="`user-role-${row.userId}`">
                  修改 {{ row.username }} 的角色
                </label>
                <el-select
                  :id="`user-role-${row.userId}`"
                  :model-value="row.role"
                  :disabled="isSelf(row) || Boolean(updatingKey)"
                  :loading="updatingKey === `role-${row.userId}`"
                  @change="changeRole(row, $event)"
                >
                  <el-option value="USER" label="用户" />
                  <el-option value="ADMIN" label="管理员" />
                </el-select>
              </div>
              <label class="visually-hidden" :for="`user-status-${row.userId}`">
                修改 {{ row.username }} 的启用状态
              </label>
              <el-switch
                :id="`user-status-${row.userId}`"
                :model-value="row.status"
                :active-value="1"
                :inactive-value="0"
                :disabled="isSelf(row) || Boolean(updatingKey)"
                :loading="updatingKey === `status-${row.userId}`"
                :aria-label="`${row.username} 启用状态`"
                @change="changeStatus(row, $event)"
              />
              <span v-if="isSelf(row)" class="self-label">当前账号</span>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <span class="empty-text">暂无用户</span>
        </template>
      </el-table>
      <div class="pagination-row">
        <el-pagination
          :current-page="query.pageNum"
          :page-size="query.pageSize"
          :total="total"
          :page-sizes="[20, 40, 60, 100]"
          :pager-count="5"
          :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </section>
  </div>
</template>

<style scoped>
.admin-page {
  display: grid;
  gap: 1.25rem;
  min-inline-size: 0;
}

.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: 0.875rem;
  padding: 1rem;
}

.filter-field {
  display: grid;
  gap: 0.35rem;
  min-inline-size: 9rem;
}

.keyword-field {
  flex: 1 1 16rem;
}

.filter-field label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.filter-field :deep(.el-input__wrapper),
.filter-field :deep(.el-select__wrapper) {
  min-block-size: 2.375rem;
}

.filter-actions {
  display: flex;
  gap: 0.625rem;
}

.table-panel {
  min-inline-size: 0;
  padding: 0.75rem;
  overflow: clip;
}

.user-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem;
}

.role-control {
  inline-size: 6.5rem;
}

.self-label {
  color: var(--text-muted);
  font-size: var(--text-xs);
  white-space: nowrap;
}

.empty-text {
  color: var(--text-muted);
}

.pagination-row {
  display: flex;
  justify-content: flex-end;
  padding: 1rem 0.25rem 0.25rem;
  overflow: auto;
  scrollbar-gutter: stable;
}

:deep(.el-pagination button),
:deep(.el-switch) {
  transition: transform var(--dur-press) var(--ease-out);
}

:deep(.el-pagination button):active,
:deep(.el-switch):active {
  transform: scale(0.97);
}

@media (max-width: 36rem) {
  .filter-field,
  .keyword-field {
    flex: 1 1 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  :deep(.el-pagination button),
  :deep(.el-switch) {
    transition-property: opacity;
  }

  :deep(.el-pagination button):active,
  :deep(.el-switch):active {
    transform: none;
  }
}
</style>