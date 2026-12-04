import { useEffect, useMemo, useRef, useState } from "react";
import * as pdfjsLib from "pdfjs-dist";
import { invoke } from "@tauri-apps/api/core";
import { Crosshair, Expand, FileWarning, FolderOpen } from "lucide-react";
import { StampPreview } from "./StampPreview";
import { DEFAULT_STAMP_H_PT, DEFAULT_STAMP_W_PT } from "../lib/stampGeometry";
import { Button } from "./ui";

pdfjsLib.GlobalWorkerOptions.workerSrc = new URL(
  "pdfjs-dist/build/pdf.worker.min.mjs",
  import.meta.url,
).toString();

export interface PreviewStamp {
  pagina: number;
  left: number;
  bottom: number;
  scale: number;
}

interface Props {
  ruta: string;
  stamps: PreviewStamp[];
  titular?: string;
  outputFolder?: string;
  onEditPosition?: () => void;
  onExpand?: () => void;
  editLabel?: string;
  disabled?: boolean;
}

const PREVIEW_W = 200;
const ptToCm = (pt: number) => ((pt * 2.54) / 72).toFixed(1).replace(".", ",");

/**
 * Miniatura real de la página del PDF con el sello superpuesto en sus coordenadas
 * exactas, junto con página, cantidad de firmas, dimensiones físicas y acceso a
 * ampliar o cambiar posición antes de firmar.
 */
