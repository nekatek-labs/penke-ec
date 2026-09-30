import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { FileSignature, BadgeCheck } from "lucide-react";

type Kind = "pdf" | "cert";

function kindOf(path: string): Kind | null {
  const ext = path.split(".").pop()?.toLowerCase();
  if (ext === "pdf") return "pdf";
  if (ext === "p12" || ext === "pfx") return "cert";
  return null;
}

/** true si el punto (coordenadas físicas de Tauri) cae sobre una DropZone de la pantalla. */
function overDropZone(position: { x: number; y: number }): boolean {
  const scale = window.devicePixelRatio || 1;
  const el = document.elementFromPoint(position.x / scale, position.y / scale);
  return Boolean(el?.closest("[data-dropzone]"));
}

/**
 * Soltar un archivo en cualquier parte de la ventana:
 * un PDF abre el flujo de firma con el último perfil usado y un .p12/.pfx
 * abre "Revisar certificado". Las DropZone de cada pantalla tienen prioridad.
 */
export function GlobalFileDrop() {
  const navigate = useNavigate();
  const [dragging, setDragging] = useState<Kind | null>(null);

  useEffect(() => {
    let disposed = false;
    let unlisten: (() => void) | undefined;
    let webview: ReturnType<typeof getCurrentWebview>;
    try {
      webview = getCurrentWebview();
    } catch {
      return; // fuera de Tauri
    }
    let current: Kind | null = null;
    webview.onDragDropEvent(({ payload }) => {
      if (payload.type === "enter") {
        current = payload.paths.map(kindOf).find((k): k is Kind => k !== null) ?? null;
        setDragging(current && !overDropZone(payload.position) ? current : null);
      } else if (payload.type === "over") {
        setDragging(current && !overDropZone(payload.position) ? current : null);
      } else if (payload.type === "leave") {
        current = null;
        setDragging(null);
      } else if (payload.type === "drop") {
        setDragging(null);
        current = null;
        if (overDropZone(payload.position)) return;
        const pdf = payload.paths.find((p) => kindOf(p) === "pdf");
        const cert = payload.paths.find((p) => kindOf(p) === "cert");
        if (pdf) navigate("/firmar", { state: { doc: pdf } });
        else if (cert) navigate("/validar", { state: { cert } });
      }
    }).then((stop) => {
      if (disposed) stop();
      else unlisten = stop;
    }).catch(() => {});
    return () => {
      disposed = true;
      unlisten?.();
    };
  }, [navigate]);

  if (!dragging) return null;
  const Icon = dragging === "pdf" ? FileSignature : BadgeCheck;
  return (
    <div className="fixed inset-0 z-50 pointer-events-none flex items-center justify-center bg-slate-900/40 backdrop-blur-[2px]" role="status" aria-live="polite">
      <div className="rounded-2xl border-2 border-dashed border-white/80 bg-white/95 px-10 py-8 text-center shadow-xl">
        <Icon size={36} className="mx-auto text-blue-600" aria-hidden />
        <p className="mt-3 text-base font-semibold text-slate-800">
          {dragging === "pdf" ? "Suelta el PDF para firmarlo" : "Suelta el certificado para revisarlo"}
        </p>
        <p className="mt-1 text-sm text-slate-600">
          {dragging === "pdf" ? "Se usará tu último perfil de firma" : "Te pediremos la contraseña"}
        </p>
      </div>
    </div>
  );
}
