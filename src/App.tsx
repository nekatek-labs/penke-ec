import { useState, useEffect, useRef } from "react";
import { BrowserRouter, Routes, Route, useLocation, useNavigate } from "react-router-dom";
import { motion } from "framer-motion";
import { Sidebar }           from "./components/Sidebar";
import { ToastProvider }     from "./components/Toast";
import { OnboardingFlow }    from "./components/OnboardingFlow";
import { HomePage }          from "./pages/HomePage";
import { FirmarPage }        from "./pages/FirmarPage";
import { PerfilesPage }      from "./pages/PerfilesPage";
import { VerificarPage }     from "./pages/VerificarPage";
import { ValidarPage }       from "./pages/ValidarPage";
import { HistorialPage }     from "./pages/HistorialPage";
import { IaPage }            from "./pages/IaPage";
import { usePresets }        from "./hooks/usePresets";
import { useAppUpdater }     from "./hooks/useAppUpdater";
import { AppUpdater }        from "./components/AppUpdater";
import { ErrorBoundary }     from "./components/ErrorBoundary";
import { GlobalFileDrop }    from "./components/GlobalFileDrop";
import { KeyboardShortcuts } from "./components/KeyboardShortcuts";

/**
 * Transición instantánea sin desmontaje en blanco (evita el vacío temporal entre
 * secciones de AnimatePresence mode="wait").
 */
function AnimatedRoutes() {
  const location = useLocation();
  const navigate = useNavigate();
  return (
    <ErrorBoundary resetKey={location.pathname} onGoHome={() => navigate("/")}>
      <motion.div
        key={location.pathname}
        initial={{ opacity: 0.92, y: 4 }}
        animate={{ opacity: 1, y: 0 }}
        transition={{ duration: 0.12 }}
      >
        <Routes location={location}>
          <Route path="/"          element={<HomePage />} />
          <Route path="/firmar"    element={<FirmarPage />} />
          <Route path="/perfiles"  element={<PerfilesPage />} />
          <Route path="/verificar" element={<VerificarPage />} />
          <Route path="/validar"   element={<ValidarPage />} />
          <Route path="/historial" element={<HistorialPage />} />
          <Route path="/ia"        element={<IaPage />} />
        </Routes>
      </motion.div>
    </ErrorBoundary>
  );
}

function AppShell() {
  const navigate = useNavigate();
  const { presets, savePreset } = usePresets();
  const [onboarding, setOnboarding] = useState(presets.length === 0);
  const [pendingSign, setPendingSign] = useState(false);
  const updater = useAppUpdater();
  const [atajos, setAtajos] = useState(false);
  const location = useLocation();
  const mainRef = useRef<HTMLElement>(null);
  const primeraRuta = useRef(true);

  // Al cambiar de sección, el foco va al contenido (lectores de pantalla y teclado)
  useEffect(() => {
    if (primeraRuta.current) { primeraRuta.current = false; return; }
    mainRef.current?.focus({ preventScroll: true });
    mainRef.current?.scrollTo({ top: 0 });
  }, [location.pathname]);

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
      <a href="#contenido"
        className="sr-only focus:not-sr-only focus:fixed focus:top-3 focus:left-3 focus:z-[60] focus:px-4 focus:py-2 focus:rounded-lg focus:bg-blue-600 focus:text-white focus:text-sm focus:font-semibold">
        Saltar al contenido
      </a>
      <GlobalFileDrop />
      <KeyboardShortcuts open={atajos} onOpenChange={setAtajos} />
      <Sidebar
        onCheckUpdates={() => { void updater.checkForUpdates(false); }}
        onShowShortcuts={() => setAtajos(true)}
      />
      <main id="contenido" ref={mainRef} tabIndex={-1} className="min-w-0 flex-1 overflow-y-auto p-4 sm:p-6 lg:p-8 focus:outline-none">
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
