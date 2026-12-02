import { createRouter, createWebHistory } from 'vue-router'
import Login from '../views/Login.vue'
import Register from '../views/Register.vue'
import Teacher from '../views/Teacher.vue'
import Student from '../views/Students.vue'
import Admin from '../views/Admin.vue'

const routes = [
  {
    path: '/',
    redirect: '/Login'
  },
  {
    path: '/Login',
    name: 'Login',
    component: Login
  },
  {
    path: '/Register',
    name: 'Register',
    component: Register
  },
  {
    path: '/Teacher',
    name: 'Teacher',
    component: Teacher
  },
  {
    path: '/Student',
    name: 'Student',
    component: Student
  },
  {
    path: '/Admin',
    name: 'Admin',
    component: Admin
  }
]

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes
})

const whitePass = ['/Login', '/Register']

router.beforeEach((to, from, next) => {
  if (!whitePass.includes(to.path)) {
    if (!sessionStorage.getItem('Authorization')) {
      alert('请先登录!')
      next('/Login')
      return
    }
  }
  next()
})

export default router