export function StampPlacementPreview({
  ruta,
  stamps,
  titular,
  outputFolder,
  onEditPosition,
  onExpand,
  editLabel = "Cambiar posición",
  disabled = false,
}: Props) {
  const signedPages = useMemo(
    () => Array.from(new Set(stamps.map((s) => s.pagina))).sort((a, b) => a - b),
    [stamps],
  );
  const [selectedPage, setSelectedPage] = useState<number>(signedPages[0] ?? 1);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const [estado, setEstado] = useState<"cargando" | "lista" | "error">("cargando");
  const [totalPages, setTotalPages] = useState(0);
  const [viewport, setViewport] = useState<pdfjsLib.PageViewport | null>(null);

  useEffect(() => {
    if (signedPages.length > 0 && !signedPages.includes(selectedPage)) {
      setSelectedPage(signedPages[0]);
    }
  }, [signedPages, selectedPage]);

  useEffect(() => {
    if (!ruta || stamps.length === 0) return;
    let cancelled = false;
    setEstado("cargando");
    setViewport(null);

    invoke<string>("leer_archivo_base64", { ruta })
      .then((b64) => {
        const binary = atob(b64);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
        return pdfjsLib.getDocument({ data: bytes }).promise;
      })
      .then(async (doc) => {
        if (cancelled) return;
        setTotalPages(doc.numPages);
        const pageNum = Math.min(Math.max(1, selectedPage), doc.numPages);
        const page = await doc.getPage(pageNum);
        const canvas = canvasRef.current;
        if (!canvas || cancelled) return;

        const baseVp = page.getViewport({ scale: 1 });
        const scale = PREVIEW_W / baseVp.width;
        const vp = page.getViewport({ scale });
        const dpr = Math.max(2, window.devicePixelRatio || 1);

        canvas.width = Math.floor(vp.width * dpr);
        canvas.height = Math.floor(vp.height * dpr);
        canvas.style.width = `${vp.width}px`;
        canvas.style.height = `${vp.height}px`;

        await page.render({
          canvasContext: canvas.getContext("2d")!,
          viewport: vp,
          canvas,
          transform: [dpr, 0, 0, dpr, 0, 0],
        }).promise;

        if (!cancelled) {
          setViewport(vp);
          setEstado("lista");
        }
      })
      .catch(() => {
        if (!cancelled) setEstado("error");
      });

    return () => {
      cancelled = true;
    };
  }, [ruta, selectedPage, stamps.length]);

  if (stamps.length === 0) return null;

  const pageStamps = stamps.filter((s) => s.pagina === selectedPage);
  const firstStamp = pageStamps[0] ?? stamps[0];
  const widthCm = ptToCm(DEFAULT_STAMP_W_PT * firstStamp.scale);
  const heightCm = ptToCm(DEFAULT_STAMP_H_PT * firstStamp.scale);

  return (
    <div className="rounded-2xl border border-slate-200 bg-slate-50/80 p-4 space-y-3">
      <div className="flex flex-col sm:flex-row gap-4 items-start">
        {/* Vista previa de la página con sello superpuesto (sin controles encima que tapen esquinas) */}
        <div className="flex flex-col items-center gap-2 flex-shrink-0 mx-auto sm:mx-0">
          <button
            type="button"
            disabled={disabled || (!onExpand && !onEditPosition)}
            onClick={onExpand ?? onEditPosition}
            aria-label={`Ampliar vista previa de la página ${selectedPage} con el sello ubicado`}
            title="Haz clic para ampliar la vista previa"
            className="relative rounded-lg border-2 border-slate-300 hover:border-blue-500 bg-white shadow-sm overflow-hidden transition-colors cursor-pointer disabled:cursor-default p-0"
          >
            <canvas
              ref={canvasRef}
              className={estado === "lista" ? "block" : "hidden"}
            />
            {estado === "cargando" && (
              <div
                style={{ width: PREVIEW_W, height: Math.round(PREVIEW_W * 1.41) }}
                className="bg-slate-100 animate-pulse flex items-center justify-center text-xs text-slate-600"
              >
                Cargando página…
              </div>
            )}
            {estado === "error" && (
              <div
                style={{ width: PREVIEW_W, height: 180 }}
                className="bg-slate-50 flex flex-col items-center justify-center gap-1.5 px-3 text-center text-slate-600"
              >
                <FileWarning size={20} aria-hidden />
                <span className="text-xs">No se pudo previsualizar la página</span>
              </div>
            )}

            {/* Superposición exacta del sello en coordenadas PDF */}
            {estado === "lista" &&
              viewport &&
              pageStamps.map((s, idx) => {
                const [x0, y0] = viewport.convertToViewportPoint(s.left, s.bottom);
                const [x1, y1] = viewport.convertToViewportPoint(
                  s.left + DEFAULT_STAMP_W_PT * s.scale,
                  s.bottom + DEFAULT_STAMP_H_PT * s.scale,
                );
                const left = Math.min(x0, x1);
                const top = Math.min(y0, y1);
                const width = Math.abs(x1 - x0);
                const height = Math.abs(y1 - y0);
                return (
                  <div
                    key={`${s.pagina}-${idx}`}
                    style={{ left, top, width, height }}
                    className="absolute ring-2 ring-blue-600 rounded-[2px] shadow-md pointer-events-none"
                    aria-hidden
                  >
                    <StampPreview width={width} height={height} titular={titular} />
                  </div>
                );
              })}
          </button>

          {signedPages.length > 1 && (
            <div className="flex flex-wrap justify-center gap-1" role="tablist" aria-label="Páginas con firma">
              {signedPages.map((p) => {
                const count = stamps.filter((s) => s.pagina === p).length;
                const active = p === selectedPage;
                return (
                  <button
                    key={p}
                    type="button"
                    role="tab"
                    aria-selected={active}
                    onClick={() => setSelectedPage(p)}
                    className={[
                      "px-2.5 py-1 rounded-md text-xs font-medium transition-colors cursor-pointer",
                      active
                        ? "bg-blue-600 text-white"
                        : "bg-white border border-slate-200 text-slate-700 hover:bg-slate-100",
                    ].join(" ")}
                  >
                    Pág. {p}{count > 1 ? ` (${count})` : ""}
                  </button>
                );
              })}
            </div>
          )}
        </div>

        {/* Resumen legible de posición, tamaño, cantidad y destino */}
        <div className="flex-1 min-w-0 space-y-2.5 w-full">
          <div>
            <p className="text-sm font-semibold text-slate-800">
              {stamps.length === 1
                ? `1 sello visible en la página ${stamps[0].pagina}${totalPages ? ` de ${totalPages}` : ""}`
                : `${stamps.length} sellos visibles en ${signedPages.length === 1 ? `la página ${signedPages[0]}` : `las páginas ${signedPages.join(", ")}`}`}
            </p>
            <p className="text-xs text-slate-600 mt-0.5">
              Comprueba en la miniatura que el sello no cubra texto ni firmas previas.
            </p>
          </div>

          <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-4 gap-y-1.5 text-sm">
            <div>
              <dt className="text-xs font-medium text-slate-600">Tamaño del sello</dt>
              <dd className="text-sm font-medium text-slate-800 tabular-nums">
                {widthCm} × {heightCm} cm ({Math.round(firstStamp.scale * 100)} %)
              </dd>
            </div>
            <div>
              <dt className="text-xs font-medium text-slate-600">Cantidad de firmas</dt>
              <dd className="text-sm font-medium text-slate-800">
                {stamps.length} {stamps.length === 1 ? "firma" : "firmas"}
              </dd>
            </div>
            {outputFolder && (
              <div className="sm:col-span-2">
                <dt className="text-xs font-medium text-slate-600 flex items-center gap-1">
                  <FolderOpen size={13} aria-hidden /> Destino
                </dt>
                <dd className="text-xs font-mono text-slate-700 break-all mt-0.5">{outputFolder}</dd>
              </div>
            )}
          </dl>

          {(onEditPosition || onExpand) && (
            <div className="pt-1 flex items-center gap-2 flex-wrap">
              {onEditPosition && (
                <Button
                  variant="secondary"
                  size="sm"
                  disabled={disabled}
                  onClick={onEditPosition}
                  icon={<Crosshair size={14} aria-hidden />}
                >
                  {editLabel}
                </Button>
              )}
              {(onExpand || onEditPosition) && (
                <Button
                  variant="ghost"
                  size="sm"
                  disabled={disabled}
                  onClick={onExpand ?? onEditPosition}
                  icon={<Expand size={14} aria-hidden />}
                >
                  Ampliar página
                </Button>
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
