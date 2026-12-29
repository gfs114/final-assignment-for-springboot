import { createRouter, createWebHistory } from 'vue-router'
import { refreshSession } from '../api/auth.js'
import { getUserInfo, isLoggedIn, syncAuthFromStorage } from '../utils/auth.js'

const whitePass = ['/', '/home_backup', '/home_test', '/home_test1', '/devices', '/category', '/device', '/compare', '/chip-map', '/lab-2026', '/articles', '/article', '/annual-2026', '/login', '/register', '/403']

function isWhitePass(path) {
  return whitePass.some((item) => (item === '/' ? path === '/' : path === item || path.startsWith(`${item}/`)))
}

const homeView = () => import('../views/showcase/HomeView.vue')

const routes = [
  {
    path: '/',
    name: 'home',
    component: homeView,
    props: { seamlessJourney: true, unifiedShowcase: true },
    meta: { title: '首页' }
  },
  {
    path: '/home_backup',
    name: 'home_backup',
    component: homeView,
    meta: { title: '首页（旧版）' }
  },
  {
    path: '/home_test',
    name: 'home_test',
    component: homeView,
    props: { withJourney: true },
    meta: { title: '首页' }
  },
  {
    path: '/home_test1',
    name: 'home_test1',
    component: homeView,
    props: { seamlessJourney: true },
    meta: { title: '首页' }
  },
  {
    path: '/devices',
    component: () => import('../views/showcase/DeviceListView.vue'),
    meta: { title: '全部机型' }
  },
  {
    path: '/category/:category',
    component: () => import('../views/showcase/DeviceListView.vue'),
    meta: { title: '分类设备' }
  },
  {
    path: '/device/:slug',
    component: () => import('../views/showcase/DeviceDetailView.vue'),
    meta: { title: '设备详情' }
  },
  {
    path: '/compare',
    component: () => import('../views/showcase/CompareView.vue'),
    meta: { title: '参数对比' }
  },
  {
    path: '/chip-map',
    component: () => import('../views/showcase/ChipMapView.vue'),
    meta: { title: '芯片图谱' }
  },
  {
    path: '/lab-2026',
    component: () => import('../views/showcase/LabShootoutView.vue'),
    meta: { title: '2026 手机实测实验室' }
  },
  {
    path: '/annual-2026',
    component: () => import('../views/showcase/AnnualPhonesView.vue'),
    meta: { title: '2026年度手机', standalone: true }
  },
  {
    path: '/annual-2026/explore/:slug',
    name: 'annual-phone-explore',
    // 两个地址复用专题容器，切换探索模式时保留当前 WebGL 场景。
    component: () => import('../views/showcase/AnnualPhonesView.vue'),
    meta: { title: '3D 探索 · 2026年度手机', standalone: true }
  },
  {
    path: '/articles',
    component: () => import('../views/showcase/ArticleListView.vue'),
    meta: { title: '评测资讯' }
  },
  {
    path: '/article/:id',
    component: () => import('../views/showcase/ArticleDetailView.vue'),
    meta: { title: '文章详情' }
  },
  {
    path: '/login',
    component: () => import('../views/auth/LoginView.vue'),
    meta: { title: '登录', guestOnly: true }
  },
  {
    path: '/register',
    component: () => import('../views/auth/RegisterView.vue'),
    meta: { title: '注册', guestOnly: true }
  },
  {
    path: '/mine',
    component: () => import('../views/user/MineView.vue'),
    meta: { title: '我的' }
  },
  {
    path: '/creator',
    component: () => import('../views/creator/CreatorCenterView.vue'),
    meta: { title: '创作中心' }
  },
  {
    path: '/creator/editor',
    component: () => import('../views/creator/CreatorEditorView.vue'),
    meta: { title: '新建稿件 · 编稿室', standalone: true }
  },
  {
    path: '/creator/editor/:id',
    component: () => import('../views/creator/CreatorEditorView.vue'),
    meta: { title: '编辑稿件 · 编稿室', standalone: true }
  },
  {
    path: '/admin',
    component: () => import('../components/layout/AdminLayout.vue'),
    meta: { title: '后台管理', roles: ['ADMIN'] },
    children: [
      {
        path: '',
        component: () => import('../views/admin/AdminDashboardView.vue'),
        meta: { title: '管理概览' }
      },
      {
        path: 'devices',
        component: () => import('../views/admin/AdminDevicesView.vue'),
        meta: { title: '设备管理' }
      },
      {
        path: 'corrections',
        component: () => import('../views/admin/AdminCorrectionsView.vue'),
        meta: { title: '审核中心' }
      },
      {
        path: 'brands',
        component: () => import('../views/admin/AdminBrandsView.vue'),
        meta: { title: '品牌管理' }
      },
      {
        path: 'articles',
        component: () => import('../views/admin/AdminArticlesView.vue'),
        meta: { title: '资讯管理' }
      },
      {
        path: 'users',
        component: () => import('../views/admin/AdminUsersView.vue'),
        meta: { title: '用户管理' }
      },
      {
        path: 'ai',
        component: () => import('../views/admin/AdminAiView.vue'),
        meta: { title: 'AI 管理' }
      },
      {
        path: 'knowledge',
        redirect: { path: '/admin/ai', query: { tab: 'knowledge' } }
      },
      {
        path: 'logs',
        component: () => import('../views/admin/AdminLogsView.vue'),
        meta: { title: '日志管理' }
      }
    ]
  },
  {
    path: '/403',
    component: () => import('../views/auth/ForbiddenView.vue'),
    meta: { title: '无权限' }
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('../views/auth/NotFoundView.vue'),
    meta: { title: '页面不存在' }
  }
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes,
  scrollBehavior(to, from, savedPosition) {
    if (savedPosition) return savedPosition
    if (to.hash) return { el: to.hash }
    return { top: 0 }
  }
})

// 全局前置守卫：校验访客页、登录态以及后台 ADMIN 角色，404 兜底路由不拦截
router.beforeEach(async (to) => {
  if (!isLoggedIn.value) syncAuthFromStorage()
  if (to.meta.roles && isLoggedIn.value) await refreshSession()
  if (to.meta.guestOnly && isLoggedIn.value) return '/'
  if (!isWhitePass(to.path) && !isLoggedIn.value && to.name !== 'not-found') {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.meta.roles && !to.meta.roles.includes(getUserInfo()?.role)) return '/403'
  return true
})

router.afterEach((to) => {
  document.title = to.meta.title || '首页'
})

export default router
