import React, { useEffect, Suspense } from 'react';
import { BrowserRouter, Routes, Route, useLocation } from 'react-router-dom';
import { AuthProvider } from './context/AuthContext';
import { ProtectedRoute } from './components/common/ProtectedRoute';
import { RouteErrorBoundary } from './components/common/RouteErrorBoundary';
import { lazyWithRetry } from './components/common/routeErrorUtils';

// Route-level code-splitting: secondary and feature routes are loaded dynamically with retry support
const HomePage = lazyWithRetry(() => import('./pages/HomePage'));
const ExplorePage = lazyWithRetry(() => import('./pages/ExplorePage'));
const HowItWorksPage = lazyWithRetry(() => import('./pages/HowItWorksPage'));
const AboutPage = lazyWithRetry(() => import('./pages/AboutPage'));
const ContactPage = lazyWithRetry(() => import('./pages/ContactPage'));
const LoginPage = lazyWithRetry(() => import('./pages/LoginPage'));
const RegisterPage = lazyWithRetry(() => import('./pages/RegisterPage'));
const DashboardPage = lazyWithRetry(() => import('./pages/DashboardPage'));
const MyReportsPage = lazyWithRetry(() => import('./pages/MyReportsPage').then(m => ({ default: m.MyReportsPage })));
const NewReportPage = lazyWithRetry(() => import('./pages/NewReportPage').then(m => ({ default: m.NewReportPage })));
const MyDisputesPage = lazyWithRetry(() => import('./pages/MyDisputesPage').then(m => ({ default: m.MyDisputesPage })));
const AdminLayout = lazyWithRetry(() => import('./pages/admin/AdminLayout').then(m => ({ default: m.AdminLayout })));
const AdminOverviewPage = lazyWithRetry(() => import('./pages/admin/AdminOverviewPage').then(m => ({ default: m.AdminOverviewPage })));
const AdminUsersPage = lazyWithRetry(() => import('./pages/admin/AdminUsersPage').then(m => ({ default: m.AdminUsersPage })));
const AdminPlacesPage = lazyWithRetry(() => import('./pages/admin/AdminPlacesPage').then(m => ({ default: m.AdminPlacesPage })));
const AdminReportsPage = lazyWithRetry(() => import('./pages/admin/AdminReportsPage').then(m => ({ default: m.AdminReportsPage })));
const AdminVerificationsPage = lazyWithRetry(() => import('./pages/admin/AdminVerificationsPage').then(m => ({ default: m.AdminVerificationsPage })));
const AdminDisputesPage = lazyWithRetry(() => import('./pages/admin/AdminDisputesPage').then(m => ({ default: m.AdminDisputesPage })));
const AdminBusinessClaimsPage = lazyWithRetry(() => import('./pages/admin/AdminBusinessClaimsPage').then(m => ({ default: m.AdminBusinessClaimsPage })));
const AdminDataManagementPage = lazyWithRetry(() => import('./pages/admin/AdminDataManagementPage').then(m => ({ default: m.AdminDataManagementPage })));
const AdminAuditLogsPage = lazyWithRetry(() => import('./pages/admin/AdminAuditLogsPage').then(m => ({ default: m.AdminAuditLogsPage })));
const AdminSettingsPage = lazyWithRetry(() => import('./pages/admin/AdminSettingsPage').then(m => ({ default: m.AdminSettingsPage })));
const BusinessPage = lazyWithRetry(() => import('./pages/BusinessPage'));
const NotificationsPage = lazyWithRetry(() => import('./pages/NotificationsPage'));
const NotificationSettingsPage = lazyWithRetry(() => import('./pages/NotificationSettingsPage'));
const AiAssistantPage = lazyWithRetry(() => import('./pages/AiAssistantPage'));
const NotFoundPage = lazyWithRetry(() => import('./pages/NotFoundPage'));

/**
 * Accessible page loading fallback for route-level Suspense boundaries.
 * Adheres to WCAG 2.2 AA status indicator requirements.
 */
const PageLoadingFallback: React.FC = () => (
  <div
    role="status"
    aria-live="polite"
    aria-label="Loading page content"
    className="min-h-[50vh] flex flex-col items-center justify-center p-8 text-center"
  >
    <div className="w-10 h-10 border-4 border-[#0F766E]/20 border-t-[#0F766E] rounded-full animate-spin mb-4" />
    <p className="text-sm font-semibold text-[#486581]">Loading content...</p>
    <span className="sr-only">Please wait while the page loads</span>
  </div>
);

/**
 * Automatically scrolls to top on route change.
 */
function ScrollToTop() {
  const { pathname } = useLocation();

  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);

  return null;
}

const RoutedContent: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const { pathname } = useLocation();
  return (
    <RouteErrorBoundary locationKey={pathname}>
      <Suspense fallback={<PageLoadingFallback />}>
        {children}
      </Suspense>
    </RouteErrorBoundary>
  );
};

export const App: React.FC = () => {
  return (
    <BrowserRouter>
      <AuthProvider>
        <ScrollToTop />
        <RoutedContent>
          <Routes>
          {/* Public Routes */}
          <Route path="/" element={<HomePage />} />
          <Route path="/explore" element={<ExplorePage />} />
          <Route path="/assistant" element={<AiAssistantPage />} />
          <Route path="/ai-assistant" element={<AiAssistantPage />} />
          <Route path="/how-it-works" element={<HowItWorksPage />} />
          <Route path="/about" element={<AboutPage />} />
          <Route path="/contact" element={<ContactPage />} />
          <Route path="/login" element={<LoginPage />} />
          <Route path="/register" element={<RegisterPage />} />

          {/* Protected Routes */}
          <Route
            path="/dashboard"
            element={
              <ProtectedRoute>
                <DashboardPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/reports/new"
            element={
              <ProtectedRoute>
                <NewReportPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/reports"
            element={
              <ProtectedRoute>
                <MyReportsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/my-reports"
            element={
              <ProtectedRoute>
                <MyReportsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/my-disputes"
            element={
              <ProtectedRoute>
                <MyDisputesPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/disputes"
            element={
              <ProtectedRoute>
                <MyDisputesPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/notifications"
            element={
              <ProtectedRoute>
                <NotificationsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/notifications/settings"
            element={
              <ProtectedRoute>
                <NotificationSettingsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/admin"
            element={
              <ProtectedRoute allowedRoles={['ROLE_ADMIN']}>
                <AdminLayout />
              </ProtectedRoute>
            }
          >
            <Route index element={<AdminOverviewPage />} />
            <Route path="users" element={<AdminUsersPage />} />
            <Route path="places" element={<AdminPlacesPage />} />
            <Route path="reports" element={<AdminReportsPage />} />
            <Route path="verifications" element={<AdminVerificationsPage />} />
            <Route path="disputes" element={<AdminDisputesPage />} />
            <Route path="business-claims" element={<AdminBusinessClaimsPage />} />
            <Route path="data-management" element={<AdminDataManagementPage />} />
            <Route path="audit-logs" element={<AdminAuditLogsPage />} />
            <Route path="settings" element={<AdminSettingsPage />} />
          </Route>
          <Route
            path="/business"
            element={
              <ProtectedRoute allowedRoles={['ROLE_BUSINESS', 'ROLE_BUSINESS_OWNER', 'ROLE_ADMIN']}>
                <BusinessPage />
              </ProtectedRoute>
            }
          />

          {/* Catch-all 404 */}
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
        </RoutedContent>
      </AuthProvider>
    </BrowserRouter>
  );
};

export default App;
