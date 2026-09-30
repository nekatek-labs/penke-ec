import { useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { motion, AnimatePresence } from "framer-motion";
import { CheckCircle2, AlertTriangle, FileText, Check, X, Eye, PenLine } from "lucide-react";
import { DropZone }        from "../components/DropZone";
import { PdfViewerModal }  from "../components/PdfViewerModal";
import { toast }           from "../components/Toast";
import { api, type Firma } from "../lib/api";

export function VerificarPage() {
  const navigate = useNavigate();
  const [doc, setDoc]           = useState("");
  const [loading, setLoading]   = useState(false);
  const [firmas, setFirmas]     = useState<Firma[] | null>(null);
  const [docValido, setDocValido] = useState(false);
  const [error, setError]       = useState("");
  const [viewingDoc, setViewingDoc] = useState(false);
  const location = useLocation();

  // Desde el historial se llega con el documento ya elegido
  useEffect(() => {
    const incoming = (location.state as { doc?: string } | null)?.doc;
    if (incoming) { setDoc(incoming); setFirmas(null); setError(""); }
  }, [location.key]); // eslint-disable-line react-hooks/exhaustive-deps

  async function verificar() {
    if (!doc) { setError("Selecciona un documento PDF."); return; }
    setLoading(true); setError(""); setFirmas(null);
    try {
      const res = await api.verificar(doc);
      setFirmas(res.firmas); setDocValido(res.docValido);
      toast(`${res.firmas.length} firma(s) encontrada(s)`, res.docValido ? "success" : "info");
    } catch (e: unknown) {
      const msg = e instanceof Error ? e.message : String(e);
      setError(msg); toast(msg, "error");
    } finally { setLoading(false); }
  }

  const nombreDoc = doc.split(/[\\/]/).pop() ?? "";
  const invalidas = firmas?.filter((f) => f.estado !== "valida").length ?? 0;
  const resumen = firmas === null ? null
    : firmas.length === 0 ? { ok: false, titulo: "Este PDF no tiene firmas", detalle: "No encontramos firmas electrónicas en el documento." }
    : invalidas > 0 ? { ok: false, titulo: invalidas === 1 ? "Una firma no es válida" : `${invalidas} firmas no son válidas`, detalle: "Revisa el detalle de cada firma abajo." }
    : !docValido ? { ok: false, titulo: "El documento cambió después de firmarse", detalle: "Las firmas son válidas, pero se agregó contenido sin firmar después de la última firma." }
    : { ok: true, titulo: firmas.length === 1 ? "Firma válida" : `Las ${firmas.length} firmas son válidas`, detalle: "El documento no fue modificado después de firmarse." };

  return (
    <div className="max-w-2xl mx-auto space-y-6">
      {viewingDoc && doc && (
        <PdfViewerModal ruta={doc} onClose={() => setViewingDoc(false)} />
      )}

      <div>
        <h1 className="text-2xl font-bold text-slate-800">Verificar PDF firmado</h1>
        <p className="text-sm text-slate-600 mt-1">Comprueba quién firmó un documento y si fue modificado después de firmarse.</p>
      </div>

      <div className="bg-white rounded-2xl border border-slate-100 shadow-sm p-5 space-y-4">
        <p className="text-sm font-medium text-slate-700">Documento PDF</p>
        <DropZone
          label="Seleccionar PDF"
          accept={["pdf"]}
          value={doc}
          onChange={(p) => { setDoc(p); setFirmas(null); setError(""); }}
        />

        {/* Acciones sobre el documento seleccionado */}
        {doc && (
          <div className="flex items-center gap-2">
            <button
              onClick={() => setViewingDoc(true)}
              className="flex items-center gap-1.5 text-xs text-blue-600 hover:text-blue-800 transition-colors px-2 py-1 rounded-lg hover:bg-blue-50"
            >
              <Eye size={12} /> Ver documento
            </button>
          </div>
        )}

        <AnimatePresence>
          {error && (
            <motion.div
              initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }}
              role="alert"
              className="bg-red-50 border border-red-200 text-red-700 rounded-xl px-4 py-3 text-sm flex gap-2 items-start"
            >
              <AlertTriangle size={14} className="flex-shrink-0 mt-0.5" />
              <span>{error}</span>
            </motion.div>
          )}
        </AnimatePresence>

        <motion.button
          whileTap={{ scale: 0.985 }}
          onClick={verificar}
          disabled={loading || !doc}
          className="w-full py-3 rounded-xl bg-blue-600 hover:bg-blue-700 disabled:opacity-50 text-white font-semibold text-sm transition-all shadow-md"
        >
          {loading ? "Verificando…" : "Verificar documento"}
        </motion.button>
      </div>

      {/* Resultados — región aria-live */}
      <div aria-live="polite" aria-atomic="true">
        <AnimatePresence>
          {firmas !== null && (
            <motion.div initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} className="space-y-3">
              {/* Banner de resultado */}
              <div
                className={[
                  "rounded-xl px-5 py-4 flex items-center justify-between gap-4 border",
                  resumen?.ok ? "bg-green-50 border-green-200" : "bg-amber-50 border-amber-200",
                ].join(" ")}
              >
                <div className="flex items-center gap-4">
                  {resumen?.ok
                    ? <CheckCircle2 size={32} className="text-green-600 flex-shrink-0" aria-hidden />
                    : <AlertTriangle size={32} className="text-amber-600 flex-shrink-0" aria-hidden />}
                  <div>
                    <p className={["font-bold", resumen?.ok ? "text-green-800" : "text-amber-900"].join(" ")}>
                      {resumen?.titulo}
                    </p>
                    <p className="text-sm text-slate-700 mt-0.5">{resumen?.detalle}</p>
                  </div>
                </div>
                {doc && (
                  <div className="flex items-center gap-2 flex-shrink-0">
                    <button
                      onClick={() => setViewingDoc(true)}
                      className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-xs font-medium border border-slate-200 text-slate-600 hover:bg-white transition-all"
                    >
                      <Eye size={13} aria-hidden /> Ver documento
                    </button>
                    <button
                      onClick={() => navigate("/firmar", { state: { doc } })}
                      className="flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs font-medium border border-slate-300 bg-white text-slate-700 hover:bg-slate-50 transition-all"
                    >
                      <PenLine size={13} aria-hidden /> Agregar mi firma
                    </button>
                  </div>
                )}
              </div>

              {/* Tabla de firmas */}
              {firmas.length > 0 && (
                <div className="bg-white rounded-2xl border border-slate-100 shadow-sm overflow-hidden">
                  <table className="w-full text-sm" aria-label={`Firmas del documento ${nombreDoc}`}>
                    <caption className="sr-only">
                      Listado de {firmas.length} firma{firmas.length !== 1 ? "s" : ""} encontrada{firmas.length !== 1 ? "s" : ""} en {nombreDoc}
                    </caption>
                    <thead>
                      <tr className="border-b border-slate-100 text-xs text-slate-600 uppercase tracking-wide">
                        <th scope="col" className="text-left px-5 py-3">Firmante</th>
                        <th scope="col" className="text-left px-5 py-3">Fecha</th>
                        <th scope="col" className="text-left px-5 py-3">Estado</th>
                      </tr>
                    </thead>
                    <tbody>
                      {firmas.map((f, i) => (
                        <motion.tr
                          key={i}
                          initial={{ opacity: 0, x: -12 }} animate={{ opacity: 1, x: 0 }}
                          transition={{ delay: i * 0.06 }}
                          className="border-b border-slate-50 last:border-0 hover:bg-slate-50/50"
                        >
                          <td className="px-5 py-3">
                            <p className="font-semibold text-slate-800">{f.firmante}</p>
                            <p className="text-xs text-slate-600">
                              {[f.cedula && `C.I. ${f.cedula}`, f.entidad && `emitido por ${f.entidad}`].filter(Boolean).join(" · ")}
                            </p>
                            {f.razon && <p className="text-xs text-slate-600 italic">Razón: {f.razon}</p>}
                            {f.aviso && (
                              <p className={`text-xs mt-1 ${f.estado === "valida" ? "text-amber-800" : "text-red-700"}`}>{f.aviso}</p>
                            )}
                          </td>
                          <td className="px-5 py-3 text-xs text-slate-700 whitespace-nowrap tabular-nums">{f.fecha}</td>
                          <td className="px-5 py-3">
                            <span className={[
                              "inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-semibold",
                              f.estado === "valida" ? "bg-green-100 text-green-700" : "bg-red-100 text-red-700",
                            ].join(" ")}>
                              {f.estado === "valida" ? <Check size={11} aria-hidden /> : <X size={11} aria-hidden />}
                              {f.estado === "valida" ? "Válida" : "Inválida"}
                            </span>
                          </td>
                        </motion.tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}

              {/* Sin firmas */}
              {firmas.length === 0 && (
                <div className="bg-slate-50 rounded-xl px-5 py-10 text-center">
                  <FileText size={32} className="text-slate-300 mx-auto mb-2" />
                  <p className="text-sm text-slate-600">Puedes firmarlo tú con uno de tus perfiles.</p>
                  <button
                    onClick={() => navigate("/firmar", { state: { doc } })}
                    className="mt-4 inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-blue-600 text-white text-sm font-medium hover:bg-blue-700 transition-all"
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
