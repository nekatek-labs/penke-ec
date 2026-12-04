import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { motion, AnimatePresence } from "framer-motion";
import { createPortal } from "react-dom";
import * as pdfjsLib from "pdfjs-dist";
import { invoke } from "@tauri-apps/api/core";
import { X, ZoomIn, ZoomOut, Loader2, Check, Maximize, MoveHorizontal, Minus, Plus, AlertTriangle, CopyPlus } from "lucide-react";
import { IconButton } from "./ui";
import { StampPreview } from "./StampPreview";
import { api } from "../lib/api";
import {
  computeCornerPos, clampToPage,
  DEFAULT_STAMP_W_PT, DEFAULT_STAMP_H_PT, STAMP_MIN_SCALE, STAMP_MAX_SCALE, STAMP_QR_WARN_SCALE,
  MAX_STAMPS,
  type Corner,
} from "../lib/stampGeometry";

export type { Corner };

pdfjsLib.GlobalWorkerOptions.workerSrc = new URL(
  "pdfjs-dist/build/pdf.worker.min.mjs",
  import.meta.url
).toString();

/** Un sello elegido por el usuario: esquina inferior izquierda en puntos PDF y escala (1 = tamaño base). */
export interface StampPlacement { pagina: number; left: number; bottom: number; scale: number; }

/** Sello en edición, en puntos PDF. */
interface StampPdfPos { pagina: number; x: number; y: number; scale: number; }

/** Rectángulo en puntos PDF [x0, y0, x1, y1]. */
type PdfRect = [number, number, number, number];

interface PageData { proxy: pdfjsLib.PDFPageProxy; sigs: PdfRect[]; }

type FitMode = "page" | "width" | null;
type HandleCorner = "tl" | "tr" | "bl" | "br";

interface Props {
  ruta: string;
  onClose: () => void;
  /** Firmas visibles elegidas por el usuario; cada una será una firma del documento. */
  onConfirmPosition?: (stamps: StampPlacement[]) => void;
  initialStamps?: StampPlacement[] | null;
  /** Esquina donde se propone el sello si aún no hay posición (por defecto, inferior derecha de la última página). */
  initialCorner?: Corner;
  /** Si hay sello, el overlay muestra su vista previa. */
  estampado?: string;
  /** Nombre del titular para la vista previa del sello. */
  titular?: string;
}

const ZOOM_MIN = 0.4;
const ZOOM_MAX = 4;
const PAGE_GAP = 16;
const clampZoom = (z: number) => Math.round(Math.min(ZOOM_MAX, Math.max(ZOOM_MIN, z)) * 100) / 100;
const ptToCm = (pt: number) => (pt * 2.54 / 72).toFixed(1).replace(".", ",");

function overlaps(a: PdfRect, b: PdfRect) {
  return a[0] < b[2] && a[2] > b[0] && a[1] < b[3] && a[3] > b[1];
}

function toScreenRect(vp: pdfjsLib.PageViewport, r: PdfRect) {
  const [x0, y0] = vp.convertToViewportPoint(r[0], r[1]);
  const [x1, y1] = vp.convertToViewportPoint(r[2], r[3]);
  return { left: Math.min(x0, x1), top: Math.min(y0, y1), width: Math.abs(x1 - x0), height: Math.abs(y1 - y0) };
}

/**
 * Una página del documento. Solo se dibuja cuando está cerca de la zona visible,
 * con supermuestreo para que el texto se vea nítido, y se pinta primero fuera de
 * pantalla para que el zoom no deje la página en blanco mientras se redibuja.
 */
function PageCanvas({ page, viewport, root }: {
  page: pdfjsLib.PDFPageProxy; viewport: pdfjsLib.PageViewport; root: HTMLElement | null;
}) {
  const ref = useRef<HTMLCanvasElement>(null);
  const [near, setNear] = useState(false);

  useEffect(() => {
    const el = ref.current;
    if (!el || !root) return;
    const io = new IntersectionObserver(([e]) => setNear(e.isIntersecting), { root, rootMargin: "1000px 0px" });
    io.observe(el);
    return () => io.disconnect();
  }, [root]);

  useEffect(() => {
    const canvas = ref.current;
    if (!canvas) return;
    if (!near) {
      // Página lejana: se libera el mapa de bits para no acumular memoria
      canvas.width = 0;
      canvas.height = 0;
      return;
    }
    // Al menos 2× aunque la pantalla sea 1×: el texto sale nítido al reducirse;
    // tope de ~16 Mpx por página para no disparar la memoria con zoom alto.
    const maxPx = 16_000_000;
    const dpr = Math.min(
      Math.max(2, window.devicePixelRatio || 1),
      Math.sqrt(maxPx / Math.max(1, viewport.width * viewport.height)),
    );
    const tmp = document.createElement("canvas");
    tmp.width = Math.floor(viewport.width * dpr);
    tmp.height = Math.floor(viewport.height * dpr);
    let cancelled = false;
    const task = page.render({
      canvasContext: tmp.getContext("2d")!,
      viewport,
      canvas: tmp,
      transform: [dpr, 0, 0, dpr, 0, 0],
    });
    task.promise.then(() => {
      if (cancelled) return;
      canvas.width = tmp.width;
      canvas.height = tmp.height;
      const ctx = canvas.getContext("2d")!;
      ctx.imageSmoothingQuality = "high";
      ctx.drawImage(tmp, 0, 0);
    }).catch(() => { /* cancelación esperada */ });
    return () => { cancelled = true; task.cancel(); };
  }, [near, page, viewport]);

  return <canvas ref={ref} className="absolute inset-0 w-full h-full" />;
}

