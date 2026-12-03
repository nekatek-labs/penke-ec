/**
 * Réplica a escala del sello de Penké (PenkeStampPainter en el backend):
 * 170 × 56 pt, QR a la izquierda y datos del titular a la derecha.
 * Se usa al posicionar la firma para que el usuario vea lo que obtendrá.
 */
interface Props {
  width: number;
  height: number;
  titular?: string;
}

// Módulos de un QR ilustrativo (21×21): patrones de posición + relleno fijo
const QR_SIZE = 21;
const QR_CELLS: [number, number][] = (() => {
  const cells: [number, number][] = [];
  const finder = (ox: number, oy: number) => {
    for (let y = 0; y < 7; y++)
      for (let x = 0; x < 7; x++)
        if (y === 0 || y === 6 || x === 0 || x === 6 || (x >= 2 && x <= 4 && y >= 2 && y <= 4)) cells.push([ox + x, oy + y]);
  };
  finder(0, 0); finder(14, 0); finder(0, 14);
  let seed = 7;
  for (let y = 0; y < QR_SIZE; y++)
    for (let x = 0; x < QR_SIZE; x++) {
      const inFinder = (x < 8 && y < 8) || (x > 12 && y < 8) || (x < 8 && y > 12);
      seed = (seed * 1103515245 + 12345) & 0x7fffffff;
      if (!inFinder && seed % 5 < 2) cells.push([x, y]);
    }
  return cells;
})();

export function StampPreview({ width, height, titular }: Props) {
  const f = width / 170; // px por punto PDF
  const pad = 3 * f;
  const qr = height - 2 * pad;
  const hoy = new Intl.DateTimeFormat("es-EC", { dateStyle: "short", timeStyle: "medium" }).format(new Date());

  return (
    <div
      className="w-full h-full flex items-center bg-white/85 select-none overflow-hidden"
      style={{ border: `${Math.max(0.6 * f, 0.75)}px solid transparent`, padding: pad, gap: pad }}
      aria-hidden
    >
      <svg width={qr} height={qr} viewBox={`0 0 ${QR_SIZE} ${QR_SIZE}`} className="flex-shrink-0" shapeRendering="crispEdges">
        {QR_CELLS.map(([x, y]) => <rect key={`${x}-${y}`} x={x} y={y} width={1} height={1} fill="#0f172a" />)}
      </svg>
      <div className="min-w-0 flex flex-col justify-center" style={{ lineHeight: 1.18 }}>
        <span style={{ fontSize: 4.2 * f, color: "#64748b" }}>FIRMADO ELECTRÓNICAMENTE POR</span>
        <span className="font-bold truncate" style={{ fontSize: 7 * f, color: "#0f172a", marginTop: 0.8 * f }}>
          {(titular || "TU NOMBRE").toUpperCase()}
        </span>
        <span style={{ fontSize: 4.5 * f, color: "#334155", marginTop: 0.8 * f }}>{hoy}</span>
        <span className="truncate" style={{ fontSize: 4.2 * f, color: "#2563eb", marginTop: 0.8 * f }}>
          Firmado con Penké · Verificable en FirmaEC
        </span>
      </div>
    </div>
  );
}
