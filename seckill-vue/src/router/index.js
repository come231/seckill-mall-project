import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    component: () => import('@/views/mall/Layout.vue'),
    children: [
      { path: '', name: 'Home', component: () => import('@/views/mall/Home.vue') },
      {
        path: 'product/:id',
        name: 'ProductDetail',
        component: () => import('@/views/mall/ProductDetail.vue'),
      },
      { path: 'seckill', name: 'Seckill', component: () => import('@/views/mall/Seckill.vue') },
      { path: 'cart', name: 'Cart', component: () => import('@/views/mall/Cart.vue') },
      {
        path: 'order',
        name: 'MyOrder',
        component: () => import('@/views/mall/MyOrder.vue'),
        meta: { requiresAuth: true },
      },
      {
        path: 'notice',
        name: 'Notice',
        component: () => import('@/views/mall/Notice.vue'),
        meta: { requiresAuth: true },
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('@/views/mall/Profile.vue'),
        meta: { requiresAuth: true },
      },
    ],
  },
  { path: '/login', name: 'Login', component: () => import('@/views/mall/Login.vue') },
  { path: '/register', name: 'Register', component: () => import('@/views/mall/Register.vue') },
  {
    path: '/admin',
    component: () => import('@/views/admin/Layout.vue'),
    meta: { requiresAuth: true, requiresAdmin: true },
    children: [
      { path: '', name: 'AdminHome', component: () => import('@/views/admin/Home.vue') },
      { path: 'user', name: 'AdminUser', component: () => import('@/views/admin/User.vue') },
      {
        path: 'product',
        name: 'AdminProduct',
        component: () => import('@/views/admin/Product.vue'),
      },
      { path: 'order', name: 'AdminOrder', component: () => import('@/views/admin/Order.vue') },
      { path: 'stock', name: 'AdminStock', component: () => import('@/views/admin/Stock.vue') },
      { path: 'notice', name: 'AdminNotice', component: () => import('@/views/admin/Notice.vue') },
      {
        path: 'operation-log',
        name: 'AdminOperationLog',
        component: () => import('@/views/admin/OperationLog.vue'),
      },
      {
        path: 'knowledge',
        name: 'AdminKnowledge',
        component: () => import('@/views/admin/Knowledge.vue'),
      },
      {
        path: 'robot-settings',
        name: 'AdminRobotSettings',
        component: () => import('@/views/admin/RobotSettings.vue'),
      },
    ],
  },
  { path: '/admin/login', name: 'AdminLogin', component: () => import('@/views/admin/Login.vue') },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('token')
  const isAdmin = localStorage.getItem('isAdmin') === 'true'
  if (to.meta.requiresAuth && !token) {
    next({ name: to.meta.requiresAdmin ? 'AdminLogin' : 'Login', query: { redirect: to.fullPath } })
  } else if (to.meta.requiresAdmin && !isAdmin) {
    next({ name: 'AdminLogin' })
  } else {
    next()
  }
})

export default router
