import { useState, useEffect, useRef } from "react";
import { ArrowLeft, ArrowRight, Crosshair } from "lucide-react";
import { Button } from "../ui";
import { PdfViewerModal } from "../PdfViewerModal";
import { StampPlacementPreview } from "../StampPlacementPreview";
import type { Preset } from "../../hooks/usePresets";
import type { StampPos } from "./SignWizard";

interface Props {
  profile: Preset;
  doc: string;
  stamps: StampPos[];
  setStamps: (stamps: StampPos[]) => void;
  onBack: () => void;
  onNext: () => void;
}

export function StepAppearance({ profile, doc, stamps, setStamps, onBack, onNext }: Props) {
  const [showViewer, setShowViewer] = useState(false);

  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => { headingRef.current?.focus(); }, []);

  return (
    <div className="space-y-5">
      {showViewer && (
        <PdfViewerModal
          ruta={doc}
          onClose={() => setShowViewer(false)}
          onConfirmPosition={(elegidas) => {
            setStamps(elegidas);
            setShowViewer(false);
          }}
          initialStamps={stamps}
          estampado={profile.estampado}
          titular={profile.certTitular || profile.nombre}
        />
      )}

      <div>
        <button
          type="button"
          onClick={onBack}
          className="flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900 mb-4 transition-colors cursor-pointer">
          <ArrowLeft size={15} aria-hidden /> Documento
        </button>
        <h2 ref={headingRef} tabIndex={-1} className="text-lg font-bold text-slate-800">
          ¿Dónde va la firma en el documento?
        </h2>
        <p className="text-sm text-slate-600 mt-1">
          Abre el documento para colocar y ajustar el tamaño de tu sello. Si necesitas firmar varias hojas, puedes añadir firmas adicionales dentro del visor.
        </p>
      </div>

      {stamps.length > 0 ? (
        <StampPlacementPreview
          ruta={doc}
          stamps={stamps}
          titular={profile.certTitular || profile.nombre}
          onEditPosition={() => setShowViewer(true)}
          onExpand={() => setShowViewer(true)}
          editLabel="Cambiar posición o añadir hojas"
        />
      ) : (
        <button
          type="button"
          onClick={() => setShowViewer(true)}
          className="w-full flex items-center justify-center gap-2.5 px-4 py-7 rounded-2xl border-2 border-dashed border-blue-400 bg-blue-50/60 text-sm font-semibold text-blue-700 hover:border-blue-600 hover:bg-blue-50 transition-colors cursor-pointer"
        >
          <Crosshair size={18} aria-hidden /> Abrir documento y ubicar la firma
        </button>
      )}

      <div className="flex justify-between">
        <Button variant="secondary" onClick={onBack} icon={<ArrowLeft size={14} aria-hidden />}>Atrás</Button>
        <Button onClick={onNext} size="lg" disabled={stamps.length === 0} icon={<ArrowRight size={14} aria-hidden />}>Continuar</Button>
      </div>
    </div>
  );
}
