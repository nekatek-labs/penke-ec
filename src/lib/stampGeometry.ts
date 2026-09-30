/**
 * Geometría del sello de Penké en puntos PDF: 170 × 56 pt, anclado en la
 * esquina inferior izquierda (lower-left). El backend la confirma en
 * /pdf/placement-info; estos valores son el respaldo si no responde.
 */
export const DEFAULT_STAMP_W_PT = 170;
export const DEFAULT_STAMP_H_PT = 56;

/** Escala proporcional permitida (igual que StampGeometry en el backend). */
export const STAMP_MIN_SCALE = 0.55;
export const STAMP_MAX_SCALE = 2.0;
/** Por debajo de esta escala el QR impreso puede costar leerlo. */
export const STAMP_QR_WARN_SCALE = 0.75;
/** Máximo de firmas visibles por documento (igual que el backend). */
export const MAX_STAMPS = 50;

export type Corner = "BL" | "BR" | "TL" | "TR";

/**
 * Calcula la posición lower-left del sello en coords PDF para cada esquina.
 * viewBox = [x0, y0, x1, y1] en puntos PDF (CropBox o MediaBox).
 */
export function computeCornerPos(
  viewBox: number[],
  corner: Corner,
  stampW: number,
  stampH: number,
): { x: number; y: number } {
  const margin = 18;
  const [x0, y0, x1, y1] = viewBox;
  const map: Record<Corner, { x: number; y: number }> = {
    BL: { x: x0 + margin,            y: y0 + margin },
    BR: { x: x1 - stampW - margin,   y: y0 + margin },
    TL: { x: x0 + margin,            y: y1 - stampH - margin },
    TR: { x: x1 - stampW - margin,   y: y1 - stampH - margin },
  };
  return map[corner];
}

/**
 * Fuerza (x, y) lower-left dentro de los límites de la página.
 * viewBox = [x0, y0, x1, y1] en puntos PDF.
 */
export function clampToPage(
  x: number,
  y: number,
  viewBox: number[],
  stampW: number,
  stampH: number,
): { x: number; y: number } {
  const [x0, y0, x1, y1] = viewBox;
  return {
    x: Math.max(x0, Math.min(x1 - stampW, x)),
    y: Math.max(y0, Math.min(y1 - stampH, y)),
  };
}

/** Devuelve true si el sello (lower-left x/y, stampW/stampH) cabe en viewBox. */
export function isInsidePage(
  x: number,
  y: number,
  stampW: number,
  stampH: number,
  viewBox: number[],
): boolean {
  const [x0, y0, x1, y1] = viewBox;
  return x >= x0 && y >= y0 && x + stampW <= x1 && y + stampH <= y1;
}
