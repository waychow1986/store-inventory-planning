import { Navigate, Route, Routes } from 'react-router';
import { AuthProvider } from './auth/AuthContext';
import { Layout } from './components/Layout';
import { ToastProvider } from './components/Toast';
import { LoginPage } from './pages/LoginPage';
import { ParamsPage } from './pages/ParamsPage';
import { ImportPage } from './pages/ImportPage';
import { BatchesPage } from './pages/BatchesPage';
import { SuggestionsPage } from './pages/SuggestionsPage';
import { ExportDownloadPage } from './pages/ExportDownloadPage';

export function App() {
  return (
    <ToastProvider>
      <AuthProvider>
        <Routes>
          <Route path="/login" element={<LoginPage />} />
          <Route element={<Layout />}>
            <Route path="/params" element={<ParamsPage />} />
            <Route path="/imports" element={<ImportPage />} />
            <Route path="/batches" element={<BatchesPage />} />
            <Route path="/suggestions" element={<SuggestionsPage />} />
            <Route path="/exports/:exportId" element={<ExportDownloadPage />} />
          </Route>
          <Route path="*" element={<Navigate to="/params" replace />} />
        </Routes>
      </AuthProvider>
    </ToastProvider>
  );
}
