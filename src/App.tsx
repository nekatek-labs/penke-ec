import { useState, useEffect } from "react";
import { BrowserRouter, Routes, Route, useLocation, useNavigate } from "react-router-dom";
import { AnimatePresence, motion } from "framer-motion";
import { Sidebar }          from "./components/Sidebar";
import { ToastProvider }    from "./components/Toast";
import { OnboardingFlow }   from "./components/OnboardingFlow";
import { HomePage }         from "./pages/HomePage";
import { FirmarPage }       from "./pages/FirmarPage";
import { VerificarPage }    from "./pages/VerificarPage";
import { ValidarPage }      from "./pages/ValidarPage";
import { usePresets }       from "./hooks/usePresets";
import { useAppUpdater }   from "./hooks/useAppUpdater";
import { AppUpdater }      from "./components/AppUpdater";
import { ErrorBoundary }   from "./components/ErrorBoundary";

function AnimatedRoutes() {
  const location = useLocation();
  const navigate = useNavigate();
  return (
    <ErrorBoundary resetKey={location.pathname} onGoHome={() => navigate("/")}>
    <AnimatePresence mode="wait">
      <motion.div
        key={location.pathname}
        initial={{ opacity: 0, y: 10 }}
        animate={{ opacity: 1, y: 0 }}
        exit={{ opacity: 0, y: -6 }}
        transition={{ duration: 0.16 }}
      >
        <Routes location={location}>
          <Route path="/"          element={<HomePage />} />
          <Route path="/firmar"    element={<FirmarPage />} />
          <Route path="/verificar" element={<VerificarPage />} />
          <Route path="/validar"   element={<ValidarPage />} />
        </Routes>
      </motion.div>
    </AnimatePresence>
    </ErrorBoundary>
  );
}

function AppShell() {
  const navigate = useNavigate();
  const { presets, savePreset } = usePresets();
  const [onboarding, setOnboarding] = useState(presets.length === 0);
  const [pendingSign, setPendingSign] = useState(false);
  const updater = useAppUpdater();

  useEffect(() => {
    if (presets.length === 0) setOnboarding(true);
  }, [presets.length]);

  useEffect(() => {
    if (!onboarding && pendingSign && presets.length > 0) {
      setPendingSign(false);
      navigate("/firmar");
    }
  }, [onboarding, pendingSign, presets.length, navigate]);

  if (onboarding) {
    return (
      <div className="min-h-screen bg-gradient-to-br from-slate-50 via-white to-blue-50 flex items-center justify-center p-4 sm:p-8">
        <ErrorBoundary>
        <OnboardingFlow
          onComplete={(p) => { savePreset(p); setOnboarding(false); }}
          onAddAnother={(p) => savePreset(p)}
          onCompleteAndSign={(p) => { savePreset(p); setOnboarding(false); setPendingSign(true); }}
        />
        </ErrorBoundary>
      </div>
    );
  }

  return (
    <div className="flex min-h-screen">
      <Sidebar onCheckUpdates={() => { void updater.checkForUpdates(false); }} />
      <main className="min-w-0 flex-1 overflow-y-auto p-4 sm:p-6 lg:p-8">
        <AnimatedRoutes />
      </main>
      <AppUpdater
        state={updater.state}
        version={updater.update?.version}
        notes={updater.update?.body}
        progress={updater.progress}
        error={updater.error}
        onCheck={() => { void updater.checkForUpdates(false); }}
        onInstall={() => { void updater.installUpdate(); }}
        onClose={updater.dismissUpdate}
      />
    </div>
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <ToastProvider />
      <AppShell />
    </BrowserRouter>
  );
}
