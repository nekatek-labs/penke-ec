import { useState } from "react";
import { useNavigate } from "react-router-dom";
import { FileText, FolderOpen, Clock, ArrowRight, Settings2, AlertTriangle, Eye, ExternalLink, Share2 } from "lucide-react";
import { DropZone }             from "../components/DropZone";
import { PdfViewerModal }       from "../components/PdfViewerModal";
import { openWithDefaultApp, revealInFolder, errorMessage, sharePdf, shareErrorMessage } from "../lib/fileActions";
import { toast }                from "../components/Toast";
import { usePresets, type Preset } from "../hooks/usePresets";
import { useHistory }           from "../hooks/useHistory";
import { certStatus }           from "../lib/certUtils";

/**
 * Inicio: una sola tarea principal (firmar un PDF) y el acceso a lo último
 * firmado. Los perfiles se administran en "Firmar PDF".
 */
export function HomePage() {
  const navigate = useNavigate();
  const { presets } = usePresets();
  const { entries } = useHistory();

  const lastUsedId = localStorage.getItem("firmaec.lastProfile");
  const defaultProfile = presets.find((p) => p.id === lastUsedId) ?? presets[0] ?? null;

  const [selectedProfile, setSelectedProfile] = useState<Preset | null>(defaultProfile);
  const [quickDoc, setQuickDoc] = useState("");
  const [viewingRuta, setViewingRuta] = useState<string | null>(null);

  function selectProfile(p: Preset) {
    setSelectedProfile(p);
    localStorage.setItem("firmaec.lastProfile", p.id);
  }

  function startSign() {
    if (!selectedProfile) return;
    localStorage.setItem("firmaec.lastProfile", selectedProfile.id);
    navigate("/firmar", { state: { profileId: selectedProfile.id, doc: quickDoc } });
  }

  const outputFolder = selectedProfile?.carpetaBaseUsuario
    ? `${selectedProfile.carpetaBaseUsuario}\\Penké Firmas`
    : "Documentos\\Penké Firmas";
  const status = selectedProfile ? certStatus(selectedProfile.certValidoHasta) : null;
  const vencido = status?.variant === "expired";

  return (
    <div className="max-w-3xl mx-auto space-y-8">
      {viewingRuta && <PdfViewerModal ruta={viewingRuta} onClose={() => setViewingRuta(null)} />}

      <header>
        <h1 className="text-2xl font-bold text-slate-800">Inicio</h1>
        <p className="text-sm text-slate-600 mt-1">Firma un PDF con tu certificado en pocos pasos.</p>
      </header>

      <section aria-labelledby="firmar-titulo" className="bg-white rounded-2xl border border-slate-200 shadow-sm p-6 space-y-5">
        <div className="flex items-start justify-between gap-4">
          <h2 id="firmar-titulo" className="text-base font-semibold text-slate-800">Firmar un PDF</h2>
          <button
            onClick={() => navigate("/firmar")}
            className="inline-flex items-center gap-1.5 -mr-2 -mt-1 px-2 py-1.5 rounded-lg text-sm font-medium text-blue-700 hover:bg-blue-50"
          >
            <Settings2 size={15} aria-hidden /> Administrar perfiles
          </button>
        </div>

        {presets.length > 1 && (
          <fieldset>
            <legend className="text-sm font-medium text-slate-700 mb-2">¿Con qué perfil firmas?</legend>
            <div className="flex flex-wrap gap-2" role="radiogroup">
              {presets.map((p) => {
                const s = certStatus(p.certValidoHasta);
                const activo = selectedProfile?.id === p.id;
                return (
                  <button
                    key={p.id}
                    role="radio"
                    aria-checked={activo}
                    onClick={() => selectProfile(p)}
                    className={[
                      "flex items-center gap-2 px-3.5 py-2 rounded-xl border text-sm font-medium transition-colors cursor-pointer",
                      activo ? "border-blue-600 bg-blue-50 text-blue-800 ring-1 ring-blue-600" : "border-slate-300 text-slate-700 hover:border-blue-400",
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
                ? <>El certificado de <strong>{selectedProfile?.nombre}</strong> está vencido. Solicita uno nuevo a tu entidad certificadora para seguir firmando.</>
                : <>El certificado de <strong>{selectedProfile?.nombre}</strong> {status.text.toLowerCase()} ({selectedProfile?.certValidoHasta}). Renuévalo con tu entidad certificadora para no quedarte sin poder firmar.</>}
            </p>
          </div>
        )}

        <DropZone
          label="Arrastra aquí el PDF o haz clic para buscarlo"
          accept={["pdf"]}
          value={quickDoc}
          onChange={setQuickDoc}
        />

        {selectedProfile && (
          <p className="flex items-center gap-1.5 text-xs text-slate-600">
            <FolderOpen size={14} className="flex-shrink-0" aria-hidden />
            Se guardará en <span className="font-mono truncate" title={outputFolder}>{outputFolder}</span>
          </p>
        )}

        <button
          onClick={startSign}
          disabled={!selectedProfile || vencido}
          className="w-full h-12 flex items-center justify-center gap-2 rounded-xl bg-blue-600 hover:bg-blue-700 disabled:opacity-50 disabled:cursor-not-allowed text-white font-semibold text-sm transition-colors shadow-sm cursor-pointer"
        >
          {quickDoc ? "Continuar a firmar" : "Elegir PDF y firmar"} <ArrowRight size={16} aria-hidden />
        </button>
      </section>

      {entries.length > 0 && (
        <section aria-labelledby="recientes-titulo" className="space-y-3">
          <div className="flex items-center justify-between">
            <h2 id="recientes-titulo" className="text-sm font-semibold text-slate-700 flex items-center gap-2">
              <Clock size={15} aria-hidden /> Firmados recientemente
            </h2>
            {entries.length > 5 && (
              <button onClick={() => navigate("/historial")}
                className="text-sm font-medium text-blue-700 hover:text-blue-900 px-2 py-1 rounded-lg hover:bg-blue-50">
                Ver los {entries.length}
              </button>
            )}
          </div>
          <ul className="bg-white rounded-2xl border border-slate-200 overflow-hidden divide-y divide-slate-100">
            {entries.slice(0, 5).map((e) => (
              <li key={e.ruta} className="flex items-center gap-3 px-4 py-3">
                <FileText size={18} className="text-slate-500 flex-shrink-0" aria-hidden />
                <div className="flex-1 min-w-0">
                  <p className="text-sm font-medium text-slate-800 truncate" title={e.nombre}>{e.nombre}</p>
                  <p className="text-xs text-slate-600 tabular-nums">{e.fecha} · {e.firmante}</p>
                </div>
                <div className="flex items-center gap-1 flex-shrink-0">
                  <button
                    onClick={() => setViewingRuta(e.ruta)}
                    className="inline-flex items-center gap-1.5 h-9 px-3 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-blue-50 rounded-lg"
                  >
                    <Eye size={14} aria-hidden /> Ver
                  </button>
                  <button
                    onClick={async () => {
                      const r = await openWithDefaultApp(e.ruta);
                      if (!r.ok) toast(errorMessage(r.errorType!), "error");
                    }}
                    className="inline-flex items-center gap-1.5 h-9 px-3 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-blue-50 rounded-lg"
                  >
                    <ExternalLink size={14} aria-hidden /> Abrir
                  </button>
                  <button
                    onClick={async () => {
                      const r = await sharePdf(e.ruta);
                      if (!r.ok) toast(shareErrorMessage(r.errorType), "error");
                    }}
                    aria-label={`Compartir ${e.nombre}`}
                    title="Compartir por WhatsApp, correo…"
                    className="w-9 h-9 flex items-center justify-center text-slate-600 hover:text-blue-700 hover:bg-blue-50 rounded-lg"
                  >
                    <Share2 size={15} aria-hidden />
                  </button>
                  <button
                    onClick={async () => {
                      const r = await revealInFolder(e.ruta);
                      if (!r.ok) toast("No se pudo abrir la carpeta.", "error");
                    }}
                    aria-label={`Mostrar ${e.nombre} en su carpeta`}
                    title="Mostrar en la carpeta"
                    className="w-9 h-9 flex items-center justify-center text-slate-600 hover:text-blue-700 hover:bg-blue-50 rounded-lg"
                  >
                    <FolderOpen size={15} aria-hidden />
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  );
}
