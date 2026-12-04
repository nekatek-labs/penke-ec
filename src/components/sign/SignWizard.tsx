import { useState } from "react";
import { AnimatePresence, motion } from "framer-motion";
import { X } from "lucide-react";
import type { Preset } from "../../hooks/usePresets";
import type { BatchFile } from "../BatchSignList";
import { Button, Dialog } from "../ui";
import { StepDocument }   from "./StepDocument";
import { StepAppearance } from "./StepAppearance";
import { StepReview }     from "./StepReview";
import { StepResult }     from "./StepResult";
import type { FirmarResponse } from "../../lib/api";

/** Posición de una firma visible en puntos PDF (esquina inferior izquierda) y escala proporcional (1 = 170 × 56 pt). */
export interface StampPos { pagina: number; left: number; bottom: number; scale: number; }

export type SignResult =
  | { kind: "single"; response: FirmarResponse }
  | { kind: "batch"; completed: BatchFile[]; failed: BatchFile[]; outputFolder: string };

type WizardStep = "document" | "appearance" | "review" | "result";

const STEP_LABELS: Record<WizardStep, string> = {
  document: "Documento",
  appearance: "Posición del sello",
  review: "Revisar y firmar",
  result: "Listo",
};

/** "Paso 2 de 3 · Posición del sello", barra de progreso y acción explícita "Cancelar firma". */
function StepHeader({
  steps,
  index,
  onRequestCancel,
}: {
  steps: WizardStep[];
  index: number;
  onRequestCancel: () => void;
}) {
  const pasos = steps.filter((s) => s !== "result");
  if (steps[index] === "result") return null;
  return (
    <nav aria-label="Progreso de la firma" className="mb-6">
      <div className="flex items-center justify-between gap-3 mb-2">
        <p className="text-sm font-medium text-slate-600">
          Paso {index + 1} de {pasos.length} ·{" "}
          <span className="font-semibold text-slate-800">{STEP_LABELS[steps[index]]}</span>
        </p>
        <button
          type="button"
          onClick={onRequestCancel}
          className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-xs font-medium text-slate-600 hover:text-red-700 hover:bg-red-50 transition-colors cursor-pointer"
        >
          <X size={14} aria-hidden /> Cancelar firma
        </button>
      </div>
      <ol className="flex gap-1.5">
        {pasos.map((s, i) => (
          <li key={s} className="flex-1" aria-current={i === index ? "step" : undefined}>
            <span className={`block h-1.5 rounded-full ${i <= index ? "bg-blue-600" : "bg-slate-200"}`} aria-hidden />
            <span className="sr-only">{STEP_LABELS[s]}{i < index ? " (completado)" : ""}</span>
          </li>
        ))}
      </ol>
    </nav>
  );
}

const slideVariants = {
  enter: { opacity: 0, x: 20 },
  center: { opacity: 1, x: 0 },
  exit: { opacity: 0, x: -20 },
};

export function SignWizard({ profile, onBack, initialDocument = "" }: {
  profile: Preset;
  onBack: () => void;
  initialDocument?: string;
}) {
  const hasStamp = !!profile.estampado;
  const [batchMode, setBatchMode] = useState(false);

  // En lote no hay posicionamiento individual por hoja
  const steps: WizardStep[] = hasStamp && !batchMode
    ? ["document", "appearance", "review", "result"]
    : ["document", "review", "result"];

  const [stepIndex, setStepIndex] = useState(0);
  const safeIndex = Math.min(stepIndex, steps.length - 1);
  const currentStep = steps[safeIndex];

  const [doc,        setDocState]   = useState(initialDocument);
  const [batchFiles, setBatchFiles] = useState<BatchFile[]>([]);
  const [stamps,     setStamps]     = useState<StampPos[]>([]);
  const [folderOverride, setFolderOverride] = useState<string | undefined>(undefined);
  const [result,     setResult]     = useState<SignResult | null>(null);
  const [confirmCancel, setConfirmCancel] = useState(false);

  const hasProgress = Boolean(doc) || batchFiles.length > 0 || stamps.length > 0;

  function setDoc(nextDoc: string) {
    setDocState((prev) => {
      if (prev && prev !== nextDoc) setStamps([]);
      return nextDoc;
    });
  }

  function goNext() { setStepIndex((i) => Math.min(i + 1, steps.length - 1)); }
  function goBack() {
    if (safeIndex === 0) { onBack(); return; }
    setStepIndex((i) => Math.max(0, i - 1));
  }

  function handleRequestCancel() {
    if (!hasProgress) {
      onBack();
      return;
    }
    setConfirmCancel(true);
  }

  function confirmCancelWizard() {
    setConfirmCancel(false);
    setDocState("");
    setBatchFiles([]);
    setStamps([]);
    setResult(null);
    onBack();
  }

  function restart() {
    setDocState(""); setBatchFiles([]); setStamps([]); setResult(null);
    setStepIndex(0);
  }

  return (
    <div className="max-w-2xl mx-auto">
      <Dialog
        open={confirmCancel}
        onClose={() => setConfirmCancel(false)}
        title="¿Cancelar el proceso de firma?"
      >
        <p className="text-sm text-slate-700 leading-relaxed">
          Se descartará la selección actual del documento
          {stamps.length > 0 ? " y la ubicación elegida para el sello" : ""}. Tu archivo PDF original y tu perfil de firma se mantienen sin cambios.
        </p>
        <div className="flex justify-end gap-2 mt-6">
          <Button variant="secondary" onClick={() => setConfirmCancel(false)}>
            Seguir firmando
          </Button>
          <Button variant="danger" onClick={confirmCancelWizard}>
            Sí, cancelar firma
          </Button>
        </div>
      </Dialog>

      <StepHeader steps={steps} index={safeIndex} onRequestCancel={handleRequestCancel} />
      <AnimatePresence mode="wait">
        <motion.div
          key={currentStep}
          variants={slideVariants}
          initial="enter" animate="center" exit="exit"
          transition={{ duration: 0.16 }}
        >
          {currentStep === "document" && (
            <StepDocument
              profile={profile}
              doc={doc} setDoc={setDoc}
              batchMode={batchMode} setBatchMode={setBatchMode}
              batchFiles={batchFiles} setBatchFiles={setBatchFiles}
              onBack={goBack} onNext={goNext}
            />
          )}
          {currentStep === "appearance" && (
            <StepAppearance
              profile={profile}
              doc={doc}
              stamps={stamps} setStamps={setStamps}
              onBack={goBack} onNext={goNext}
            />
          )}
          {currentStep === "review" && (
            <StepReview
              profile={profile}
              doc={doc}
              batchMode={batchMode}
              batchFiles={batchFiles} setBatchFiles={setBatchFiles}
              stamps={stamps}
              setStamps={setStamps}
              folderOverride={folderOverride}
              setFolderOverride={setFolderOverride}
              onBack={goBack}
              onDone={(res) => { setResult(res); goNext(); }}
            />
          )}
          {currentStep === "result" && result && (
            <StepResult
              result={result}
              onSignAnother={restart}
              onBack={onBack}
            />
          )}
        </motion.div>
      </AnimatePresence>
    </div>
  );
}
