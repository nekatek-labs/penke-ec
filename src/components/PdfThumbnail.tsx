import { useEffect, useRef, useState } from "react";
import * as pdfjsLib from "pdfjs-dist";
import { invoke } from "@tauri-apps/api/core";
import { FileWarning } from "lucide-react";

pdfjsLib.GlobalWorkerOptions.workerSrc = new URL(
  "pdfjs-dist/build/pdf.worker.min.mjs",
  import.meta.url
).toString();

/** Ancho fijo de la miniatura en píxeles CSS; el alto sale de la proporción de la página. */
const THUMB_W = 96;

interface Props {
  ruta: string;
  onClick?: () => void;
}

export function PdfThumbnail({ ruta, onClick }: Props) {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const [estado, setEstado] = useState<"cargando" | "lista" | "error">("cargando");
  const [pages, setPages]   = useState(0);

  useEffect(() => {
    if (!ruta) return;
    let cancelled = false;
    setEstado("cargando");
    invoke<string>("leer_archivo_base64", { ruta })
      .then((b64) => {
        const binary = atob(b64);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
        return pdfjsLib.getDocument({ data: bytes }).promise;
      })
      .then(async (doc) => {
        if (cancelled) return;
        setPages(doc.numPages);
        const page = await doc.getPage(1);
        const canvas = canvasRef.current;
        if (!canvas || cancelled) return;
        // Escala para el ancho fijo, dibujada al doble para que se vea nítida
        const scale = THUMB_W / page.getViewport({ scale: 1 }).width;
        const vp = page.getViewport({ scale });
        const dpr = Math.max(2, window.devicePixelRatio || 1);
        canvas.width  = Math.floor(vp.width * dpr);
        canvas.height = Math.floor(vp.height * dpr);
        canvas.style.width  = `${vp.width}px`;
        canvas.style.height = `${vp.height}px`;
        await page.render({
          canvasContext: canvas.getContext("2d")!, viewport: vp, canvas,
          transform: [dpr, 0, 0, dpr, 0, 0],
        }).promise;
        if (!cancelled) setEstado("lista");
      })
      .catch(() => { if (!cancelled) setEstado("error"); });
    return () => { cancelled = true; };
  }, [ruta]);

  const contenido = (
    <>
      {/* El canvas siempre está montado para poder dibujar en él mientras se muestra la carga */}
      <canvas
        ref={canvasRef}
        className={[
          "block rounded-lg shadow-sm border border-slate-200 bg-white",
          estado === "lista" ? "" : "hidden",
          onClick ? "group-hover:shadow-md transition-shadow" : "",
        ].join(" ")}
      />
      {estado === "cargando" && (
        <div className="w-24 h-32 bg-slate-100 rounded-lg animate-pulse flex items-center justify-center" aria-label="Cargando vista previa">
          <span className="text-slate-400 text-xs">PDF</span>
        </div>
      )}
      {estado === "error" && (
        <div className="w-24 h-32 bg-slate-50 border border-slate-200 rounded-lg flex flex-col items-center justify-center gap-1 text-slate-500">
          <FileWarning size={18} aria-hidden />
          <span className="text-[11px] text-center px-1">Sin vista previa</span>
        </div>
      )}
      {estado === "lista" && pages > 0 && (
        <span className="absolute bottom-1 right-1 bg-slate-900/80 text-white text-xs font-medium px-1.5 py-0.5 rounded">
          {pages} pág.
        </span>
      )}
    </>
  );

  if (!onClick) return <div className="relative flex-shrink-0">{contenido}</div>;

  return (
    <button type="button" onClick={onClick} title="Ver el documento" className="group relative flex-shrink-0">
      {contenido}
    </button>
  );
}
