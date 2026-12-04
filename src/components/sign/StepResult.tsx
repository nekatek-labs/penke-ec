import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { motion } from "framer-motion";
import {
  CheckCircle2, AlertCircle, Eye, ExternalLink, FolderOpen, ArrowRight, ArrowLeft,
  Files, QrCode, Share2, ShieldCheck, Loader2, AlertTriangle,
} from "lucide-react";
import { PdfViewerModal }  from "../PdfViewerModal";
import { PdfThumbnail }    from "../PdfThumbnail";
import { CedulaMask }      from "../CedulaMask";
import { toast }           from "../Toast";
import { api, type VerificarResponse } from "../../lib/api";
import { normalizeDisplayPath } from "../../lib/paths";
import { openWithDefaultApp, revealInFolder, errorMessage, copyPath, sharePdf, shareErrorMessage } from "../../lib/fileActions";
import type { SignResult } from "./SignWizard";

interface Props {
  result: SignResult;
  onSignAnother: () => void;
  onBack: () => void;
}

export function StepResult({ result, onSignAnother, onBack }: Props) {
  const navigate = useNavigate();
  const [showViewer, setShowViewer] = useState(false);
  const [openError, setOpenError] = useState<string | null>(null);
  const [verifying, setVerifying] = useState(false);
  const [verifyData, setVerifyData] = useState<VerificarResponse | null>(null);
  const [verifyError, setVerifyError] = useState<string | null>(null);

  // ── Resultado de lote ──────────────────────────────────────────────────────
  if (result.kind === "batch") {
    const { completed, failed, outputFolder } = result;
    const normalizedFolder = outputFolder ? normalizeDisplayPath(outputFolder) : "";
    const total = completed.length + failed.length;
    const allOk = failed.length === 0;
    const allFailed = completed.length === 0;

    async function abrirCarpeta() {
      if (!outputFolder) return;
      const r = await revealInFolder(outputFolder);
      if (!r.ok) toast("No se pudo abrir la carpeta.", "error");
    }

    return (
      <motion.div initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }}
        className="space-y-4">
        <div className={[
          "rounded-2xl border p-6 shadow-sm space-y-4",
          allOk ? "bg-gradient-to-br from-green-50 to-emerald-50 border-green-200"
            : allFailed ? "bg-red-50 border-red-200"
            : "bg-amber-50 border-amber-200",
        ].join(" ")}>
          <div className="flex items-center gap-4">
            <motion.div initial={{ scale: 0 }} animate={{ scale: 1 }}
              transition={{ type: "spring", stiffness: 300, delay: 0.1 }} className="flex-shrink-0">
              {allOk
                ? <CheckCircle2 size={44} className="text-green-600" aria-hidden />
                : allFailed
                ? <AlertCircle size={44} className="text-red-600" aria-hidden />
                : <Files size={44} className="text-amber-600" aria-hidden />}
            </motion.div>
            <div>
              <h2 className={[
                "text-lg font-bold",
                allOk ? "text-green-800" : allFailed ? "text-red-800" : "text-amber-900",
              ].join(" ")}>
                {allOk ? "Lote firmado correctamente" : allFailed ? "No se firmó ningún documento" : "Lote completado con errores"}
              </h2>
              <p className="text-sm mt-0.5">
                {allOk
                  ? <span className="text-green-800">{completed.length} de {total} documentos firmados</span>
                  : <><span className="text-green-800 font-semibold">{completed.length} firmados</span>{" · "}<span className="text-red-700 font-semibold">{failed.length} con error</span></>}
              </p>
            </div>
          </div>

          {failed.length > 0 && (
            <div className="space-y-1.5">
              <p className="text-xs font-semibold text-red-800 uppercase tracking-wide">Errores</p>
              {failed.map((f) => (
                <div key={f.id} className="flex items-start gap-2 px-3 py-2 bg-red-100 rounded-lg">
                  <AlertCircle size={14} className="text-red-600 flex-shrink-0 mt-0.5" aria-hidden />
                  <div className="min-w-0">
                    <p className="text-xs font-medium text-red-900 truncate">{f.nombre}</p>
                    {f.errorMsg && <p className="text-xs text-red-700 mt-0.5">{f.errorMsg}</p>}
                  </div>
                </div>
              ))}
            </div>
          )}

          {normalizedFolder && (
            <div className="bg-white/80 rounded-xl border border-green-200 px-3.5 py-2.5">
              <p className="text-xs font-medium text-slate-600 mb-0.5">Archivos guardados en</p>
              <p className="text-xs font-mono text-slate-800 break-all">{normalizedFolder}</p>
            </div>
          )}

          <div className="flex gap-2 flex-wrap">
            {outputFolder && (
              <button type="button" onClick={abrirCarpeta}
                className="flex items-center gap-2 px-4 py-2.5 rounded-xl bg-green-700 hover:bg-green-800 text-white text-sm font-semibold transition-all shadow-sm cursor-pointer">
                <FolderOpen size={14} aria-hidden /> Mostrar en carpeta
              </button>
            )}
            <button type="button" onClick={onSignAnother}
              className="flex items-center gap-2 px-5 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold transition-all shadow-md ml-auto cursor-pointer">
              Firmar otro lote <ArrowRight size={14} aria-hidden />
            </button>
          </div>
        </div>

        <button type="button" onClick={onBack}
          className="flex items-center gap-2 text-sm text-slate-600 hover:text-slate-900 transition-colors cursor-pointer">
          <ArrowLeft size={14} aria-hidden /> Volver a perfiles
        </button>
      </motion.div>
    );
  }

  // ── Resultado individual ───────────────────────────────────────────────────
  const { response } = result;
  const displayRuta = normalizeDisplayPath(response.rutaFirmado);

  async function abrirEnLector() {
    setOpenError(null);
    const r = await openWithDefaultApp(response.rutaFirmado);
    if (!r.ok) setOpenError(errorMessage(r.errorType!));
  }

  async function compartir() {
    const r = await sharePdf(response.rutaFirmado);
    if (!r.ok) toast(shareErrorMessage(r.errorType), "error");
  }

  async function mostrarEnCarpeta() {
    const r = await revealInFolder(response.rutaFirmado);
    if (!r.ok) toast("No se pudo abrir la carpeta.", "error");
  }

  async function verificarAhora() {
    setVerifying(true);
    setVerifyError(null);
    try {
      const res = await api.verificar(response.rutaFirmado);
      setVerifyData(res);
    } catch (e) {
      setVerifyError(e instanceof Error ? e.message : "No se pudo verificar el documento.");
    } finally {
      setVerifying(false);
    }
  }

  return (
    <motion.div initial={{ opacity: 0, scale: 0.97 }} animate={{ opacity: 1, scale: 1 }}
      className="space-y-4">

      {showViewer && (
        <PdfViewerModal ruta={response.rutaFirmado} onClose={() => setShowViewer(false)} />
      )}

      <div className="bg-gradient-to-br from-green-50 to-emerald-50 border border-green-200 rounded-2xl p-6 shadow-sm">
        <div className="flex items-start gap-4 mb-4">
          <motion.div initial={{ scale: 0 }} animate={{ scale: 1 }}
            transition={{ type: "spring", stiffness: 300, delay: 0.1 }} className="flex-shrink-0">
            <CheckCircle2 size={44} className="text-green-600" aria-hidden />
          </motion.div>
          <div className="min-w-0">
            <h2 className="text-lg font-bold text-green-900">¡Documento firmado correctamente!</h2>
            <p className="text-sm text-green-800 mt-0.5">
              Firmado por <strong className="font-semibold">{response.firmante}</strong>
            </p>
            {response.cedula && (
              <div className="text-xs text-green-800 mt-0.5">
                <CedulaMask
                  cedula={response.cedula}
                  buttonClassName="text-green-800 hover:text-green-950 hover:bg-green-100/80"
                />
              </div>
            )}
          </div>
        </div>

        {response.verificacion && (
          <div className="mb-4 rounded-xl border border-green-200 bg-white/80 px-4 py-3 flex items-center gap-3">
            <QrCode size={18} className="text-green-700 flex-shrink-0" aria-hidden />
            <div className="flex-1 min-w-0">
              <p className="text-xs font-semibold text-slate-800">
                {response.verificacion.estado === "registrado"
                  ? "QR verificable publicado"
                  : "QR verificable pendiente de publicar"}
              </p>
              <p className="text-xs text-slate-600 truncate">
                {response.verificacion.estado === "registrado"
                  ? response.verificacion.url
                  : "Sin conexión al firmar: Penké lo publicará automáticamente en cuanto haya internet."}
              </p>
            </div>
            <button
              type="button"
              onClick={() => { copyPath(response.verificacion!.url); toast("Enlace copiado", "success"); }}
              className="text-xs font-semibold text-green-800 hover:text-green-950 px-2 py-1 rounded hover:bg-green-100/70 flex-shrink-0 transition-colors cursor-pointer">
              Copiar enlace
            </button>
          </div>
        )}

        <div role="button" tabIndex={0}
          onClick={() => setShowViewer(true)}
          onKeyDown={(e) => (e.key === "Enter" || e.key === " ") && (e.preventDefault(), setShowViewer(true))}
          className="w-full group mb-4 rounded-xl border-2 border-green-200 hover:border-green-500 bg-white/80 hover:bg-white transition-all overflow-hidden flex items-center gap-4 px-4 py-3 cursor-pointer">
          <div className="flex-shrink-0 rounded-lg overflow-hidden border border-green-100 shadow-sm pointer-events-none">
            <PdfThumbnail ruta={response.rutaFirmado} />
          </div>
          <div className="text-left flex-1 min-w-0">
            <p className="text-sm font-semibold text-slate-800 group-hover:text-green-800 transition-colors">
              Ver en Penké el documento firmado
            </p>
            <p className="text-xs text-slate-600 line-clamp-2 break-all mt-0.5 font-mono" title={displayRuta}>
              {response.rutaFirmado.split(/[\\/]/).pop()}
            </p>
            <p className="text-xs font-medium text-green-700 mt-1">Haz clic para abrir el visor integrado</p>
          </div>
          <ArrowRight size={16} className="text-slate-400 group-hover:text-green-700 flex-shrink-0 transition-colors" aria-hidden />
        </div>

        <div className="bg-white/80 rounded-xl border border-green-200 px-3.5 py-2.5 mb-4">
          <div className="flex items-center justify-between gap-2 mb-0.5">
            <p className="text-xs font-medium text-slate-600">Guardado en</p>
            <button
              type="button"
              onClick={() => { copyPath(displayRuta); toast("Ruta copiada", "success"); }}
              className="text-xs font-medium text-blue-700 hover:text-blue-900 px-2 py-0.5 rounded hover:bg-blue-50 transition-colors cursor-pointer"
            >
              Copiar ruta
            </button>
          </div>
          <p className="text-xs font-mono text-slate-800 break-all">{displayRuta}</p>
        </div>

        {/* Resultado de "Verificar ahora" inline (D19) */}
        {verifyError && (
          <div role="alert" className="mb-4 rounded-xl border border-red-200 bg-red-50 px-4 py-3 flex items-start gap-2.5 text-sm text-red-800">
            <AlertTriangle size={16} className="text-red-600 flex-shrink-0 mt-0.5" aria-hidden />
            <span>{verifyError}</span>
          </div>
        )}

        {verifyData && (() => {
          const revocacionSinComprobar = verifyData.firmas.some(
            (f) => f.certificadoEstado === "REVOCACION_DESCONOCIDA" || (f.aviso ?? "").toLowerCase().includes("revoc"),
          );
          const plenamenteValido = verifyData.docValido && !revocacionSinComprobar;
          return (
            <div role="status" className={[
              "mb-4 rounded-xl border px-4 py-3 space-y-1.5",
              plenamenteValido ? "bg-white border-green-300" : "bg-amber-50 border-amber-300",
            ].join(" ")}>
              <div className="flex items-center justify-between gap-2 flex-wrap">
                <p className={`text-sm font-bold flex items-center gap-2 ${plenamenteValido ? "text-green-800" : "text-amber-900"}`}>
                  {plenamenteValido ? <ShieldCheck size={16} aria-hidden /> : <AlertTriangle size={16} aria-hidden />}
                  {!verifyData.docValido
                    ? "Se detectaron observaciones al verificar"
                    : revocacionSinComprobar
                    ? "Firma íntegra (revocación no comprobada en línea)"
                    : verifyData.firmas.length === 1
                    ? "Verificación confirmada: firma válida"
                    : `Verificación confirmada: ${verifyData.firmas.length} firmas válidas`}
                </p>
                <button
                  type="button"
                  onClick={() => navigate("/verificar", { state: { doc: response.rutaFirmado, autoVerify: true } })}
                  className="text-xs font-semibold text-blue-700 hover:text-blue-900 underline underline-offset-2 cursor-pointer"
                >
                  Ver detalle técnico completo
                </button>
              </div>
              <p className="text-xs text-slate-700">
                {!verifyData.docValido
                  ? "Abre el detalle técnico para revisar el estado de cada firma."
                  : revocacionSinComprobar
                  ? "El PDF no fue alterado tras firmarse, pero la entidad emisora no respondió a la consulta OCSP/CRL."
                  : "Integridad criptográfica intacta, entidad acreditada y documento sin modificaciones posteriores."}
              </p>
            </div>
          );
        })()}

        <div className="flex gap-2 flex-wrap items-center">
          <button type="button" onClick={() => setShowViewer(true)}
            className="flex items-center gap-2 px-4 py-2.5 rounded-xl bg-green-700 hover:bg-green-800 text-white text-sm font-semibold transition-all shadow-sm cursor-pointer">
            <Eye size={14} aria-hidden /> Ver en Penké
          </button>
          <button
            type="button"
            onClick={verificarAhora}
            disabled={verifying}
            className="flex items-center gap-2 px-3.5 py-2 rounded-xl border border-green-300 bg-white/80 text-green-800 text-sm font-semibold hover:bg-white transition-all disabled:opacity-50 cursor-pointer"
          >
            {verifying ? <Loader2 size={14} className="animate-spin" aria-hidden /> : <ShieldCheck size={14} aria-hidden />}
            {verifying ? "Verificando…" : verifyData ? "Volver a verificar" : "Verificar ahora"}
          </button>
          <button type="button" onClick={compartir} title="Envíalo por WhatsApp, correo, Teams…"
            className="flex items-center gap-2 px-3.5 py-2 rounded-xl border border-green-300 bg-white/60 text-green-800 text-sm font-medium hover:bg-white transition-all cursor-pointer">
            <Share2 size={14} aria-hidden /> Compartir
          </button>
          <button type="button" onClick={abrirEnLector}
            className="flex items-center gap-2 px-3.5 py-2 rounded-xl border border-green-300 bg-white/60 text-green-800 text-sm font-medium hover:bg-white transition-all cursor-pointer">
            <ExternalLink size={14} aria-hidden /> Abrir en lector PDF
          </button>
          <button type="button" onClick={mostrarEnCarpeta}
            className="flex items-center gap-2 px-3.5 py-2 rounded-xl border border-green-300 bg-white/60 text-green-800 text-sm font-medium hover:bg-white transition-all cursor-pointer">
            <FolderOpen size={14} aria-hidden /> Mostrar en carpeta
          </button>
          <button type="button" onClick={onSignAnother}
            className="flex items-center gap-2 px-5 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold transition-all shadow-md ml-auto cursor-pointer">
            Firmar otro <ArrowRight size={14} aria-hidden />
          </button>
        </div>

        {openError && (
          <div role="alert" className="bg-amber-50 border border-amber-200 rounded-xl px-4 py-3 space-y-2 mt-3">
            <p className="text-sm text-amber-900">{openError}</p>
            <div className="flex gap-2 flex-wrap">
              <button type="button" onClick={() => { setShowViewer(true); setOpenError(null); }}
                className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-amber-700 hover:bg-amber-800 text-white text-xs font-semibold transition-colors cursor-pointer">
                Ver en Penké
              </button>
              <button type="button" onClick={() => { mostrarEnCarpeta(); setOpenError(null); }}
                className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-amber-300 text-amber-800 text-xs font-medium hover:bg-amber-100 transition-colors cursor-pointer">
                Mostrar en carpeta
              </button>
              <button type="button" onClick={() => { copyPath(displayRuta); toast("Ruta copiada", "success"); setOpenError(null); }}
                className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-amber-300 text-amber-800 text-xs font-medium hover:bg-amber-100 transition-colors cursor-pointer">
                Copiar ruta
              </button>
            </div>
          </div>
        )}
      </div>

      <button type="button" onClick={onBack}
        className="flex items-center gap-2 text-sm text-slate-600 hover:text-slate-900 transition-colors cursor-pointer">
        <ArrowLeft size={14} aria-hidden /> Volver a perfiles
      </button>
    </motion.div>
  );
}
