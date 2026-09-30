import { useState } from "react";
import { AnimatePresence, motion } from "framer-motion";
import type { Preset } from "../../hooks/usePresets";
import type { BatchFile } from "../BatchSignList";
import { StepDocument }   from "./StepDocument";
import { StepAppearance } from "./StepAppearance";
import { StepReview }     from "./StepReview";
import { StepResult }     from "./StepResult";
import type { FirmarResponse } from "../../lib/api";

/** Posición del sello en coords PDF (lower-left). El backend convierte al anclaje nativo de FirmaEC. */
/** Posición del sello en puntos PDF (esquina inferior izquierda) y escala proporcional (1 = 170 × 56 pt). */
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

/** "Paso 2 de 3 · Posición del sello" y una barra por paso; el resultado no cuenta como paso. */
function StepHeader({ steps, index }: { steps: WizardStep[]; index: number }) {
  const pasos = steps.filter((s) => s !== "result");
  if (steps[index] === "result") return null;
  return (
    <nav aria-label="Progreso de la firma" className="mb-6">
      <p className="text-xs font-medium text-slate-600 mb-2">
        Paso {index + 1} de {pasos.length} · <span className="text-slate-800">{STEP_LABELS[steps[index]]}</span>
      </p>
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
  enter: { opacity: 0, x: 24 },
  center: { opacity: 1, x: 0 },
  exit: { opacity: 0, x: -24 },
};

export function SignWizard({ profile, onBack, initialDocument = "" }: {
  profile: Preset;
  onBack: () => void;
  initialDocument?: string;
}) {
  const hasStamp = !!profile.estampado;
  const steps: WizardStep[] = hasStamp
    ? ["document", "appearance", "review", "result"]
    : ["document", "review", "result"];

  const [stepIndex, setStepIndex] = useState(0);
  const currentStep = steps[stepIndex];

  const [doc,        setDoc]        = useState(initialDocument);
  const [batchFiles, setBatchFiles] = useState<BatchFile[]>([]);
  const [batchMode,  setBatchMode]  = useState(false);
  const [stampPos,   setStampPos]   = useState<StampPos | null>(null);
  const [result,     setResult]     = useState<SignResult | null>(null);

  function goNext() { setStepIndex((i) => Math.min(i + 1, steps.length - 1)); }
  function goBack() {
    if (stepIndex === 0) { onBack(); return; }
    setStepIndex((i) => i - 1);
  }

  function restart() {
    setDoc(""); setBatchFiles([]); setStampPos(null); setResult(null);
    setStepIndex(0);
  }

  return (
    <div className="max-w-2xl mx-auto">
      <StepHeader steps={steps} index={stepIndex} />
      <AnimatePresence mode="wait">
        <motion.div
          key={currentStep}
          variants={slideVariants}
          initial="enter" animate="center" exit="exit"
          transition={{ duration: 0.2 }}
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
              stampPos={stampPos} setStampPos={setStampPos}
              onBack={goBack} onNext={goNext}
            />
          )}
          {currentStep === "review" && (
            <StepReview
              profile={profile}
              doc={doc}
              batchMode={batchMode}
              batchFiles={batchFiles} setBatchFiles={setBatchFiles}
              stampPos={stampPos}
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
