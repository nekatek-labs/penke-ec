import { useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { motion, AnimatePresence } from "framer-motion";
import {
  CheckCircle2, AlertTriangle, FileText, Check, X, Eye, PenLine, HelpCircle, ChevronDown,
} from "lucide-react";
import { DropZone }       from "../components/DropZone";
import { PdfViewerModal } from "../components/PdfViewerModal";
import { CedulaMask }     from "../components/CedulaMask";
import { toast }          from "../components/Toast";
import { api, type Firma } from "../lib/api";

type CheckState = "ok" | "fail" | "unverified";

interface VerificationCheck {
  label: string;
  detail: string;
  state: CheckState;
}

function buildChecksForSignature(f: Firma, docSinCambios: boolean): VerificationCheck[] {
  const certState = f.certificadoEstado;
  const avisoLower = (f.aviso ?? "").toLowerCase();

  // 1. Integridad
  const integraOk = f.integra !== undefined ? f.integra : f.estado === "valida" || !avisoLower.includes("modific");
  const integridad: VerificationCheck = !integraOk
    ? {
        label: "Integridad de los datos firmados",
        detail: "El contenido cubierto por esta firma fue alterado.",
        state: "fail",
      }
    : !docSinCambios
    ? {
        label: "Integridad del documento",
        detail: "Esta firma no cambió, pero se añadieron modificaciones posteriores al PDF.",
        state: "fail",
      }
    : {
        label: "Integridad del documento",
        detail: "Los bytes cubiertos por la firma coinciden exactamente y no hay cambios posteriores.",
        state: "ok",
      };

  // 2. Cadena de confianza
  const cadena: VerificationCheck =
    certState === "NO_CONFIABLE"
      ? {
          label: "Cadena de confianza",
          detail: f.certificadoDetalle || "El emisor no pertenece a las entidades certificadoras acreditadas en Ecuador.",
          state: "fail",
        }
      : {
          label: "Cadena de confianza",
          detail: f.entidad
            ? `Emitido bajo una raíz acreditada en Ecuador (${f.entidad}).`
            : "Emitido por una entidad de certificación acreditada en Ecuador.",
          state: "ok",
        };

  // 3. Vigencia al momento de firmar
  const vigencia: VerificationCheck =
    certState === "CADUCADO" || certState === "NO_VIGENTE"
      ? {
          label: "Vigencia al momento de la firma",
          detail: f.certificadoDetalle || "El certificado no estaba vigente en la fecha de la firma.",
          state: "fail",
        }
      : certState === "NO_CONFIABLE" && !f.entidad
      ? {
          label: "Vigencia al momento de la firma",
          detail: "No comprobado por falta de certificado legible.",
          state: "unverified",
        }
      : {
          label: "Vigencia al momento de la firma",
          detail: `El certificado era válido en la fecha registrada (${f.fecha}).`,
          state: "ok",
        };

  // 4. Revocación (OCSP / CRL)
  const revocacionNoComprobada =
    certState === "REVOCACION_DESCONOCIDA" ||
    (!certState && (avisoLower.includes("ocsp") || avisoLower.includes("crl") || avisoLower.includes("revocación")));

  const revocacion: VerificationCheck =
    certState === "REVOCADO"
      ? {
          label: "Estado de revocación (OCSP / CRL)",
          detail: f.certificadoDetalle || "El certificado figura como revocado por la entidad emisora.",
          state: "fail",
        }
      : revocacionNoComprobada || certState === "NO_CONFIABLE"
      ? {
          label: "Estado de revocación (OCSP / CRL)",
          detail: "No comprobado: no hubo conexión o la entidad emisora no respondió a la consulta en línea.",
          state: "unverified",
        }
      : {
          label: "Estado de revocación (OCSP / CRL)",
          detail: "Consultado con la entidad certificadora; no figura como revocado.",
          state: "ok",
        };

  // 5. Sello de tiempo
  const selloTiempo: VerificationCheck =
    f.selloTiempo === true
      ? {
          label: "Sello de tiempo criptográfico (TSA)",
          detail: "Incluye sello de tiempo RFC 3161 emitido por una autoridad de sellado.",
          state: "ok",
        }
      : {
          label: "Sello de tiempo criptográfico (TSA)",
          detail: "No comprobado con TSA externa: la firma utiliza la hora declarada del equipo al firmar.",
          state: "unverified",
        };

  return [integridad, cadena, vigencia, revocacion, selloTiempo];
}

function CheckIcon({ state }: { state: CheckState }) {
  if (state === "ok") return <Check size={14} className="text-green-700 flex-shrink-0 mt-0.5" aria-hidden />;
  if (state === "fail") return <X size={14} className="text-red-700 flex-shrink-0 mt-0.5" aria-hidden />;
  return <HelpCircle size={14} className="text-amber-700 flex-shrink-0 mt-0.5" aria-hidden />;
}

export function VerificarPage() {
  const navigate = useNavigate();
  const [doc, setDoc]             = useState("");
  const [loading, setLoading]     = useState(false);
  const [firmas, setFirmas]       = useState<Firma[] | null>(null);
  const [docValido, setDocValido] = useState(false);
  const [sinCambios, setSinCambios] = useState(true);
  const [error, setError]         = useState("");
  const [viewingDoc, setViewingDoc] = useState(false);
  const location = useLocation();

  async function ejecutarVerificacion(rutaObjetivo: string, silenciarToast = false) {
    if (!rutaObjetivo) { setError("Selecciona un documento PDF."); return; }
    setLoading(true); setError(""); setFirmas(null);
    try {
      const res = await api.verificar(rutaObjetivo);
      setFirmas(res.firmas);
      setDocValido(res.docValido);
      setSinCambios(res.sinCambiosPosteriores ?? res.docValido);
      if (!silenciarToast) {
        toast(`${res.firmas.length} firma(s) encontrada(s)`, res.docValido ? "success" : "info");
      }
    } catch (e: unknown) {
      const msg = e instanceof Error ? e.message : String(e);
      setError(msg); toast(msg, "error");
    } finally { setLoading(false); }
  }

  // Desde Historial, Inicio o Confirmación se llega con el documento ya elegido
  useEffect(() => {
    const state = location.state as { doc?: string; autoVerify?: boolean } | null;
    if (state?.doc) {
      setDoc(state.doc);
      setFirmas(null);
      setError("");
      if (state.autoVerify) {
        void ejecutarVerificacion(state.doc, true);
      }
    }
  }, [location.key]); // eslint-disable-line react-hooks/exhaustive-deps

  const nombreDoc = doc.split(/[\\/]/).pop() ?? "";
  const invalidas = firmas?.filter((f) => f.estado !== "valida").length ?? 0;
  const hayRevocacionSinComprobar = firmas?.some(
    (f) => f.certificadoEstado === "REVOCACION_DESCONOCIDA" || (f.aviso ?? "").toLowerCase().includes("revoc"),
  ) ?? false;

  const resumen = firmas === null ? null
    : firmas.length === 0 ? { ok: false, titulo: "Este PDF no tiene firmas", detalle: "No encontramos firmas electrónicas embebidas en el documento." }
    : invalidas > 0 ? { ok: false, titulo: invalidas === 1 ? "Una firma no es válida" : `${invalidas} firmas no son válidas`, detalle: "Revisa abajo qué comprobación falló en cada firma." }
    : !docValido ? { ok: false, titulo: "El documento cambió después de firmarse", detalle: "Las firmas eran válidas, pero se agregó o alteró contenido después de la última firma." }
    : hayRevocacionSinComprobar
    ? { ok: true, warn: true, titulo: firmas.length === 1 ? "Firma íntegra (revocación no comprobada)" : `${firmas.length} firmas íntegras (revocación no comprobada)`, detalle: "El documento no fue modificado, pero no se pudo consultar en línea si el certificado fue revocado." }
    : { ok: true, warn: false, titulo: firmas.length === 1 ? "Firma válida" : `Las ${firmas.length} firmas son válidas`, detalle: "El documento no fue modificado después de firmarse." };

  return (
    <div className="max-w-2xl mx-auto space-y-6">
      {viewingDoc && doc && (
        <PdfViewerModal ruta={doc} onClose={() => setViewingDoc(false)} />
      )}

      <div>
        <h1 className="text-2xl font-bold text-slate-800">Verificar PDF firmado</h1>
        <p className="text-sm text-slate-600 mt-1">
          Comprueba la integridad del archivo, la entidad emisora, la vigencia y el estado de revocación de cada firma.
        </p>
      </div>

      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-4">
        <p className="text-sm font-medium text-slate-700">Documento PDF</p>
        <DropZone
          label="Seleccionar o arrastrar PDF firmado"
          accept={["pdf"]}
          value={doc}
          onChange={(p) => { setDoc(p); setFirmas(null); setError(""); }}
        />

        {doc && (
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={() => setViewingDoc(true)}
              className="flex items-center gap-1.5 text-xs font-semibold text-blue-700 hover:text-blue-900 transition-colors px-2.5 py-1.5 rounded-lg hover:bg-blue-50 cursor-pointer"
            >
              <Eye size={13} aria-hidden /> Ver en Penké
            </button>
          </div>
        )}

        <AnimatePresence>
          {error && (
            <motion.div
              initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }}
              role="alert"
              className="bg-red-50 border border-red-200 text-red-800 rounded-xl px-4 py-3 text-sm flex gap-2 items-start"
            >
              <AlertTriangle size={15} className="flex-shrink-0 mt-0.5 text-red-600" aria-hidden />
              <span>{error}</span>
            </motion.div>
          )}
        </AnimatePresence>

        <motion.button
          type="button"
          whileTap={{ scale: 0.985 }}
          onClick={() => ejecutarVerificacion(doc)}
          disabled={loading || !doc}
          className="w-full py-3 rounded-xl bg-blue-600 hover:bg-blue-700 disabled:opacity-50 text-white font-semibold text-sm transition-all shadow-md cursor-pointer"
        >
          {loading ? "Verificando firmas…" : "Verificar documento"}
        </motion.button>
      </div>

      {/* Resultados — región aria-live */}
      <div aria-live="polite" aria-atomic="true">
        <AnimatePresence>
          {firmas !== null && (
            <motion.div initial={{ opacity: 0, y: 12 }} animate={{ opacity: 1, y: 0 }} className="space-y-4">
              {/* Banner de resultado */}
              <div
                className={[
                  "rounded-2xl px-5 py-4 flex items-center justify-between gap-4 border flex-wrap",
                  resumen?.ok && !resumen.warn
                    ? "bg-green-50 border-green-200"
                    : "bg-amber-50 border-amber-200",
                ].join(" ")}
              >
                <div className="flex items-center gap-3.5 min-w-0 flex-1">
                  {resumen?.ok && !resumen.warn
                    ? <CheckCircle2 size={32} className="text-green-600 flex-shrink-0" aria-hidden />
                    : <AlertTriangle size={32} className="text-amber-600 flex-shrink-0" aria-hidden />}
                  <div className="min-w-0">
                    <p className={["font-bold text-base", resumen?.ok && !resumen.warn ? "text-green-900" : "text-amber-900"].join(" ")}>
                      {resumen?.titulo}
                    </p>
                    <p className="text-sm text-slate-700 mt-0.5">{resumen?.detalle}</p>
                  </div>
                </div>
                {doc && (
                  <div className="flex items-center gap-2 flex-shrink-0">
                    <button
                      type="button"
                      onClick={() => setViewingDoc(true)}
                      className="flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs font-semibold border border-slate-300 bg-white text-slate-700 hover:bg-slate-50 transition-all cursor-pointer"
                    >
                      <Eye size={13} aria-hidden /> Ver en Penké
                    </button>
                    <button
                      type="button"
                      onClick={() => navigate("/firmar", { state: { doc } })}
                      className="flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs font-semibold border border-slate-300 bg-white text-slate-700 hover:bg-slate-50 transition-all cursor-pointer"
                    >
                      <PenLine size={13} aria-hidden /> Agregar mi firma
                    </button>
                  </div>
                )}
              </div>

              {/* Tarjetas de cada firma con desglose "Qué se comprobó" (D20) */}
              {firmas.length > 0 && (
                <div className="space-y-3" aria-label={`Firmas del documento ${nombreDoc}`}>
                  {firmas.map((f, i) => {
                    const checks = buildChecksForSignature(f, sinCambios);
                    const hasUnverified = checks.some((c) => c.state === "unverified");
                    const openByDefault = f.estado !== "valida" || !docValido || f.certificadoEstado === "REVOCACION_DESCONOCIDA";
                    return (
                      <div key={i} className="bg-white rounded-2xl border border-slate-200 shadow-sm overflow-hidden">
                        <div className="p-5 flex items-start justify-between gap-4 flex-wrap">
                          <div className="min-w-0 flex-1 space-y-1">
                            <p className="text-sm font-bold text-slate-900">{f.firmante || "Firmante sin nombre"}</p>
                            <div className="text-xs text-slate-600 flex items-center gap-1.5 flex-wrap">
                              {f.cedula && <CedulaMask cedula={f.cedula} />}
                              {f.cedula && f.entidad && <span aria-hidden>·</span>}
                              {f.entidad && <span>Emitido por {f.entidad}</span>}
                            </div>
                            <p className="text-xs text-slate-600 tabular-nums">Fecha declarada: {f.fecha}</p>
                            {f.razon && <p className="text-xs text-slate-700">Razón: {f.razon}</p>}
                            {f.aviso && (
                              <p className={`text-xs font-medium mt-1 ${f.estado === "valida" ? "text-amber-800" : "text-red-700"}`}>
                                {f.aviso}
                              </p>
                            )}
                          </div>
                          <span className={[
                            "inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-semibold flex-shrink-0",
                            f.estado === "valida" ? "bg-green-100 text-green-800" : "bg-red-100 text-red-800",
                          ].join(" ")}>
                            {f.estado === "valida" ? <Check size={12} aria-hidden /> : <X size={12} aria-hidden />}
                            {f.estado === "valida" ? "Válida" : "Inválida"}
                          </span>
                        </div>

                        <details open={openByDefault} className="group border-t border-slate-100 bg-slate-50/60">
                          <summary className="px-5 py-3 flex items-center justify-between gap-3 cursor-pointer list-none text-xs font-semibold text-slate-700 hover:bg-slate-100/80">
                            <span>
                              Qué se comprobó en esta firma
                              {hasUnverified && <span className="font-normal text-slate-600"> (incluye puntos no comprobados)</span>}
                            </span>
                            <ChevronDown size={15} className="text-slate-500 transition-transform group-open:rotate-180 flex-shrink-0" aria-hidden />
                          </summary>
                          <div className="px-5 pb-4 pt-2 space-y-2.5 border-t border-slate-100 bg-white">
                            <ul className="space-y-2">
                              {checks.map((c) => (
                                <li key={c.label} className="flex items-start gap-2.5 text-xs">
                                  <CheckIcon state={c.state} />
                                  <div className="min-w-0 flex-1">
                                    <div className="flex items-center gap-2 flex-wrap">
                                      <span className="font-semibold text-slate-800">{c.label}</span>
                                      <span className={[
                                        "px-1.5 py-0.5 rounded text-[11px] font-semibold",
                                        c.state === "ok"
                                          ? "bg-green-50 text-green-800"
                                          : c.state === "fail"
                                          ? "bg-red-50 text-red-800"
                                          : "bg-amber-50 text-amber-800",
                                      ].join(" ")}>
                                        {c.state === "ok" ? "Comprobado" : c.state === "fail" ? "No superado" : "No comprobado"}
                                      </span>
                                    </div>
                                    <p className="text-slate-600 mt-0.5 leading-relaxed">{c.detail}</p>
                                  </div>
                                </li>
                              ))}
                            </ul>
                            <p className="pt-2 border-t border-slate-100 text-xs text-slate-600 leading-relaxed">
                              <strong>Alcance:</strong> Penké verifica matemáticamente la firma PAdES y la cadena de entidades acreditadas en Ecuador. Si la revocación figura como «No comprobado», vuelve a verificar con conexión a internet.
                            </p>
                          </div>
                        </details>
                      </div>
                    );
                  })}
                </div>
              )}

              {/* Sin firmas */}
              {firmas.length === 0 && (
                <div className="bg-slate-50 border border-slate-200 rounded-2xl px-5 py-10 text-center">
                  <FileText size={32} className="text-slate-400 mx-auto mb-2" aria-hidden />
                  <p className="text-sm text-slate-700">Puedes firmarlo ahora con uno de tus perfiles.</p>
                  <button
                    type="button"
                    onClick={() => navigate("/firmar", { state: { doc } })}
                    className="mt-4 inline-flex items-center gap-1.5 px-4 py-2.5 rounded-xl bg-blue-600 text-white text-sm font-semibold hover:bg-blue-700 transition-all cursor-pointer"
                  >
                    Firmar este documento
                  </button>
                </div>
              )}
            </motion.div>
          )}
        </AnimatePresence>
      </div>
    </div>
  );
}
