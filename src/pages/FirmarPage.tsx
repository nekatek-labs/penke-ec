import { useState, useEffect, useRef } from "react";
import { motion, AnimatePresence } from "framer-motion";
import { useLocation, useNavigate } from "react-router-dom";
import { invoke } from "@tauri-apps/api/core";
import { Plus, Settings2 } from "lucide-react";

import { toast } from "../components/Toast";
import { usePresets, claveStoreKey, type Preset } from "../hooks/usePresets";
import { secureStore } from "../lib/secureStore";
import { certStatus } from "../lib/certUtils";
import { SignWizard } from "../components/sign/SignWizard";
import { ProfileCard, NewProfileForm, EditProfileForm } from "./PerfilesPage";

type ViewMode = "profiles" | "new-profile" | "edit-profile" | "sign";

export function FirmarPage() {
  const { presets, savePreset, deletePreset, updatePreset } = usePresets();
  const location = useLocation();
  const navigate = useNavigate();
  const [initialDoc, setInitialDoc] = useState("");
  const [initialCert, setInitialCert] = useState("");
  const [defaultDocs, setDefaultDocs] = useState("");
  const consumedKey = useRef<string | null>(null);
  const [wizardKey, setWizardKey] = useState(0);

  // Si solo hay un perfil vigente y no se pidió otra acción, abrir directamente el paso 1
  const singleValidProfile =
    presets.length === 1 && certStatus(presets[0].certValidoHasta).variant !== "expired"
      ? presets[0]
      : null;

  const [view, setView] = useState<ViewMode>(() => (singleValidProfile ? "sign" : "profiles"));
  const [activeProfile, setActiveProfile] = useState<Preset | null>(() => singleValidProfile);
  const [editingProfile, setEditingProfile] = useState<Preset | null>(null);

  useEffect(() => {
    invoke<string>("carpeta_penke_defecto")
      .then((d) => { if (d) setDefaultDocs(d); })
      .catch(() => {});
  }, []);

  useEffect(() => {
    if (!location.state || consumedKey.current === location.key) return;
    consumedKey.current = location.key;
    const { profileId, doc: stateDoc, action, cert: stateCert } = (location.state ?? {}) as {
      profileId?: string;
      doc?: string;
      action?: string;
      cert?: string;
    };
    if (action === "new") {
      setInitialCert(stateCert ?? "");
      setView("new-profile");
      return;
    }
    if (stateCert) {
      const matching = presets.find((p) => p.cert === stateCert);
      if (matching) {
        setActiveProfile(matching);
        setInitialDoc(stateDoc ?? "");
        setWizardKey((k) => k + 1);
        setView("sign");
      } else {
        setInitialCert(stateCert);
        setView("new-profile");
      }
      return;
    }
    const lastUsed = localStorage.getItem("firmaec.lastProfile");
    const profile = presets.find((p) => p.id === (profileId ?? lastUsed)) ?? (profileId ? undefined : presets[0]);
    if (!profile) return;
    if (action === "edit") {
      setEditingProfile(profile);
      setView("edit-profile");
    } else {
      setActiveProfile(profile);
      setInitialDoc(stateDoc ?? "");
      setWizardKey((k) => k + 1);
      setView("sign");
    }
  }, [presets, location.state, location.key]);

  const previousLugar = presets.find((p) => p.lugar?.trim())?.lugar ?? "";

  if (view === "new-profile") {
    return (
      <NewProfileForm
        initialCert={initialCert}
        previousLugar={previousLugar}
        onSave={(p) => {
          savePreset(p);
          setInitialCert("");
          setView("profiles");
          toast(`Perfil "${p.nombre}" creado`, "success");
        }}
        onCancel={() => {
          setInitialCert("");
          setView("profiles");
        }}
      />
    );
  }

  if (view === "edit-profile" && editingProfile) {
    return (
      <EditProfileForm
        profile={editingProfile}
        defaultDocs={defaultDocs}
        onSave={(updates) => {
          updatePreset(editingProfile.id, updates);
          setEditingProfile(null);
          setView("profiles");
          toast("Perfil actualizado", "success");
        }}
        onCancel={() => { setEditingProfile(null); setView("profiles"); }}
      />
    );
  }

  if (view === "sign" && activeProfile) {
    return (
      <SignWizard
        profile={activeProfile}
        onBack={() => { setActiveProfile(null); setView("profiles"); }}
        key={wizardKey}
        initialDocument={initialDoc}
      />
    );
  }

  return (
    <div className="max-w-3xl mx-auto space-y-6">
      <div className="flex items-start justify-between gap-4 flex-wrap">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">Firmar PDF</h1>
          <p className="text-sm text-slate-600 mt-1">Elige el perfil con el que vas a firmar este documento.</p>
        </div>
        <div className="flex items-center gap-2">
          <button
            type="button"
            onClick={() => navigate("/perfiles")}
            className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl border border-slate-300 bg-white hover:bg-slate-50 text-slate-700 text-sm font-medium transition-colors cursor-pointer"
          >
            <Settings2 size={15} aria-hidden /> Administrar perfiles
          </button>
          <button
            type="button"
            onClick={() => setView("new-profile")}
            className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold transition-all shadow-sm cursor-pointer"
          >
            <Plus size={15} aria-hidden /> Nuevo perfil
          </button>
        </div>
      </div>

      <motion.div layout className="grid grid-cols-1 sm:grid-cols-2 gap-4">
        <AnimatePresence>
          {presets.map((p) => (
            <motion.div
              key={p.id}
              layout
              initial={{ opacity: 0, scale: 0.96 }}
              animate={{ opacity: 1, scale: 1 }}
              exit={{ opacity: 0, scale: 0.96 }}
              className="h-full"
            >
              <ProfileCard
                profile={p}
                defaultDocs={defaultDocs}
                onSelect={() => {
                  localStorage.setItem("firmaec.lastProfile", p.id);
                  setActiveProfile(p);
                  setView("sign");
                }}
                onDelete={() => {
                  secureStore.remove(claveStoreKey(p.cert));
                  deletePreset(p.id);
                }}
                onEdit={() => { setEditingProfile(p); setView("edit-profile"); }}
              />
            </motion.div>
          ))}
        </AnimatePresence>
      </motion.div>
    </div>
  );
}
