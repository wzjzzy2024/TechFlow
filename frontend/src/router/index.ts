import { createRouter, createWebHistory } from 'vue-router'
import { useUser } from '../stores/user'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/admin', component: () => import('../views/AdminView.vue'), meta: { auth: true, admin: true } },
    { path: '/kb', component: () => import('../views/KnowledgeBaseView.vue'), meta: { auth: true } },
    { path: '/ai', component: () => import('../views/AiAssistantView.vue'), meta: { auth: true } },
    { path: '/', component: () => import('../views/HomeView.vue') },
    { path: '/search', component: () => import('../views/SearchView.vue') },
    { path: '/profile', component: () => import('../views/ProfileView.vue'), meta: { auth: true } },
    { path: '/campaigns', component: () => import('../views/CampaignView.vue') },
    { path: '/login', component: () => import('../views/LoginView.vue') },
    { path: '/articles/:id', component: () => import('../views/ArticleDetailView.vue') },
    { path: '/editor/:id?', component: () => import('../views/ArticleEditorView.vue'), meta: { auth: true } }
  ],
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach(to => {
  if (to.meta.auth && !useUser().user) return { path: '/login', query: { redirect: to.fullPath } }
  if (to.meta.admin && useUser().user?.role !== 'ADMIN') return '/'
})
export default router
