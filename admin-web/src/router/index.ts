import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { pinia } from '@/stores'
import { useAuthStore } from '@/stores/auth'
import { layoutChildren } from './routes'
import { ROLE } from '@/types/auth'

declare module 'vue-router' {
  interface RouteMeta {
    title?: string
    icon?: string
    roles?: string[]
    group?: string
    groupOrder?: number
    public?: boolean
    description?: string
  }
}

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/LoginView.vue'),
    meta: { title: '登录', public: true }
  },
  {
    path: '/print/delivery-slip/:orderId',
    name: 'DeliverySlipPrint',
    component: () => import('@/views/orders/DeliverySlipPrint.vue'),
    meta: {
      title: '三联送货单打印',
      roles: [ROLE.SUPER_ADMIN, ROLE.ADMIN, ROLE.WAREHOUSE]
    }
  },
  {
    path: '/',
    component: () => import('@/layout/AdminLayout.vue'),
    redirect: '/dashboard',
    children: layoutChildren
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/dashboard'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(async (to) => {
  const auth = useAuthStore(pinia)
  if (to.meta.public) {
    if (to.path === '/login' && auth.isLoggedIn) {
      return { path: '/dashboard' }
    }
    return true
  }
  if (!auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (!auth.user) {
    try {
      await auth.fetchMe()
    } catch {
      auth.clear()
      return { path: '/login', query: { redirect: to.fullPath } }
    }
  }
  if (!auth.hasRole(to.meta.roles)) {
    return { path: '/dashboard' }
  }
  return true
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} · 饮料订货管理后台` : '饮料订货管理后台'
})

export default router
