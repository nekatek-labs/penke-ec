import { useMemo, useState } from "react";
import { useNavigate } from "react-router-dom";
import { Search, FileText, Eye, ExternalLink, FolderOpen, ShieldCheck, Trash2, History, Share2 } from "lucide-react";
import { PdfViewerModal } from "../components/PdfViewerModal";
import { Dialog } from "../components/ui";
import { toast } from "../components/Toast";
import { useHistory } from "../hooks/useHistory";
import { normalizeDisplayPath } from "../lib/paths";
import { openWithDefaultApp, revealInFolder, errorMessage, sharePdf, shareErrorMessage } from "../lib/fileActions";

/** Sin tildes y en minúsculas, para buscar "pena" y encontrar "PEÑA". */
function normalizar(texto: string) {
  return texto.normalize("NFD").replace(/\p{Diacritic}/gu, "").toLowerCase();
}

/** Todos los documentos firmados en este equipo, con búsqueda por nombre o firmante. */
export function HistorialPage() {
  const navigate = useNavigate();
  const { entries, clearHistory } = useHistory();
  const [busqueda, setBusqueda] = useState("");
  const [viendo, setViendo] = useState<string | null>(null);
  const [confirmarBorrado, setConfirmarBorrado] = useState(false);

  const filtradas = useMemo(() => {
    const q = normalizar(busqueda.trim());
    if (!q) return entries;
    return entries.filter((e) => normalizar(`${e.nombre} ${e.firmante} ${e.ruta}`).includes(q));
  }, [entries, busqueda]);

  return (
    <div className="max-w-3xl mx-auto space-y-6">
      {viendo && <PdfViewerModal ruta={viendo} onClose={() => setViendo(null)} />}

      <header className="flex items-start justify-between gap-4 flex-wrap">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">Historial</h1>
          <p className="text-sm text-slate-600 mt-1">
            Registro de documentos firmados en este equipo. Quitar registros de esta lista no elimina ningún archivo PDF.
          </p>
        </div>
        {entries.length > 0 && (
          <button
            type="button"
            onClick={() => setConfirmarBorrado(true)}
            className="inline-flex items-center gap-1.5 h-9 px-3 rounded-lg border border-slate-200 bg-white text-xs font-medium text-slate-700 hover:text-red-700 hover:border-red-200 hover:bg-red-50 flex-shrink-0 transition-colors cursor-pointer"
          >
            <Trash2 size={14} aria-hidden /> Quitar registros del historial
          </button>
        )}
      </header>

      {entries.length === 0 ? (
        <div className="bg-white rounded-2xl border border-slate-200 px-6 py-14 text-center">
          <History size={32} className="mx-auto text-slate-400" aria-hidden />
          <p className="mt-3 text-base font-semibold text-slate-800">Todavía no has firmado documentos</p>
          <p className="mt-1 text-sm text-slate-600">Cuando firmes un PDF aparecerá aquí para abrirlo, compartirlo o verificarlo después.</p>
          <button
            type="button"
            onClick={() => navigate("/firmar")}
            className="mt-5 inline-flex items-center gap-2 h-10 px-5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold cursor-pointer"
          >
            Firmar un PDF
          </button>
        </div>
      ) : (
        <>
          <div className="relative">
            <Search size={16} className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-500 pointer-events-none" aria-hidden />
            <input
              type="search"
              value={busqueda}
              onChange={(e) => setBusqueda(e.target.value)}
              placeholder="Buscar por nombre del documento o firmante"
              aria-label="Buscar en el historial"
              className="w-full h-11 pl-10 pr-4 rounded-xl border border-slate-300 bg-white text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500"
            />
          </div>

          <p className="text-xs font-medium text-slate-600" aria-live="polite">
            {busqueda.trim()
              ? `${filtradas.length} de ${entries.length} documentos`
              : `${entries.length} documento${entries.length === 1 ? "" : "s"}`}
          </p>

          {filtradas.length === 0 ? (
            <p className="text-sm text-slate-600 text-center py-8">
              Ningún documento coincide con “{busqueda.trim()}”.
            </p>
          ) : (
            <ul className="bg-white rounded-2xl border border-slate-200 divide-y divide-slate-100 overflow-hidden">
              {filtradas.map((e) => {
                const displayRuta = normalizeDisplayPath(e.ruta);
                return (
                  <li key={e.ruta} className="px-4 py-3.5 space-y-2.5">
                    <div className="flex items-start gap-3">
                      <FileText size={18} className="text-slate-500 flex-shrink-0 mt-0.5" aria-hidden />
                      <div className="flex-1 min-w-0">
                        <p className="text-sm font-semibold text-slate-800 break-words" title={displayRuta}>{e.nombre}</p>
                        <p className="text-xs text-slate-600 tabular-nums mt-0.5">{e.fecha} · {e.firmante}</p>
                      </div>
                    </div>
                    <div className="flex items-center gap-1.5 flex-wrap pl-7">
                      <button
                        type="button"
                        onClick={() => setViendo(e.ruta)}
                        className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-semibold text-blue-700 bg-blue-50 hover:bg-blue-100 rounded-lg transition-colors cursor-pointer"
                      >
                        <Eye size={13} aria-hidden /> Ver en Penké
                      </button>
                      <button
                        type="button"
                        onClick={async () => { const r = await openWithDefaultApp(e.ruta); if (!r.ok) toast(errorMessage(r.errorType!), "error"); }}
                        className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg transition-colors cursor-pointer"
                      >
                        <ExternalLink size={13} aria-hidden /> Abrir en lector PDF
                      </button>
                      <button
                        type="button"
                        onClick={() => navigate("/verificar", { state: { doc: e.ruta, autoVerify: true } })}
                        className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg transition-colors cursor-pointer"
                      >
                        <ShieldCheck size={13} aria-hidden /> Verificar
                      </button>
                      <button
                        type="button"
                        onClick={async () => { const r = await sharePdf(e.ruta); if (!r.ok) toast(shareErrorMessage(r.errorType), "error"); }}
                        className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg transition-colors cursor-pointer"
                      >
                        <Share2 size={13} aria-hidden /> Compartir
                      </button>
                      <button
                        type="button"
                        onClick={async () => { const r = await revealInFolder(e.ruta); if (!r.ok) toast("No se pudo abrir la carpeta.", "error"); }}
                        className="inline-flex items-center gap-1.5 h-8 px-2.5 text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-slate-100 rounded-lg transition-colors cursor-pointer"
                      >
                        <FolderOpen size={13} aria-hidden /> Mostrar en carpeta
                      </button>
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
        </>
      )}

      <Dialog open={confirmarBorrado} onClose={() => setConfirmarBorrado(false)} title="¿Quitar registros del historial?">
        <p className="text-sm text-slate-700 leading-relaxed">
          Se quitará el registro de {entries.length} documento{entries.length === 1 ? "" : "s"} de esta vista.{" "}
          <strong>Los archivos PDF firmados permanecerán intactos en su carpeta.</strong>
        </p>
        <div className="flex justify-end gap-2 mt-5">
          <button
            type="button"
            onClick={() => setConfirmarBorrado(false)}
            className="h-10 px-4 rounded-xl border border-slate-300 text-sm font-medium text-slate-700 hover:bg-slate-50 cursor-pointer"
          >
            Cancelar
          </button>
          <button
            type="button"
            onClick={() => { clearHistory(); setConfirmarBorrado(false); toast("Registros quitados del historial", "success"); }}
            className="h-10 px-4 rounded-xl bg-red-600 hover:bg-red-700 text-sm font-semibold text-white cursor-pointer"
          >
            Quitar registros
          </button>
        </div>
      </Dialog>
    </div>
  );
}