export function PdfViewerModal({
  ruta, onClose, onConfirmPosition, initialStamps, initialCorner, estampado, titular,
}: Props) {
  const positioning = !!onConfirmPosition;

  const areaRef     = useRef<HTMLDivElement | null>(null);
  const [areaEl, setAreaEl] = useState<HTMLDivElement | null>(null);
  const pageRefs    = useRef<(HTMLDivElement | null)[]>([]);
  const modalRef    = useRef<HTMLDivElement>(null);
  const initialized = useRef(false);
  const zoomAnchor  = useRef<{ rx: number; ry: number; ox: number; oy: number } | null>(null);
  const interaction = useRef<
    | { mode: "move"; idx: number; page: number; startPdf: [number, number]; start: StampPdfPos }
    | { mode: "resize"; idx: number; anchorPdf: [number, number]; anchorScreen: [number, number]; startDist: number; sx: 1 | -1; sy: 1 | -1; start: StampPdfPos }
    | null
  >(null);

  const [pages,       setPages]       = useState<PageData[] | null>(null);
  const [loadError,   setLoadError]   = useState(false);
  const [currentPage, setCurrentPage] = useState(1);
  const [pageInput,   setPageInput]   = useState("1");
  const [zoom,        setZoom]        = useState(1);
  const [fitMode,     setFitMode]     = useState<FitMode>("page");
  const [interacting, setInteracting] = useState<"move" | "resize" | null>(null);

  // Geometría base del sello (170 × 56 pt) y rango de escala; el backend la confirma
  const [baseW, setBaseW] = useState(DEFAULT_STAMP_W_PT);
  const [baseH, setBaseH] = useState(DEFAULT_STAMP_H_PT);
  const [minScale, setMinScale] = useState(STAMP_MIN_SCALE);
  const [maxScale, setMaxScale] = useState(STAMP_MAX_SCALE);

  // Firmas visibles; la activa es la que responde al tamaño y a las flechas
  const [stamps, setStamps] = useState<StampPdfPos[]>(
    () => (initialStamps ?? []).map((s) => ({ pagina: s.pagina, x: s.left, y: s.bottom, scale: s.scale ?? 1 })),
  );
  // Si el visor propuso automáticamente la esquina inicial sin que el usuario eligiera aún
  const [isSuggested, setIsSuggested] = useState<boolean>(
    () => positioning && (!initialStamps || initialStamps.length === 0),
  );
  const [active, setActive] = useState(0);
  const stamp = stamps[active] ?? null;

  const totalPages = pages?.length ?? 0;
  const fileName = ruta.split(/[\\/]/).pop() ?? ruta;

  const setArea = useCallback((el: HTMLDivElement | null) => { areaRef.current = el; setAreaEl(el); }, []);

  const rectOf = useCallback((s: StampPdfPos): PdfRect =>
    [s.x, s.y, s.x + baseW * s.scale, s.y + baseH * s.scale], [baseW, baseH]);

  function setStampAt(idx: number, next: StampPdfPos | ((s: StampPdfPos) => StampPdfPos)) {
    setStamps((prev) => prev.map((s, i) => (i === idx ? (typeof next === "function" ? next(s) : next) : s)));
  }

  useEffect(() => {
    const prev = document.activeElement as HTMLElement | null;
    document.getElementById("pdf-viewer-close")?.focus();
    return () => { prev?.focus(); };
  }, []);

  // ── Geometría del sello desde el backend ─────────────────────────────────────
  useEffect(() => {
    if (!positioning || !estampado) return;
    api.placementInfo({ rutaDocumento: ruta, pagina: 1, estampado })
      .then((info) => {
        setBaseW(info.stamp.widthPt);
        setBaseH(info.stamp.heightPt);
        if (info.stamp.minScale) setMinScale(info.stamp.minScale);
        if (info.stamp.maxScale) setMaxScale(info.stamp.maxScale);
      })
      .catch(() => { /* backend no disponible: se mantienen los valores por defecto */ });
  }, [ruta, positioning, estampado]);

  // ── Cargar el PDF, sus páginas y las firmas que ya tiene ─────────────────────
  useEffect(() => {
    let cancelled = false;
    setPages(null);
    setLoadError(false);
    invoke<string>("leer_archivo_base64", { ruta })
      .then((b64) => {
        const bin   = atob(b64);
        const bytes = new Uint8Array(bin.length);
        for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
        return pdfjsLib.getDocument({ data: bytes }).promise;
      })
      .then((doc) => Promise.all(
        Array.from({ length: doc.numPages }, async (_, i) => {
          const proxy = await doc.getPage(i + 1);
          const annots = await proxy.getAnnotations().catch(() => []);
          const sigs = (annots as { subtype?: string; fieldType?: string; rect?: number[] }[])
            .filter((a) => a.subtype === "Widget" && a.fieldType === "Sig" && a.rect && a.rect[2] - a.rect[0] > 1)
            .map((a) => {
              const [x0, y0, x1, y1] = a.rect!;
              return [Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1)] as PdfRect;
            });
          return { proxy, sigs };
        }),
      ))
      .then((p) => { if (!cancelled) setPages(p); })
      .catch(() => { if (!cancelled) setLoadError(true); });
    return () => { cancelled = true; };
  }, [ruta]);

  const viewports = useMemo(() => pages?.map((p) => p.proxy.getViewport({ scale: zoom })) ?? [], [pages, zoom]);
  const viewBoxes = useMemo(() => pages?.map((p) => p.proxy.getViewport({ scale: 1 }).viewBox) ?? [], [pages]);

  // ── Zoom conservando el punto que se está mirando ────────────────────────────
  const zoomTo = useCallback((next: number, anchorClient?: { x: number; y: number }) => {
    const area = areaRef.current;
    if (area) {
      const rect = area.getBoundingClientRect();
      const ox = anchorClient ? anchorClient.x - rect.left : area.clientWidth / 2;
      const oy = anchorClient ? anchorClient.y - rect.top : area.clientHeight / 2;
      zoomAnchor.current = {
        rx: (area.scrollLeft + ox) / Math.max(1, area.scrollWidth),
        ry: (area.scrollTop + oy) / Math.max(1, area.scrollHeight),
        ox, oy,
      };
    }
    setZoom(clampZoom(next));
  }, []);

  useLayoutEffect(() => {
    const area = areaRef.current, a = zoomAnchor.current;
    if (!area || !a) return;
    zoomAnchor.current = null;
    area.scrollLeft = a.rx * area.scrollWidth - a.ox;
    area.scrollTop = a.ry * area.scrollHeight - a.oy;
  }, [zoom]);

  const applyFit = useCallback((mode: FitMode) => {
    const area = areaRef.current;
    const first = viewBoxes[0];
    if (!mode || !area || !first) return;
    const w = first[2] - first[0], h = first[3] - first[1];
    const byWidth = (area.clientWidth - 48) / w;
    const byHeight = (area.clientHeight - 48) / h;
    zoomTo(mode === "width" ? byWidth : Math.min(byWidth, byHeight));
  }, [viewBoxes, zoomTo]);

  useEffect(() => { applyFit(fitMode); }, [fitMode, applyFit]);

  useEffect(() => {
    if (!fitMode || !areaEl) return;
    const ro = new ResizeObserver(() => applyFit(fitMode));
    ro.observe(areaEl);
    return () => ro.disconnect();
  }, [fitMode, applyFit, areaEl]);

  function zoomBy(factor: number) {
    setFitMode(null);
    zoomTo(zoom * factor);
  }

  // Ctrl + rueda = zoom hacia el cursor; la rueda sola recorre las páginas
  useEffect(() => {
    if (!areaEl) return;
    function onWheel(e: WheelEvent) {
      if (!e.ctrlKey) return;
      e.preventDefault();
      setFitMode(null);
      setZoom((z) => {
        const rect = areaEl!.getBoundingClientRect();
        const ox = e.clientX - rect.left, oy = e.clientY - rect.top;
        zoomAnchor.current = {
          rx: (areaEl!.scrollLeft + ox) / Math.max(1, areaEl!.scrollWidth),
          ry: (areaEl!.scrollTop + oy) / Math.max(1, areaEl!.scrollHeight),
          ox, oy,
        };
        return clampZoom(z * (e.deltaY < 0 ? 1.1 : 1 / 1.1));
      });
    }
    areaEl.addEventListener("wheel", onWheel, { passive: false });
    return () => areaEl.removeEventListener("wheel", onWheel);
  }, [areaEl]);

  // ── Página actual según el desplazamiento ────────────────────────────────────
  useEffect(() => {
    if (!areaEl || !pages) return;
    let frame = 0;
    function update() {
      frame = 0;
      const mid = areaEl!.getBoundingClientRect().top + areaEl!.clientHeight / 2;
      let best = 1;
      pageRefs.current.forEach((el, i) => {
        if (el && el.getBoundingClientRect().top <= mid) best = i + 1;
      });
      setCurrentPage(best);
      setPageInput(String(best));
    }
    function onScroll() { if (!frame) frame = requestAnimationFrame(update); }
    areaEl.addEventListener("scroll", onScroll, { passive: true });
    update();
    return () => { areaEl.removeEventListener("scroll", onScroll); cancelAnimationFrame(frame); };
  }, [areaEl, pages]);

  function goToPage(n: number) {
    if (!totalPages) return;
    const p = Math.min(totalPages, Math.max(1, n));
    pageRefs.current[p - 1]?.scrollIntoView({ block: "start" });
    setPageInput(String(p));
  }

  /** Centra la vista en un sello. */
  const scrollToStamp = useCallback((s: StampPdfPos) => {
    requestAnimationFrame(() => {
      const area = areaRef.current, el = pageRefs.current[s.pagina - 1], vp = viewports[s.pagina - 1];
      if (!area || !el || !vp) return;
      const r = toScreenRect(vp, rectOf(s));
      area.scrollTop = el.offsetTop + r.top + r.height / 2 - area.clientHeight / 2;
    });
  }, [viewports, rectOf]);

  // ── Al abrir: proponer la firma (última página, abajo a la derecha) y llevar la vista ahí
  useEffect(() => {
    if (!pages || initialized.current || viewports.length === 0) return;
    initialized.current = true;
    let target = stamps[0];
    if (positioning && !target) {
      const pagina = pages.length;
      target = { pagina, scale: 1, ...computeCornerPos(viewBoxes[pagina - 1], initialCorner ?? "BR", baseW, baseH) };
      setStamps([target]);
      setActive(0);
    }
    if (target) scrollToStamp(target);
  }, [pages, viewports, viewBoxes, positioning, stamps, initialCorner, baseW, baseH, scrollToStamp]);

  // ── Conversión pantalla → PDF para una página ────────────────────────────────
  const clientToPdf = useCallback((pagina: number, clientX: number, clientY: number): [number, number] | null => {
    const el = pageRefs.current[pagina - 1], vp = viewports[pagina - 1];
    if (!el || !vp) return null;
    const rect = el.getBoundingClientRect();
    const [px, py] = vp.convertToPdfPoint(
      (clientX - rect.left) * (vp.width / rect.width),
      (clientY - rect.top) * (vp.height / rect.height),
    );
    return [px, py];
  }, [viewports]);

  function pageAt(clientY: number): number | null {
    for (let i = 0; i < pageRefs.current.length; i++) {
      const r = pageRefs.current[i]?.getBoundingClientRect();
      if (r && clientY >= r.top && clientY <= r.bottom) return i + 1;
    }
    return null;
  }

  // Sellos que tapan una firma existente u otro sello de la misma página
  const solapados = useMemo(() => {
    const out = new Set<number>();
    stamps.forEach((s, i) => {
      const r = rectOf(s);
      if (pages?.[s.pagina - 1]?.sigs.some((x) => overlaps(x, r))) out.add(i);
      stamps.forEach((o, j) => { if (j !== i && o.pagina === s.pagina && overlaps(rectOf(o), r)) out.add(i); });
    });
    return out;
  }, [stamps, pages, rectOf]);

  function capture(e: React.PointerEvent) {
    e.preventDefault();
    e.stopPropagation();
    areaRef.current?.setPointerCapture(e.pointerId);
  }

  // ── Presionar sobre una página: la firma activa salta ahí y se puede seguir arrastrando
  function placeAt(e: React.PointerEvent, pagina: number) {
    if (!positioning || e.button !== 0) return;
    const p = clientToPdf(pagina, e.clientX, e.clientY);
    const vb = viewBoxes[pagina - 1];
    if (!p || !vb) return;
    capture(e);
    setIsSuggested(false);
    const idx = stamps.length ? active : 0;
    const scale = stamp?.scale ?? 1;
    const w = baseW * scale, h = baseH * scale;
    const next = { pagina, scale, ...clampToPage(p[0] - w / 2, p[1] - h / 2, vb, w, h) };
    setStamps((prev) => (prev.length ? prev.map((s, i) => (i === idx ? next : s)) : [next]));
    setActive(idx);
    interaction.current = { mode: "move", idx, page: pagina, startPdf: p, start: next };
    setInteracting("move");
  }

  function startMove(e: React.PointerEvent, idx: number) {
    const s = stamps[idx];
    if (!s || e.button !== 0) return;
    const p = clientToPdf(s.pagina, e.clientX, e.clientY);
    if (!p) return;
    capture(e);
    setIsSuggested(false);
    setActive(idx);
    interaction.current = { mode: "move", idx, page: s.pagina, startPdf: p, start: s };
    setInteracting("move");
  }

  function startResize(e: React.PointerEvent, idx: number, corner: HandleCorner) {
    const s = stamps[idx];
    const pageEl = s && pageRefs.current[s.pagina - 1];
    const vp = s && viewports[s.pagina - 1];
    if (!s || !pageEl || !vp) return;
    capture(e);
    setIsSuggested(false);
    setActive(idx);
    const pr = pageEl.getBoundingClientRect();
    const r = toScreenRect(vp, rectOf(s));
    // La esquina opuesta a la que se arrastra queda fija
    const ax = pr.left + (corner === "tl" || corner === "bl" ? r.left + r.width : r.left);
    const ay = pr.top + (corner === "tl" || corner === "tr" ? r.top + r.height : r.top);
    const anchorPdf = clientToPdf(s.pagina, ax, ay)!;
    const grab = clientToPdf(s.pagina, e.clientX, e.clientY)!;
    interaction.current = {
      mode: "resize",
      idx,
      anchorPdf,
      anchorScreen: [ax, ay],
      startDist: Math.hypot(e.clientX - ax, e.clientY - ay) || 1,
      sx: grab[0] >= anchorPdf[0] ? 1 : -1,
      sy: grab[1] >= anchorPdf[1] ? 1 : -1,
      start: s,
    };
    setInteracting("resize");
  }

  function onPointerMove(e: React.PointerEvent) {
    const it = interaction.current;
    if (!it) return;
    if (it.mode === "move") {
      const w = baseW * it.start.scale, h = baseH * it.start.scale;
      const over = pageAt(e.clientY);
      if (over && over !== it.page) {
        // Pasar la firma a otra página: se centra bajo el puntero
        const p = clientToPdf(over, e.clientX, e.clientY);
        if (!p) return;
        const next = { pagina: over, scale: it.start.scale, ...clampToPage(p[0] - w / 2, p[1] - h / 2, viewBoxes[over - 1], w, h) };
        interaction.current = { mode: "move", idx: it.idx, page: over, startPdf: p, start: next };
        setStampAt(it.idx, next);
        return;
      }
      const p = clientToPdf(it.page, e.clientX, e.clientY);
      if (!p) return;
      const pos = clampToPage(it.start.x + p[0] - it.startPdf[0], it.start.y + p[1] - it.startPdf[1], viewBoxes[it.page - 1], w, h);
      setStampAt(it.idx, { ...it.start, ...pos });
    } else {
      const vb = viewBoxes[it.start.pagina - 1];
      const dist = Math.hypot(e.clientX - it.anchorScreen[0], e.clientY - it.anchorScreen[1]);
      const [ax, ay] = it.anchorPdf;
      // Lo que cabe desde la esquina fija hasta el borde de la página
      const availW = it.sx > 0 ? vb[2] - ax : ax - vb[0];
      const availH = it.sy > 0 ? vb[3] - ay : ay - vb[1];
      const fit = Math.min(availW / baseW, availH / baseH);
      const scale = Math.max(minScale, Math.min(maxScale, fit, it.start.scale * (dist / it.startDist)));
      const w = baseW * scale, h = baseH * scale;
      const pos = clampToPage(it.sx > 0 ? ax : ax - w, it.sy > 0 ? ay : ay - h, vb, w, h);
      setStampAt(it.idx, { pagina: it.start.pagina, scale: Math.round(scale * 100) / 100, ...pos });
    }
  }

  function endInteraction() {
    if (!interaction.current) return;
    interaction.current = null;
    setInteracting(null);
  }

  /** Cambia el tamaño de la firma activa manteniendo su centro y dentro de la página. */
  function resizeBy(delta: number) {
    setIsSuggested(false);
    setStampAt(active, (prev) => {
      const vb = viewBoxes[prev.pagina - 1];
      if (!vb) return prev;
      const scale = Math.round(Math.max(minScale, Math.min(maxScale, prev.scale + delta)) * 100) / 100;
      const cx = prev.x + (baseW * prev.scale) / 2, cy = prev.y + (baseH * prev.scale) / 2;
      const w = baseW * scale, h = baseH * scale;
      return { pagina: prev.pagina, scale, ...clampToPage(cx - w / 2, cy - h / 2, vb, w, h) };
    });
  }

  const nextFreePage = useMemo(() => {
    if (!stamp || !totalPages) return null;
    const libres = (p: number) => !stamps.some((s) => s.pagina === p);
    const orden = [currentPage, ...Array.from({ length: totalPages }, (_, i) => ((stamp.pagina + i) % totalPages) + 1)];
    return orden.find(libres) ?? null;
  }, [stamp, totalPages, stamps, currentPage]);

  /**
   * Otra firma igual a la activa, en la misma posición de otra hoja: la hoja que se
   * está viendo si aún no tiene firma, si no la siguiente libre.
   */
  function addStamp() {
    if (!stamp || !totalPages || stamps.length >= MAX_STAMPS) return;
    setIsSuggested(false);
    const pagina = nextFreePage;
    const w = baseW * stamp.scale, h = baseH * stamp.scale;
    const next = pagina
      ? { pagina, scale: stamp.scale, ...clampToPage(stamp.x, stamp.y, viewBoxes[pagina - 1], w, h) }
      // Todas las hojas tienen firma: se agrega en la misma hoja, desplazada
      : { ...stamp, ...clampToPage(stamp.x - w - 12, stamp.y, viewBoxes[stamp.pagina - 1], w, h) };
    setStamps((prev) => [...prev, next]);
    setActive(stamps.length);
    scrollToStamp(next);
  }

  function removeStamp(idx: number) {
    setIsSuggested(false);
    setStamps((prev) => prev.filter((_, i) => i !== idx));
    setActive((a) => Math.max(0, a > idx ? a - 1 : a === idx ? Math.min(a, stamps.length - 2) : a));
  }

  // ── Teclado ───────────────────────────────────────────────────────────────────
  useEffect(() => {
    function handler(e: KeyboardEvent) {
      if ((e.target as HTMLElement | null)?.tagName === "INPUT") return;
      if (e.key === "Escape") { onClose(); return; }
      if (e.key === "+" || e.key === "=") { zoomBy(1.2); return; }
      if (e.key === "-") { zoomBy(1 / 1.2); return; }
      if (!positioning || !stamp) return;

      if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(e.key)) {
        e.preventDefault();
        setIsSuggested(false);
        const step = e.shiftKey ? 10 : 1;
        setStampAt(active, (prev) => {
          const vb = viewBoxes[prev.pagina - 1];
          if (!vb) return prev;
          const w = baseW * prev.scale, h = baseH * prev.scale;
          let { x, y } = prev;
          if (e.key === "ArrowLeft")  x = Math.max(vb[0],     x - step);
          if (e.key === "ArrowRight") x = Math.min(vb[2] - w, x + step);
          if (e.key === "ArrowUp")    y = Math.min(vb[3] - h, y + step);
          if (e.key === "ArrowDown")  y = Math.max(vb[1],     y - step);
          return { ...prev, x, y };
        });
        return;
      }
      if (e.key === "[") { e.preventDefault(); resizeBy(-0.05); }
      if (e.key === "]") { e.preventDefault(); resizeBy(0.05); }
    }
    window.addEventListener("keydown", handler);
    return () => window.removeEventListener("keydown", handler);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [onClose, positioning, stamp, active, viewBoxes, baseW, baseH, minScale, maxScale, zoom]);

  // ── Trampa de foco ────────────────────────────────────────────────────────────
  useEffect(() => {
    const modal = modalRef.current;
    if (!modal) return;
    function trapFocus(e: KeyboardEvent) {
      if (e.key !== "Tab") return;
      const focusable = Array.from(
        modal!.querySelectorAll<HTMLElement>("button:not([disabled]), input:not([disabled]), [tabindex]:not([tabindex='-1'])"),
      ).filter((el) => el.offsetParent !== null);
      if (focusable.length === 0) return;
      const first = focusable[0];
      const last  = focusable[focusable.length - 1];
      if (e.shiftKey) {
        if (document.activeElement === first) { e.preventDefault(); last.focus(); }
      } else if (document.activeElement === last) { e.preventDefault(); first.focus(); }
    }
    modal.addEventListener("keydown", trapFocus);
    return () => modal.removeEventListener("keydown", trapFocus);
  }, []);

  function handleConfirm() {
    if (!stamps.length || !onConfirmPosition) return;
    onConfirmPosition(
      [...stamps]
        .sort((a, b) => a.pagina - b.pagina)
        .map((s) => ({ pagina: s.pagina, left: Math.round(s.x), bottom: Math.round(s.y), scale: s.scale })),
    );
    onClose();
  }

  const toolbarBtn = "text-white/80 hover:text-white hover:bg-white/10";
  const handles: HandleCorner[] = ["tl", "tr", "bl", "br"];
  const qrPequeno = !!stamp && stamp.scale < STAMP_QR_WARN_SCALE;
  const haySolape = solapados.size > 0;

  // En un portal: dentro de la transición de página (que usa transform) "fixed"
  // se mide contra ese contenedor y el visor no cubría toda la ventana.
  return createPortal(
    <AnimatePresence>
      <motion.div
        initial={{ opacity: 0 }}
        animate={{ opacity: 1 }}
        exit={{ opacity: 0 }}
        transition={{ duration: 0.15 }}
        ref={modalRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby="pdf-viewer-title"
        data-fixed-palette
        className="fixed inset-0 z-50 flex flex-col"
        style={{ background: "rgba(15,23,42,0.97)", backdropFilter: "blur(4px)" }}
      >
        {/* ── Barra superior: documento, páginas, zoom ─────────────────────── */}
        <div className="flex items-center justify-between px-4 h-14 border-b border-white/10 flex-shrink-0 gap-3">
          <p id="pdf-viewer-title" className="text-sm font-medium text-white truncate min-w-0" title={ruta}>
            {fileName}
          </p>

          <div className="flex items-center gap-2 flex-shrink-0">
            {totalPages > 0 && (
              <label className="flex items-center gap-1.5 text-xs text-white/80 select-none">
                <span>Página</span>
                <input
                  value={pageInput}
                  onChange={(e) => setPageInput(e.target.value.replace(/\D/g, ""))}
                  onKeyDown={(e) => { if (e.key === "Enter") goToPage(Number(pageInput) || 1); }}
                  onBlur={() => setPageInput(String(currentPage))}
                  inputMode="numeric"
                  aria-label={`Ir a la página, de ${totalPages}`}
                  className="w-10 h-8 rounded-md bg-white/10 text-center text-white tabular-nums focus:outline-none focus:ring-2 focus:ring-blue-400"
                />
                <span className="tabular-nums">de {totalPages}</span>
              </label>
            )}

            <div className="flex items-center gap-0.5 bg-white/10 rounded-lg px-1 h-9 ml-2" role="group" aria-label="Zoom">
              <IconButton aria-label="Alejar" size="sm" onClick={() => zoomBy(1 / 1.2)} className={toolbarBtn}>
                <ZoomOut size={15} />
              </IconButton>
              <span className="text-xs text-white/80 w-11 text-center select-none tabular-nums" title="Ctrl + rueda del mouse también hace zoom">
                {Math.round(zoom * 100)}%
              </span>
              <IconButton aria-label="Acercar" size="sm" onClick={() => zoomBy(1.2)} className={toolbarBtn}>
                <ZoomIn size={15} />
              </IconButton>
              {fitMode === "width" ? (
                <IconButton aria-label="Ver página completa" title="Ver página completa" size="sm" onClick={() => setFitMode("page")} className={toolbarBtn}>
                  <Maximize size={14} />
                </IconButton>
              ) : (
                <IconButton aria-label="Ajustar al ancho" title="Ajustar al ancho" size="sm" onClick={() => setFitMode("width")} className={toolbarBtn}>
                  <MoveHorizontal size={15} />
                </IconButton>
              )}
            </div>

            <IconButton id="pdf-viewer-close" aria-label="Cerrar visor de PDF" size="sm" onClick={onClose} className={`${toolbarBtn} ml-1`}>
              <X size={17} />
            </IconButton>
          </div>
        </div>

        {/* ── Barra de ubicación: posición sugerida/consciente, tamaño, lista de firmas y confirmar ─── */}
        {positioning && (
          <div className="px-4 py-2.5 bg-blue-950/75 border-b border-blue-400/25 flex-shrink-0 space-y-2">
            <div className="flex items-center justify-between gap-4 flex-wrap">
              <p className="text-sm text-blue-100">
                {stamps.length === 0
                  ? "Haz clic sobre la hoja en el lugar exacto donde quieres colocar tu firma."
                  : isSuggested
                  ? `Posición sugerida: esquina inferior derecha (página ${stamps[0].pagina}). Haz clic donde va tu firma o arrástrala si este espacio contiene texto.`
                  : "Arrastra el sello para ajustar su posición o usa sus esquinas para cambiar el tamaño."}
              </p>
              <div className="flex items-center gap-2.5 flex-shrink-0 flex-wrap">
                {stamp && (
                  <div className="flex items-center gap-1 bg-white/10 rounded-lg px-1 h-9" role="group" aria-label="Tamaño de la firma">
                    <IconButton aria-label="Reducir la firma" size="sm" onClick={() => resizeBy(-0.05)}
                      disabled={stamp.scale <= minScale} className="text-white hover:bg-blue-500/30 disabled:opacity-30">
                      <Minus size={14} />
                    </IconButton>
                    <span className="text-xs text-white tabular-nums px-1.5 text-center" aria-live="polite"
                      title={`${ptToCm(baseW * stamp.scale)} × ${ptToCm(baseH * stamp.scale)} cm`}>
                      {Math.round(stamp.scale * 100)}% ({ptToCm(baseW * stamp.scale)}×{ptToCm(baseH * stamp.scale)} cm)
                    </span>
                    <IconButton aria-label="Agrandar la firma" size="sm" onClick={() => resizeBy(0.05)}
                      disabled={stamp.scale >= maxScale} className="text-white hover:bg-blue-500/30 disabled:opacity-30">
                      <Plus size={14} />
                    </IconButton>
                  </div>
                )}
                {stamp && (
                  <button
                    type="button"
                    onClick={addStamp}
                    disabled={stamps.length >= MAX_STAMPS}
                    title={nextFreePage
                      ? `Añade una firma del mismo tamaño en la página ${nextFreePage}`
                      : "Todas las hojas ya tienen firma; duplica el sello en la hoja actual"}
                    className="flex items-center gap-1.5 h-9 px-3 rounded-lg text-xs sm:text-sm font-medium text-white bg-white/10 hover:bg-white/20 disabled:opacity-40 cursor-pointer"
                  >
                    <CopyPlus size={15} aria-hidden />
                    {nextFreePage
                      ? (totalPages > 2 ? `Añadir firma en otra página (pág. ${nextFreePage})` : "Añadir firma en otra página")
                      : "Añadir otra firma en esta hoja"}
                  </button>
                )}
                {isSuggested && stamps.length === 1 ? (
                  <button
                    type="button"
                    onClick={() => { setIsSuggested(false); handleConfirm(); }}
                    className="flex items-center gap-1.5 h-9 px-4 rounded-lg bg-blue-600 hover:bg-blue-500 text-white text-sm font-semibold cursor-pointer ring-1 ring-blue-300/60"
                  >
                    <Check size={15} aria-hidden /> Aceptar posición sugerida
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={handleConfirm}
                    disabled={!stamps.length}
                    className="flex items-center gap-1.5 h-9 px-4 rounded-lg bg-blue-600 hover:bg-blue-500 disabled:opacity-40 text-white text-sm font-semibold cursor-pointer"
                  >
                    <Check size={15} aria-hidden />
                    {stamps.length > 1 ? `Confirmar ${stamps.length} firmas` : "Confirmar ubicación"}
                  </button>
                )}
              </div>
            </div>

            {/* Contador y lista de firmas colocadas con opción de saltar y quitar cada una (D07) */}
            {stamps.length > 0 && (
              <div className="flex items-center gap-2 flex-wrap pt-1 border-t border-white/10" role="region" aria-label="Firmas colocadas en el documento">
                <span className="text-xs font-medium text-blue-200">
                  {stamps.length === 1 ? "1 firma colocada:" : `${stamps.length} firmas colocadas:`}
                </span>
                {stamps.map((s, idx) => {
                  const selected = idx === active;
                  return (
                    <span
                      key={`${s.pagina}-${idx}`}
                      className={[
                        "inline-flex items-center gap-1 rounded-md text-xs font-medium transition-colors",
                        selected ? "bg-blue-600 text-white" : "bg-white/10 text-blue-100 hover:bg-white/20",
                      ].join(" ")}
                    >
                      <button
                        type="button"
                        onClick={() => { setActive(idx); scrollToStamp(s); }}
                        className="px-2 py-1 cursor-pointer"
                      >
                        Firma {idx + 1} · Pág. {s.pagina}{isSuggested && idx === 0 ? " (sugerida)" : ""}
                      </button>
                      <button
                        type="button"
                        onClick={() => removeStamp(idx)}
                        aria-label={`Quitar firma ${idx + 1} de la página ${s.pagina}`}
                        title="Quitar esta firma"
                        className="px-1.5 py-1 hover:bg-red-500/80 hover:text-white rounded-r-md cursor-pointer"
                      >
                        <X size={12} aria-hidden />
                      </button>
                    </span>
                  );
                })}
              </div>
            )}
          </div>
        )}

        {/* ── Documento: todas las páginas, se recorren con la rueda ─────────── */}
        <div className="relative flex-1 min-h-0 flex">
          {positioning && (haySolape || qrPequeno) && (
            <div role="status" className="absolute top-3 left-1/2 -translate-x-1/2 z-10 pointer-events-none px-3 py-2 rounded-lg bg-amber-950/95 border border-amber-400/40 shadow-lg space-y-1">
              {haySolape && (
                <p className="flex items-center gap-2 text-xs text-amber-100">
                  <AlertTriangle size={13} className="text-amber-300 flex-shrink-0" aria-hidden /> Una firma tapa a otra. Muévela a un espacio libre.
                </p>
              )}
              {qrPequeno && (
                <p className="flex items-center gap-2 text-xs text-amber-100">
                  <AlertTriangle size={13} className="text-amber-300 flex-shrink-0" aria-hidden /> Con este tamaño el QR podría no leerse si el documento se imprime.
                </p>
              )}
            </div>
          )}

          <div
            ref={setArea}
            className="flex-1 overflow-auto min-h-0"
            onPointerMove={onPointerMove}
            onPointerUp={endInteraction}
            onPointerCancel={endInteraction}
          >
            {loadError ? (
              <div className="flex flex-col items-center gap-3 mt-24 mx-auto text-white/80 text-center max-w-sm">
                <AlertTriangle size={32} className="text-amber-300" aria-hidden />
                <p className="text-sm">No se pudo abrir este PDF. Puede estar dañado, protegido con contraseña o haberse movido.</p>
              </div>
            ) : !pages ? (
              <div className="flex flex-col items-center gap-3 mt-24 text-white/70">
                <Loader2 size={32} className="animate-spin" aria-hidden />
                <p className="text-sm">Cargando PDF…</p>
              </div>
            ) : (
              <div className="w-max mx-auto flex flex-col items-center p-6" style={{ gap: PAGE_GAP }}>
                {pages.map((p, i) => {
                  const vp = viewports[i];
                  const pagina = i + 1;
                  return (
                    <div
                      key={i}
                      ref={(el) => { pageRefs.current[i] = el; }}
                      aria-label={`Página ${pagina}`}
                      className={["relative bg-white rounded-sm shadow-2xl select-none", positioning ? "cursor-crosshair" : ""].join(" ")}
                      style={{ width: vp.width, height: vp.height }}
                      onPointerDown={positioning ? (e) => placeAt(e, pagina) : undefined}
                    >
                      <PageCanvas page={p.proxy} viewport={vp} root={areaEl} />

                      {/* Firmas que el documento ya tiene: zonas ocupadas */}
                      {positioning && p.sigs.map((r, k) => {
                        const s = toScreenRect(vp, r);
                        return (
                          <div key={k} className="absolute pointer-events-none border-2 border-dashed border-amber-400 bg-amber-300/10"
                            style={{ left: s.left, top: s.top, width: s.width, height: s.height }}>
                            <span className="absolute -top-6 left-0 whitespace-nowrap text-[11px] font-semibold text-amber-200 bg-slate-900/85 px-1.5 py-0.5 rounded">
                              Firma existente
                            </span>
                          </div>
                        );
                      })}

                      {/* Tus firmas: vista previa real, arrastrables y redimensionables */}
                      {stamps.map((s, idx) => {
                        if (s.pagina !== pagina) return null;
                        const r = toScreenRect(vp, rectOf(s));
                        const esActiva = idx === active;
                        return (
                          <div
                            key={idx}
                            role={positioning ? "img" : undefined}
                            aria-label={positioning ? `Tu firma ${stamps.length > 1 ? idx + 1 + " " : ""}al ${Math.round(s.scale * 100)}%. Arrástrala o usa las flechas para moverla; teclas [ y ] para cambiar su tamaño.` : undefined}
                            className={[
                              "absolute rounded-sm shadow-lg touch-none",
                              esActiva ? "ring-2 ring-offset-1" : "ring-1",
                              solapados.has(idx) ? "ring-amber-400" : esActiva ? "ring-blue-500" : "ring-blue-400/60",
                              positioning ? (interacting === "move" && esActiva ? "cursor-grabbing" : "cursor-grab") : "pointer-events-none",
                            ].join(" ")}
                            style={{ left: r.left, top: r.top, width: r.width, height: r.height }}
                            onPointerDown={positioning ? (e) => startMove(e, idx) : undefined}
                          >
                            {estampado
                              ? <StampPreview width={r.width} height={r.height} titular={titular} />
                              : <div className="w-full h-full bg-blue-500/20" />}

                            {positioning && isSuggested && idx === 0 && (
                              <span className="absolute -top-6 right-0 whitespace-nowrap text-[11px] font-semibold text-blue-100 bg-blue-900/95 border border-blue-400/50 px-2 py-0.5 rounded shadow pointer-events-none">
                                Posición sugerida · revisa que esté libre
                              </span>
                            )}

                            {positioning && esActiva && handles.map((c) => (
                              <span
                                key={c}
                                onPointerDown={(e) => startResize(e, idx, c)}
                                aria-hidden
                                className={[
                                  "absolute w-4 h-4 rounded-full bg-white border-2 border-blue-600 shadow",
                                  c === "tl" ? "-left-2 -top-2 cursor-nwse-resize" : "",
                                  c === "tr" ? "-right-2 -top-2 cursor-nesw-resize" : "",
                                  c === "bl" ? "-left-2 -bottom-2 cursor-nesw-resize" : "",
                                  c === "br" ? "-right-2 -bottom-2 cursor-nwse-resize" : "",
                                ].join(" ")}
                              />
                            ))}

                            {positioning && stamps.length > 1 && (
                              <button
                                onPointerDown={(e) => e.stopPropagation()}
                                onClick={() => removeStamp(idx)}
                                aria-label={`Quitar la firma de la página ${s.pagina}`}
                                title="Quitar esta firma"
                                className="absolute -top-3 left-1/2 -translate-x-1/2 w-6 h-6 rounded-full bg-slate-800 text-white flex items-center justify-center shadow hover:bg-red-600"
                              >
                                <X size={13} aria-hidden />
                              </button>
                            )}
                          </div>
                        );
                      })}
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>
      </motion.div>
    </AnimatePresence>,
    document.body,
  );
}
