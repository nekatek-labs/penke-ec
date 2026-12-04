import { invoke } from "@tauri-apps/api/core";

const BASE = "http://127.0.0.1:8765";
// Browser-only Vite development can use the mock backend; packaged Tauri must
// always provide the session token or the real backend returns 401.
const backendToken = invoke<string>("backend_session_token").catch(() => "");

export class ApiError extends Error {
  constructor(message: string, public readonly code?: string, public readonly path?: string) {
    super(message);
    this.name = "ApiError";
  }
}

async function post<T>(path: string, body: unknown): Promise<T> {
  const token = await backendToken;
  const res = await fetch(`${BASE}${path}`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  let data: Record<string, unknown>;
  try { data = JSON.parse(text); } catch { throw new ApiError(text || `Error HTTP ${res.status}`); }
  if (!res.ok) {
    throw new ApiError(
      (data.error as string) ?? "Error desconocido",
      data.code as string | undefined,
      data.path as string | undefined
    );
  }
  return data as T;
}

async function get<T>(path: string): Promise<T> {
  const token = await backendToken;
  const res = await fetch(`${BASE}${path}`, {
    headers: { Authorization: `Bearer ${token}` },
  });
  const text = await res.text();
  let data: Record<string, unknown>;
  try { data = JSON.parse(text); } catch { throw new ApiError(text || `Error HTTP ${res.status}`); }
  if (!res.ok) {
    throw new ApiError(
      (data.error as string) ?? "Error desconocido",
      data.code as string | undefined
    );
  }
  return data as T;
}

export interface FirmarRequest {
  rutaDocumento: string;
  rutaCertificado?: string;
  alias?: string;
  clave: string;
  tipoFirma: "archivo" | "token";
  /** Cualquier valor no vacío dibuja el sello de Penké; vacío = firma invisible. */
  estampado?: string;
  razonFirma?: string;
  localizacion?: string;
  pagina?: number;
  /** Borde izquierdo del sello en coords PDF (lower-left). El backend convierte al anclaje de FirmaEC. */
  stampLeft?: number;
  /** Borde inferior del sello en coords PDF (lower-left). El backend convierte al anclaje de FirmaEC. */
  stampBottom?: number;
  /** Escala proporcional del sello (0.4–2); 1 = 170 × 56 pt. */
  stampScale?: number;
  /** Varias firmas visibles: el documento se firma una vez por sello. Si viene, reemplaza a pagina/stamp*. */
  sellos?: { pagina: number; stampLeft: number; stampBottom: number; stampScale: number }[];
  /** Carpeta base donde se creará {carpetaBaseUsuario}/Penké Firmas/{nombre}_penke.pdf */
  carpetaBaseUsuario?: string;
  /** QR con URL de verificación en lugar de texto. */
  qrVerificable?: boolean;
}

export interface Verificacion {
  id: string;
  url: string;
  /** "pendiente": sin conexión al firmar; la app lo reintenta en segundo plano. */
  estado: "registrado" | "pendiente";
}

export interface PlacementUsed {
  page: number;
  /** Borde izquierdo real del sello en coords PDF (del /Rect inspeccionado post-firma) */
  left: number;
  bottom: number;
  right?: number;
  top?: number;
  widthPt: number;
  heightPt: number;
}

export interface FirmarResponse {
  rutaFirmado: string;
  carpetaSalida?: string;
  nombreFirmado?: string;
  firmante: string;
  cedula: string;
  backendBuildId?: string;
  /** Posición efectiva del sello (solo cuando hay estampado visible). Útil para calibración. */
  placementUsed?: PlacementUsed;
  /** Presente cuando el sello lleva QR verificable. */
  verificacion?: Verificacion;
}

export interface PlacementInfoRequest {
  rutaDocumento: string;
  pagina?: number;
  estampado?: string;
}

export interface PlacementInfoResponse {
  page: {
    left: number;
    bottom: number;
    right: number;
    top: number;
    rotation: number;
    numPages: number;
  };
  stamp: {
    widthPt: number;
    heightPt: number;
    anchor: "LOWER_LEFT";
    type: string;
    minScale?: number;
    maxScale?: number;
  };
  defaultPosition: {
    left: number;
    bottom: number;
  };
}

export type EstadoCertificadoVerificacion =
  | "VALIDO"
  | "REVOCACION_DESCONOCIDA"
  | "CADUCADO"
  | "NO_VIGENTE"
  | "REVOCADO"
  | "NO_CONFIABLE";

export interface Firma {
  cedula: string; firmante: string; entidad: string;
  fecha: string; estado: "valida" | "invalida"; razon: string;
  /** Motivo si la firma no es válida o advertencia (p. ej. revocación no consultada). */
  aviso?: string;
  /** Detalle técnico de cada comprobación (integridad, cadena, vigencia, revocación y sello de tiempo). */
  integra?: boolean;
  certificadoEstado?: EstadoCertificadoVerificacion;
  certificadoDetalle?: string;
  selloTiempo?: boolean;
}
export interface VerificarResponse {
  firmas: Firma[];
  docValido: boolean;
  sinCambiosPosteriores?: boolean;
}

export interface ValidarResponse {
  valido: boolean; cedula: string; nombre: string; apellido: string;
  cargo: string; institucion: string; validoDesde: string; validoHasta: string;
  emisor: string; caducado: boolean; revocado: boolean;
}

export interface TokenInfo {
  alias: string; nombre: string; cedula: string;
  cargo: string; institucion: string; validoHasta: string;
}
export interface TokensResponse { tokens: TokenInfo[]; }

export const api = {
  firmar:         (req: FirmarRequest) => post<FirmarResponse>("/firmar", req),
  placementInfo:  (req: PlacementInfoRequest) => post<PlacementInfoResponse>("/pdf/placement-info", req),
  verificar:      (rutaDocumento: string) => post<VerificarResponse>("/verificar", { rutaDocumento }),
  validar:        (rutaCertificado: string, clave: string) => post<ValidarResponse>("/validar", { rutaCertificado, clave }),
  tokens:         () => get<TokensResponse>("/tokens"),
};
