import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', name: 'login', component: () => import('../views/LoginView.vue') },
    { path: '/', name: 'home', component: () => import('../views/HomeView.vue') },
    { path: '/admin', name: 'admin', component: () => import('../views/AdminView.vue') },
    { path: '/s/:token', name: 'share', component: () => import('../views/ShareAccessView.vue') },
    { path: '/:pathMatch(.*)*', redirect: '/' }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.name === 'share' || to.name === 'login') {
    return true
  }
  if (!auth.isLoggedIn) {
    return { name: 'login' }
  }
  if (!auth.user) {
    // 刷新页面后自动恢复用户信息
    try {
      await auth.refreshMe()
    } catch {
      return { name: 'login' }
    }
  }
  if (to.name === 'admin' && !auth.isAdmin) {
    return { name: 'home' }
  }
  return true
})

export default router
