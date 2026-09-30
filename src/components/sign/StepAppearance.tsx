import { useState, useEffect, useRef } from "react";
import { ArrowLeft, ArrowRight, Crosshair, CheckCircle2 } from "lucide-react";
import { Button } from "../ui";
import { PdfViewerModal } from "../PdfViewerModal";
import type { Preset } from "../../hooks/usePresets";
import type { StampPos } from "./SignWizard";

interface Props {
  profile: Preset;
  doc: string;
  stampPos: StampPos | null;
  setStampPos: (pos: StampPos | null) => void;
  onBack: () => void;
  onNext: () => void;
}

export function StepAppearance({ profile, doc, stampPos, setStampPos, onBack, onNext }: Props) {
  const [showViewer, setShowViewer] = useState(false);

  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => { headingRef.current?.focus(); }, []);

  return (
    <div className="space-y-5">
      {showViewer && (
        <PdfViewerModal
          ruta={doc}
          onClose={() => setShowViewer(false)}
          onConfirmPosition={(pagina, left, bottom, scale) => {
            setStampPos({ pagina, left, bottom, scale });
            setShowViewer(false);
          }}
          initialStamp={stampPos}
          estampado={profile.estampado}
          titular={profile.certTitular || profile.nombre}
        />
      )}

      <div>
        <button
          onClick={onBack}
          className="flex items-center gap-1.5 text-sm text-slate-500 hover:text-slate-700 mb-4 transition-colors">
          <ArrowLeft size={15} /> Documento
        </button>
        <h2 ref={headingRef} tabIndex={-1} className="text-base font-bold text-slate-800">
          ¿Dónde va la firma en el documento?
        </h2>
        <p className="text-sm text-slate-600 mt-1">
          Abre el documento y haz clic donde quieres tu firma. Si el espacio es pequeño, puedes achicarla.
        </p>
      </div>

      {stampPos ? (
        <div className="flex items-center justify-between gap-4 px-5 py-4 rounded-2xl border border-green-200 bg-green-50">
          <div className="flex items-center gap-3">
            <CheckCircle2 size={20} className="text-green-600 flex-shrink-0" aria-hidden />
            <p className="text-sm text-slate-700">
              Firma en la <strong>página {stampPos.pagina}</strong>
              {stampPos.scale !== 1 && <> · tamaño {Math.round(stampPos.scale * 100)}%</>}
            </p>
          </div>
          <Button variant="secondary" size="sm" onClick={() => setShowViewer(true)}>Cambiar</Button>
        </div>
      ) : (
        <button
          onClick={() => setShowViewer(true)}
          className="w-full flex items-center justify-center gap-2 px-4 py-6 rounded-2xl border-2 border-dashed border-blue-300 bg-blue-50/50 text-sm font-semibold text-blue-700 hover:border-blue-500 hover:bg-blue-50 transition-colors"
        >
          <Crosshair size={16} aria-hidden /> Ubicar la firma en el documento
        </button>
      )}

      <div className="flex justify-between">
        <Button variant="secondary" onClick={onBack} icon={<ArrowLeft size={14} />}>Atrás</Button>
        <Button onClick={onNext} size="lg" disabled={!stampPos} icon={<ArrowRight size={14} />}>Continuar</Button>
      </div>
    </div>
  );
}
