// 1. 해당 폴더의 진입점 또는 공통 설정
import { routeScrollPosition } from './scrollPosition.js'
import { adminReturnTarget } from '../utils/adminNavigation'
import { createRouter, createWebHistory } from 'vue-router'
import HomeView from '../views/public/HomeView.vue'
import { DESTINATIONS } from '../constants/destinations'
import { useAuthStore } from '../stores/auth'
import { useAdminAuthStore } from '../stores/adminAuth'

// 1. 관리자 세션을 복원하고 화면에 필요한 역할을 확인한다.
async function requireAdmin(role, to) {
  const admin = useAdminAuthStore()
  try {
    await admin.loadSession()
    return admin.hasRole(role) ? true : admin.destination()
  } catch (error) {
    // 네트워크 장애에서는 저장된 토큰을 지우지 않아 다시 연결할 수 있게 한다.
    admin.clearSession([401, 403].includes(error.response?.status))
    return { name: 'login', query: { returnTo: to.fullPath } }
  }
}

// 2. 경로별 화면과 지연 로딩 대상을 등록한다.
export default createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {
      path: '/preview/customer-vehicle',
      name: 'customer-vehicle-preview',
      component: () => import('../views/guidance/CustomerVehiclePreview.vue'),
    },
    {
      path: '/display',
      name: 'display-select',
      component: () => import('../views/display/DisplaySelectView.vue'),
    },
    {
      path: '/display/boarding/:stopId(\\d+)',
      name: 'display-boarding',
      component: () => import('../views/display/BoardingDisplayView.vue'),
      meta: { displayBoard: true },
    },
    {
      path: '/display/port/:portId(\\d+)',
      name: 'display-port',
      component: () => import('../views/display/PortDisplayView.vue'),
      meta: { displayBoard: true },
    },
    {
      path: '/display/vessel/:vesselId(\\d+)',
      name: 'display-vessel',
      component: () => import('../views/display/VesselDisplayView.vue'),
      meta: { displayBoard: true },
    },
    {
      path: '/voyages/:voyageId(\\d+)/tracking',
      name: 'voyage-tracking',
      component: () => import('../views/display/VoyageTrackingView.vue'),
    },
    {
      path: '/my/boarding/:reservationId(\\d+)',
      name: 'personal-boarding',
      component: () => import('../views/guidance/PersonalBoardingView.vue'),
    },
    {
      path: '/my/boarding/:reservationId(\\d+)/deck',
      name: 'personal-deck',
      component: () => import('../views/guidance/PersonalDeckView.vue'),
    },
    {
      path: '/admin',
      name: 'site-admin',
      component: () => import('../views/admin/SiteAdminView.vue'),
      meta: { adminLayout: true },
      beforeEnter: to => requireAdmin('ADMIN', to),
    },
    {
      path: '/admin/field',
      name: 'field-admin',
      component: () => import('../views/admin/FieldAdminView.vue'),
      meta: { adminLayout: true },
      beforeEnter: to => requireAdmin('FIELD_MANAGER', to),
    },
    {
      path: '/admin/vessel',
      name: 'vessel-admin',
      component: () => import('../views/admin/VesselAdminView.vue'),
      meta: { adminLayout: true },
      beforeEnter: to => requireAdmin('VESSEL_MANAGER', to),
    },
    {
      path: '/admin/super',
      name: 'super-admin',
      component: () => import('../views/admin/SuperAdminView.vue'),
      meta: { adminLayout: true },
      beforeEnter: to => requireAdmin('SUPER_ADMIN', to),
    },
    {
      path: '/',
      name: 'home',
      component: HomeView,
      beforeEnter(to) {
        if (!useAuthStore().loginId) return true
        return { name: 'member-home', hash: to.hash, query: to.query }
      },
    },
    {
      path: '/login',
      name: 'login',
      component: () => import('../views/auth/LoginView.vue'),
      beforeEnter(to) {
        const admin = useAdminAuthStore()
        if (admin.adminAccessToken()) return adminReturnTarget(to.query.returnTo, admin.role) ?? admin.destination()
        return useAuthStore().loginId ? { name: 'member-home' } : true
      },
    },
    {
      path: '/login/find-id',
      name: 'find-id',
      component: () => import('../views/auth/AccountRecoveryView.vue'),
      props: { kind: 'id' },
    },
    {
      path: '/auth/social/complete',
      name: 'social-complete',
      component: () => import('../views/auth/SocialCompleteView.vue'),
    },
    {
      path: '/login/find-password',
      name: 'find-password',
      component: () => import('../views/auth/AccountRecoveryView.vue'),
      props: { kind: 'password' },
    },
    {
      path: '/signup',
      name: 'signup',
      component: () => import('../views/auth/SignupView.vue'),
    },
    ...[
      { path: '/terms', name: 'terms', document: 'terms' },
      { path: '/privacy', name: 'privacy', document: 'privacy' },
      { path: '/privacy/consent', name: 'privacy-consent', document: 'privacyConsent' },
      { path: '/privacy/marketing', name: 'marketing-consent', document: 'marketing' },
    ].map(({ path, name, document }) => ({
      path, name, props: { document }, component: () => import('../views/public/LegalDocumentView.vue'),
    })),
    {
      path: '/member',
      name: 'member-home',
      component: HomeView,
      beforeEnter: () => useAuthStore().loginId ? true : { name: 'login' },
    },
    {
      path: '/mypage',
      name: 'my-page',
      component: () => import('../views/member/MyPageView.vue'),
      beforeEnter: () => useAuthStore().loginId ? true : { name: 'login' },
    },
    {
      path: '/islands/:destination',
      name: 'island-details',
      component: () => import('../views/public/IslandDetailsView.vue'),
      beforeEnter(to) {
        return DESTINATIONS.some(({ key }) => key === to.params.destination)
          ? true : { name: 'home', hash: '#islands' }
      },
    },
    {
      path: '/booking/lookup',
      name: 'booking-lookup',
      component: () => import('../views/public/BookingLookupView.vue'),
    },
    {
      path: '/booking',
      name: 'booking',
      component: () => import('../views/public/BookingView.vue'),
    },
    {
      path: '/booking/payment/:outcome(success|fail)',
      name: 'booking-payment-result',
      component: () => import('../views/public/BookingPaymentResultView.vue'),
    },
    {
      path: '/faq',
      name: 'faq',
      component: () => import('../views/public/FaqView.vue'),
    },
    {
      path: '/inquiries',
      name: 'inquiries',
      component: () => import('../views/public/InquiriesView.vue'),
    },
    {
      path: '/resources',
      name: 'resources',
      component: () => import('../views/public/ResourcesView.vue'),
    },
    {
      path: '/resources/:id(\\d+)',
      name: 'resource-details',
      component: () => import('../views/public/ResourcesView.vue'),
    },
    {
      path: '/notices',
      name: 'notices',
      component: () => import('../views/public/NoticesView.vue'),
    },
    {
      path: '/notices/:id(\\d+)',
      name: 'notice-details',
      component: () => import('../views/public/NoticesView.vue'),
    },
    {
      path: '/voyages/status',
      redirect: { name: 'voyage-regulations' },
    },
    {
      path: '/voyages/regulations',
      name: 'voyage-regulations',
      component: () => import('../views/public/VoyageRegulationsView.vue'),
    },
    {
      path: '/voyages/timetable',
      name: 'voyage-timetable',
      component: () => import('../views/public/OperationalVoyagesView.vue'),
    },
    {
      path: '/voyages/guide',
      name: 'voyage-guide',
      component: () => import('../views/public/OperationalVoyagesView.vue'),
    },
    {
      path: '/voyages/fares',
      name: 'voyage-fares',
      component: () => import('../views/public/VoyageFaresView.vue'),
    },
    {
      path: '/voyages/details',
      name: 'voyage-details',
      component: () => import('../views/public/VoyageDetailsView.vue'),
    },
  ],
  scrollBehavior: routeScrollPosition,
})
