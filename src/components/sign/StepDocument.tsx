import { useEffect, useRef } from "react";
import { ArrowLeft, ArrowRight, FileText, Files, Plus } from "lucide-react";
import { Button } from "../ui";
import { open as openDialog } from "@tauri-apps/plugin-dialog";
import { motion, AnimatePresence } from "framer-motion";
import { DropZone }     from "../DropZone";
import { PdfThumbnail } from "../PdfThumbnail";
import { CedulaMask }   from "../CedulaMask";
import { BatchSignList, type BatchFile } from "../BatchSignList";
import type { Preset } from "../../hooks/usePresets";

interface Props {
  profile: Preset;
  doc: string;
  setDoc: (d: string) => void;
  batchMode: boolean;
  setBatchMode: (b: boolean) => void;
  batchFiles: BatchFile[];
  setBatchFiles: React.Dispatch<React.SetStateAction<BatchFile[]>>;
  onBack: () => void;
  onNext: () => void;
}

export function StepDocument({
  profile, doc, setDoc, batchMode, setBatchMode,
  batchFiles, setBatchFiles, onBack, onNext,
}: Props) {
  const canContinue = batchMode
    ? batchFiles.filter((f) => f.status === "pending").length > 0
    : !!doc;

  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => { headingRef.current?.focus(); }, []);

  async function addBatchFiles() {
    const selected = await openDialog({
      multiple: true,
      filters: [{ name: "PDF", extensions: ["pdf"] }],
    });
    if (!selected) return;
    const paths = Array.isArray(selected) ? selected : [selected];
    const news: BatchFile[] = paths
      .filter((p) => !batchFiles.find((f) => f.ruta === p))
      .map((p) => ({
        id: Math.random().toString(36).slice(2),
        ruta: p,
        nombre: p.split(/[\\/]/).pop() ?? p,
        status: "pending" as const,
      }));
    setBatchFiles((prev) => [...prev, ...news]);
  }

  function removeFile(id: string) {
    setBatchFiles((prev) => prev.filter((f) => f.id !== id));
  }

  return (
    <div className="space-y-5">
      {/* Header */}
      <div>
        <button onClick={onBack}
          className="flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900 mb-4 transition-colors cursor-pointer">
          <ArrowLeft size={15} aria-hidden /> Cambiar perfil
        </button>
        <h2 ref={headingRef} tabIndex={-1} className="sr-only">Paso 1: Seleccionar documento</h2>

        {/* Perfil activo */}
        <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-4 flex items-center justify-between gap-4 flex-wrap">
          <div className="min-w-0 flex-1">
            <p className="text-sm font-bold text-slate-800 [overflow-wrap:anywhere]">{profile.nombre}</p>
            {(profile.certTitular || profile.certCedula) && (
              <p className="text-sm text-slate-600 mt-0.5 flex items-center gap-1.5 flex-wrap">
                {profile.certTitular && <span>{profile.certTitular}</span>}
                {profile.certTitular && profile.certCedula && <span aria-hidden>·</span>}
                {profile.certCedula && <CedulaMask cedula={profile.certCedula} />}
              </p>
            )}
          </div>
          {/* Toggle modo */}
          <div className="flex items-center gap-1 rounded-lg border border-slate-200 p-0.5 flex-shrink-0" role="group" aria-label="Cantidad de documentos">
            <button
              type="button"
              onClick={() => setBatchMode(false)}
              aria-pressed={!batchMode}
              className={[
                "flex items-center gap-1.5 px-3 py-1.5 rounded-md text-xs font-medium transition-all cursor-pointer",
                !batchMode ? "bg-blue-600 text-white shadow-sm" : "text-slate-600 hover:text-slate-800",
              ].join(" ")}
            >
              <FileText size={13} aria-hidden /> Un documento
            </button>
            <button
              type="button"
              onClick={() => setBatchMode(true)}
              aria-pressed={batchMode}
              className={[
                "flex items-center gap-1.5 px-3 py-1.5 rounded-md text-xs font-medium transition-all cursor-pointer",
                batchMode ? "bg-blue-600 text-white shadow-sm" : "text-slate-600 hover:text-slate-800",
              ].join(" ")}
            >
              <Files size={13} aria-hidden /> Varios documentos
            </button>
          </div>
        </div>
      </div>

      {/* Contenido según modo */}
      <AnimatePresence mode="wait">
        {!batchMode ? (
          <motion.div key="individual"
            initial={{ opacity: 0, x: -16 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0, x: 16 }}
            className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-3">
            <label className="text-xs font-semibold text-slate-600 uppercase tracking-wide flex items-center gap-2">
              <FileText size={14} aria-hidden /> Documento PDF a firmar
            </label>
            {doc ? (
              <div className="flex gap-4 items-start">
                <PdfThumbnail ruta={doc} />
                <div className="flex-1 min-w-0">
                  <DropZone
                    label="Cambiar documento"
                    accept={["pdf"]}
                    value={doc}
                    onChange={(p) => { setDoc(p); }}
                  />
                </div>
              </div>
            ) : (
              <DropZone
                label="Arrastra un PDF o haz clic para seleccionarlo"
                accept={["pdf"]}
                value=""
                onChange={(p) => setDoc(p)}
              />
            )}
          </motion.div>
        ) : (
          <motion.div key="batch"
            initial={{ opacity: 0, x: 16 }} animate={{ opacity: 1, x: 0 }} exit={{ opacity: 0, x: -16 }}
            className="space-y-3">
            <BatchSignList files={batchFiles} onRemove={removeFile} />
            <button type="button" onClick={addBatchFiles}
              className="w-full flex items-center justify-center gap-2 py-3.5 rounded-xl border-2 border-dashed border-slate-300 hover:border-blue-400 hover:bg-blue-50/50 text-slate-700 hover:text-blue-700 text-sm font-medium transition-all cursor-pointer">
              <Plus size={15} aria-hidden /> Agregar PDFs al lote
            </button>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Acción */}
      <div className="flex justify-end">
        <Button onClick={onNext} disabled={!canContinue} size="lg" icon={<ArrowRight size={14} aria-hidden />}>
          Continuar
        </Button>
      </div>
    </div>
  );
}
