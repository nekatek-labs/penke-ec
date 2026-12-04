import { useEffect, useState } from "react";
import { useNavigate } from "react-router-dom";
import { invoke } from "@tauri-apps/api/core";
import {
  FileText, FolderOpen, Clock, ArrowRight, UserCheck, AlertTriangle,
  Eye, ExternalLink, Share2, ShieldCheck,
} from "lucide-react";
import { DropZone }             from "../components/DropZone";
import { PdfViewerModal }       from "../components/PdfViewerModal";
import { openWithDefaultApp, revealInFolder, errorMessage, sharePdf, shareErrorMessage } from "../lib/fileActions";
import { toast }                from "../components/Toast";
import { usePresets, type Preset } from "../hooks/usePresets";
import { useHistory }           from "../hooks/useHistory";
import { certStatus }           from "../lib/certUtils";
import { normalizeDisplayPath, resolveOutputFolderInfo } from "../lib/paths";

/**
 * Inicio: panel de trabajo con una sola llamada primaria congruente (elegir o soltar
 * un PDF para pasar de inmediato a firmarlo con el perfil activo), una acción
 * secundaria clara para verificar PDF recibidos y los documentos recientes.
 */
export function HomePage() {
  const navigate = useNavigate();
  const { presets } = usePresets();
  const { entries } = useHistory();
  const [defaultDocs, setDefaultDocs] = useState("");

  useEffect(() => {
    invoke<string>("carpeta_penke_defecto")
      .then((d) => { if (d) setDefaultDocs(d); })
      .catch(() => {});
  }, []);

  const lastUsedId = localStorage.getItem("firmaec.lastProfile");
  const defaultProfile = presets.find((p) => p.id === lastUsedId) ?? presets[0] ?? null;

  const [selectedProfile, setSelectedProfile] = useState<Preset | null>(defaultProfile);
  const [viewingRuta, setViewingRuta] = useState<string | null>(null);

  useEffect(() => {
    if (!selectedProfile && defaultProfile) setSelectedProfile(defaultProfile);
  }, [defaultProfile, selectedProfile]);

  function selectProfile(p: Preset) {
    setSelectedProfile(p);
    localStorage.setItem("firmaec.lastProfile", p.id);
  }

  function handlePickPdf(pdfPath: string) {
    if (!pdfPath) return;
    if (selectedProfile && certStatus(selectedProfile.certValidoHasta).variant !== "expired") {
      localStorage.setItem("firmaec.lastProfile", selectedProfile.id);
      navigate("/firmar", { state: { profileId: selectedProfile.id, doc: pdfPath } });
    } else {
      navigate("/firmar", { state: { doc: pdfPath } });
    }
  }

  const folderInfo = resolveOutputFolderInfo(selectedProfile?.carpetaBaseUsuario, defaultDocs);
  const outputFolder = folderInfo.displayPath;
  const status = selectedProfile ? certStatus(selectedProfile.certValidoHasta) : null;
  const vencido = status?.variant === "expired";

  return (
    <div className="max-w-3xl mx-auto space-y-6">
      {viewingRuta && <PdfViewerModal ruta={viewingRuta} onClose={() => setViewingRuta(null)} />}

      <header>
        <h1 className="text-2xl font-bold text-slate-800">Inicio</h1>
        <p className="text-sm text-slate-600 mt-1">
          Elige o arrastra un PDF para firmarlo con tu perfil activo, o comprueba un documento firmado que hayas recibido.
        </p>
      </header>

      {/* Tarea principal unificada (D04) */}
      <section aria-labelledby="firmar-titulo" className="bg-white rounded-2xl border border-slate-200 shadow-sm p-6 space-y-5">
        <div className="flex items-start justify-between gap-4 flex-wrap">
          <div>
            <h2 id="firmar-titulo" className="text-base font-bold text-slate-800">Firmar un documento PDF</h2>
            {presets.length === 1 && selectedProfile && (
              <p className="text-sm text-slate-600 mt-0.5">
                Perfil activo: <strong className="font-semibold text-slate-800">{selectedProfile.nombre}</strong>
              </p>
            )}
          </div>
          <button
            type="button"
            onClick={() => navigate("/perfiles")}
            className="inline-flex items-center gap-1.5 -mr-2 -mt-1 px-2.5 py-1.5 rounded-lg text-sm font-medium text-blue-700 hover:bg-blue-50 cursor-pointer"
          >
            <UserCheck size={15} aria-hidden /> Perfiles de firma
          </button>
        </div>

        {presets.length > 1 && (
          <fieldset>
            <legend className="text-sm font-medium text-slate-700 mb-2">Perfil con el que vas a firmar</legend>
            <div className="flex flex-wrap gap-2" role="radiogroup">
              {presets.map((p) => {
                const s = certStatus(p.certValidoHasta);
                const activo = selectedProfile?.id === p.id;
                return (
                  <button
                    key={p.id}
                    type="button"
                    role="radio"
                    aria-checked={activo}
                    onClick={() => selectProfile(p)}
                    className={[
                      "flex items-center gap-2 px-3.5 py-2 rounded-xl border text-sm font-medium transition-colors cursor-pointer",
                      activo
                        ? "border-blue-600 bg-blue-50 text-blue-800 ring-1 ring-blue-600"
                        : "border-slate-300 text-slate-700 hover:border-blue-400",
                    ].join(" ")}
                  >
                    {p.nombre}
                    {s.variant !== "valid" && (
                      <span className={`text-xs font-normal ${s.variant === "expired" ? "text-red-700" : "text-amber-800"}`}>
                        · {s.variant === "expired" ? "vencido" : `vence en ${s.label}`}
                      </span>
                    )}
                  </button>
                );
              })}
            </div>
          </fieldset>
        )}

        {status && status.variant !== "valid" && status.variant !== "unknown" && (
          <div role="status" className={[
            "flex items-start gap-2.5 px-4 py-3 rounded-xl text-sm",
            vencido ? "bg-red-50 text-red-800 border border-red-200" : "bg-amber-50 text-amber-900 border border-amber-200",
          ].join(" ")}>
            <AlertTriangle size={16} className="flex-shrink-0 mt-0.5" aria-hidden />
            <p>
              {vencido
                ? <>El certificado de <strong>{selectedProfile?.nombre}</strong> está vencido. Configura un certificado vigente en Perfiles de firma para continuar.</>
                : <>El certificado de <strong>{selectedProfile?.nombre}</strong> {status.text.toLowerCase()} ({selectedProfile?.certValidoHasta}). Renuévalo con tu entidad certificadora para no quedarte sin poder firmar.</>}
            </p>
          </div>
        )}

        {!vencido ? (
          <DropZone
            label="Haz clic para elegir el PDF o arrástralo aquí para empezar a firmar"
            accept={["pdf"]}
            value=""
            onChange={handlePickPdf}
          />
        ) : (
          <button
            type="button"
            onClick={() => navigate("/perfiles", { state: { action: "new" } })}
            className="w-full h-11 flex items-center justify-center gap-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-semibold text-sm transition-colors cursor-pointer"
          >
            Configurar nuevo certificado <ArrowRight size={15} aria-hidden />
          </button>
        )}

        {selectedProfile && !vencido && (
          <div className="flex items-center justify-between gap-3 flex-wrap text-xs text-slate-600">
            <p className="flex items-center gap-1.5 min-w-0">
              <FolderOpen size={14} className="flex-shrink-0" aria-hidden />
              <span>Destino: <span className="font-mono text-slate-800" title={outputFolder}>{outputFolder}</span></span>
            </p>
            <button
              type="button"
              onClick={() => navigate("/firmar", { state: { profileId: selectedProfile.id } })}
              className="font-semibold text-blue-700 hover:text-blue-900 hover:underline cursor-pointer"
            >
              Firmar varios PDF en lote →
            </button>
          </div>
        )}
      </section>

      {/* Acción secundaria reservada para Verificar (Sección 5) */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm px-5 py-4 flex items-center justify-between gap-4 flex-wrap">
        <div className="flex items-center gap-3 min-w-0">
          <div className="w-9 h-9 rounded-xl bg-slate-100 flex items-center justify-center flex-shrink-0">
            <ShieldCheck size={18} className="text-slate-700" aria-hidden />
          </div>
          <div className="min-w-0">
            <p className="text-sm font-semibold text-slate-800">¿Recibiste un PDF firmado?</p>
            <p className="text-xs text-slate-600">Comprueba quién lo firmó, la vigencia del certificado y si fue alterado.</p>
          </div>
        </div>
        <button
          type="button"
          onClick={() => navigate("/verificar")}
          className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl border border-slate-300 bg-white hover:bg-slate-50 text-sm font-semibold text-slate-800 transition-colors cursor-pointer"
        >
          Verificar firmas <ArrowRight size={14} aria-hidden />
        </button>
      </div>

      {entries.length > 0 && (
        <section aria-labelledby="recientes-titulo" className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 id="recientes-titulo" className="text-sm font-bold text-slate-800 flex items-center gap-2">
              <Clock size={15} aria-hidden /> Firmados recientemente
            </h2>
            {entries.length > 5 && (
              <button
                type="button"
                onClick={() => navigate("/historial")}
                className="text-sm font-medium text-blue-700 hover:text-blue-900 px-2 py-1 rounded-lg hover:bg-blue-50 cursor-pointer"
              >
                Ver los {entries.length} en Historial
              </button>
            )}
          </div>
          <ul className="bg-white rounded-2xl border border-slate-200 overflow-hidden divide-y divide-slate-100">
            {entries.slice(0, 5).map((e) => {
              const displayRuta = normalizeDisplayPath(e.ruta);
              return (
                <li key={e.ruta} className="px-4 py-3 space-y-2">
                  <div className="flex items-start gap-3">
                    <FileText size={18} className="text-slate-500 flex-shrink-0 mt-0.5" aria-hidden />
                    <div className="flex-1 min-w-0">
                      <p className="text-sm font-semibold text-slate-800 truncate" title={displayRuta}>{e.nombre}</p>
                      <p className="text-xs text-slate-600 tabular-nums">{e.fecha} · {e.firmante}</p>
                    </div>
                  </div>
                  <div className="flex items-center gap-1.5 flex-wrap pl-7">
                    <button
                      type="button"
                      onClick={() => setViewingRuta(e.ruta)}
                      className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-semibold text-blue-700 bg-blue-50 hover:bg-blue-100 rounded-lg cursor-pointer"
                    >
                      <Eye size={13} aria-hidden /> Ver en Penké
                    </button>
                    <button
                      type="button"
                      onClick={async () => {
                        const r = await openWithDefaultApp(e.ruta);
                        if (!r.ok) toast(errorMessage(r.errorType!), "error");
                      }}
                      className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg cursor-pointer"
                    >
                      <ExternalLink size={13} aria-hidden /> Abrir en lector PDF
                    </button>
                    <button
                      type="button"
                      onClick={() => navigate("/verificar", { state: { doc: e.ruta, autoVerify: true } })}
                      className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg cursor-pointer"
                    >
                      <ShieldCheck size={13} aria-hidden /> Verificar
                    </button>
                    <button
                      type="button"
                      onClick={async () => {
                        const r = await sharePdf(e.ruta);
                        if (!r.ok) toast(shareErrorMessage(r.errorType), "error");
                      }}
                      className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg cursor-pointer"
                    >
                      <Share2 size={13} aria-hidden /> Compartir
                    </button>
                    <button
                      type="button"
                      onClick={async () => {
                        const r = await revealInFolder(e.ruta);
                        if (!r.ok) toast("No se pudo abrir la carpeta.", "error");
                      }}
                      className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg cursor-pointer"
                    >
                      <FolderOpen size={13} aria-hidden /> Mostrar en carpeta
                    </button>
                  </div>
                </li>
              );
            })}
          </ul>
        </section>
      )}
    </div>
  );
}
