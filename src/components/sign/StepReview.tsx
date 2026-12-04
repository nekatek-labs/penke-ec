import { useEffect, useRef, useState } from "react";
import {
  ArrowLeft, CheckCircle2, Circle, AlertCircle, ShieldCheck, Trash2, FolderOpen, RotateCcw,
} from "lucide-react";
import { invoke } from "@tauri-apps/api/core";
import { open as openDialog } from "@tauri-apps/plugin-dialog";
import { Button, PasswordInput } from "../ui";
import { api } from "../../lib/api";
import { traducirErrorFirma } from "../../lib/errors";
import { resolveOutputFolderInfo } from "../../lib/paths";
import type { SignResult, StampPos } from "./SignWizard";
import { claveStoreKey, type Preset } from "../../hooks/usePresets";
import { sessionStore } from "../../hooks/useSessionStore";
import { secureStore } from "../../lib/secureStore";
import { useHistory } from "../../hooks/useHistory";
import { toast } from "../Toast";
import { SignProgress } from "../SignProgress";
import { CedulaMask } from "../CedulaMask";
import { StampPlacementPreview } from "../StampPlacementPreview";
import { PdfViewerModal } from "../PdfViewerModal";
import { AnimatePresence, motion } from "framer-motion";
import type { BatchFile } from "../BatchSignList";
import { BatchSignList } from "../BatchSignList";

interface Props {
  profile: Preset;
  doc: string;
  batchMode: boolean;
  batchFiles: BatchFile[];
  setBatchFiles: React.Dispatch<React.SetStateAction<BatchFile[]>>;
  stamps: StampPos[];
  setStamps: (stamps: StampPos[]) => void;
  folderOverride?: string;
  setFolderOverride: (folder: string | undefined) => void;
  onBack: () => void;
  onDone: (result: SignResult) => void;
}

function Req({ ok, label }: { ok: boolean; label: string }) {
  return (
    <div className="flex items-center gap-2">
      {ok
        ? <CheckCircle2 size={15} className="text-green-600 flex-shrink-0" aria-hidden />
        : <Circle size={15} className="text-amber-600 flex-shrink-0" aria-hidden />}
      <span className={ok ? "text-sm text-slate-700" : "text-sm font-medium text-amber-900"}>{label}</span>
    </div>
  );
}

export function StepReview({
  profile, doc, batchMode, batchFiles, setBatchFiles,
  stamps, setStamps, folderOverride, setFolderOverride, onBack, onDone,
}: Props) {
  const tipoFirma  = profile.tipoFirma ?? "archivo";
  const cert       = profile.cert ?? "";
  const tokenAlias = profile.tokenAlias ?? "";
  const { addEntry } = useHistory();

  const [clave,        setClave]       = useState(() => sessionStore.get("firmaec.clave") ?? "");
  const [savedInVault, setSavedInVault] = useState(false);
  const [signing,      setSigning]     = useState(false);
  const [error,        setError]       = useState("");
  const [defaultDocs,  setDefaultDocs] = useState<string>("");
  const [editingStamp, setEditingStamp] = useState(false);
  const claveRef   = useRef<HTMLInputElement>(null);
  const headingRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => { headingRef.current?.focus(); }, []);

  useEffect(() => { sessionStore.set("firmaec.clave", clave); }, [clave]);

  useEffect(() => {
    invoke<string>("carpeta_penke_defecto")
      .then((d) => { if (d) setDefaultDocs(d); })
      .catch(() => {});
  }, []);

  // Pre-llenar desde Stronghold si la sesión está vacía y el perfil tiene "recordarClave"
  useEffect(() => {
    if (clave || tipoFirma === "token" || !profile.recordarClave) return;
    secureStore.get(claveStoreKey(cert)).then((stored) => {
      if (stored) {
        setClave(stored);
        sessionStore.set("firmaec.clave", stored);
        setSavedInVault(true);
      }
    });
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  async function forgetPassword() {
    await secureStore.remove(claveStoreKey(cert));
    setClave("");
    sessionStore.clear("firmaec.clave");
    setSavedInVault(false);
  }

  async function cambiarDestino() {
    const selected = await openDialog({ directory: true, multiple: false });
    if (selected && typeof selected === "string") {
      setFolderOverride(selected);
    }
  }

  // folderOverride === "" significa "forzar carpeta predeterminada"; undefined usa la del perfil
  const effectiveBaseFolder = folderOverride !== undefined
    ? (folderOverride || undefined)
    : profile.carpetaBaseUsuario;

  const folderInfo = resolveOutputFolderInfo(effectiveBaseFolder, defaultDocs);
  const outputFolder = folderInfo.displayPath;

  // Si en un perfil legado carpetaBaseUsuario apuntaba a Documentos, no mandarlo como personalizada si se restauró
  const requestBaseFolder = folderInfo.isCustom ? effectiveBaseFolder : undefined;

  const outputName = doc
    ? `${doc.split(/[\\/]/).pop()?.replace(/\.pdf$/i, "").replace(/_penke$/i, "")}_penke.pdf`
    : "";

  const hasVisibleStamp = !!profile.estampado && !batchMode;
  const reqDoc    = batchMode ? batchFiles.filter((f) => f.status === "pending").length > 0 : !!doc;
  const reqStamp  = !hasVisibleStamp || stamps.length > 0;
  const reqCert   = !!(cert || tokenAlias);
  const reqClave  = !!clave;
  const canSign   = reqDoc && reqStamp && reqCert && reqClave;

  function buildRequest(rutaDocumento: string) {
    return {
      rutaDocumento,
      rutaCertificado: tipoFirma === "archivo" ? cert : undefined,
      alias: tipoFirma === "token" ? tokenAlias : undefined,
      clave, tipoFirma,
      estampado: profile.estampado || undefined,
      razonFirma: profile.razon,
      localizacion: profile.lugar,
      sellos: stamps.map((s) => ({ pagina: s.pagina, stampLeft: s.left, stampBottom: s.bottom, stampScale: s.scale })),
      carpetaBaseUsuario: requestBaseFolder,
      qrVerificable: profile.qrVerificable ?? false,
    };
  }

  async function firmar() {
    if (!canSign) { claveRef.current?.focus(); return; }
    setSigning(true); setError("");
    try {
      const res = await api.firmar(buildRequest(doc));
      addEntry({
        ruta: res.rutaFirmado,
        nombre: res.rutaFirmado.split(/[\\/]/).pop() ?? res.rutaFirmado,
        firmante: res.firmante,
        fecha: new Date().toLocaleString("es-EC", { dateStyle: "short", timeStyle: "short" }),
      });
      onDone({ kind: "single", response: res });
    } catch (e) {
      const msg = traducirErrorFirma(e);
      setError(msg); toast(msg, "error");
    } finally { setSigning(false); }
  }

  async function firmarLote() {
    if (!reqClave) { claveRef.current?.focus(); return; }
    const pending = batchFiles.filter((f) => f.status === "pending");
    if (pending.length === 0) return;
    setSigning(true); setError("");
    const completedFiles: BatchFile[] = [];
    const failedFiles: BatchFile[] = [];
    for (const file of pending) {
      setBatchFiles((prev) => prev.map((f) => f.id === file.id ? { ...f, status: "signing" } : f));
      try {
        const res = await api.firmar(buildRequest(file.ruta));
        const doneFile: BatchFile = { ...file, status: "done", rutaFirmado: res.rutaFirmado };
        completedFiles.push(doneFile);
        setBatchFiles((prev) => prev.map((f) => f.id === file.id ? doneFile : f));
        addEntry({
          ruta: res.rutaFirmado,
          nombre: res.rutaFirmado.split(/[\\/]/).pop() ?? res.rutaFirmado,
          firmante: res.firmante,
          fecha: new Date().toLocaleString("es-EC", { dateStyle: "short", timeStyle: "short" }),
        });
      } catch (e) {
        const errFile: BatchFile = { ...file, status: "error", errorMsg: traducirErrorFirma(e) };
        failedFiles.push(errFile);
        setBatchFiles((prev) => prev.map((f) => f.id === file.id ? errFile : f));
      }
    }
    setSigning(false);
    const total = pending.length;
    const errCount = failedFiles.length;
    const doneCount = completedFiles.length;
    const msg = errCount > 0
      ? `${doneCount} de ${total} firmados · ${errCount} con error${errCount > 1 ? "es" : ""}`
      : `${doneCount} de ${total} firmados correctamente`;
    toast(msg, errCount > 0 ? "error" : "success");
    onDone({ kind: "batch", completed: completedFiles, failed: failedFiles, outputFolder });
  }

  return (
    <div className="space-y-5">
      {editingStamp && doc && (
        <PdfViewerModal
          ruta={doc}
          onClose={() => setEditingStamp(false)}
          onConfirmPosition={(elegidas) => {
            setStamps(elegidas);
            setEditingStamp(false);
          }}
          initialStamps={stamps}
          estampado={profile.estampado}
          titular={profile.certTitular || profile.nombre}
        />
      )}

      <div>
        <button type="button" onClick={onBack} disabled={signing}
          className="flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900 mb-4 transition-colors disabled:opacity-40 cursor-pointer">
          <ArrowLeft size={15} aria-hidden /> {hasVisibleStamp ? "Posición del sello" : "Documento"}
        </button>
        <h2 ref={headingRef} tabIndex={-1} className="text-lg font-bold text-slate-800">Revisa y firma</h2>
        <p className="text-sm text-slate-600 mt-0.5">
          Verifica la ubicación final de tu sello y el destino antes de firmar el documento.
        </p>
      </div>

      {/* Previsualización real del sello sobre el PDF (D01) */}
      {hasVisibleStamp && stamps.length > 0 && (
        <StampPlacementPreview
          ruta={doc}
          stamps={stamps}
          titular={profile.certTitular || profile.nombre}
          outputFolder={outputFolder}
          onEditPosition={() => setEditingStamp(true)}
          onExpand={() => setEditingStamp(true)}
          editLabel="Cambiar posición"
          disabled={signing}
        />
      )}

      {/* Resumen */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-4">
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-x-6 gap-y-3 text-sm">
          <div>
            <p className="text-xs font-medium text-slate-600 mb-0.5">Firmante</p>
            <p className="font-semibold text-slate-800">{profile.certTitular || profile.nombre}</p>
            {profile.certCedula && (
              <div className="mt-0.5 text-xs text-slate-600">
                <CedulaMask cedula={profile.certCedula} />
              </div>
            )}
          </div>
          {!batchMode && doc && (
            <div className="min-w-0">
              <p className="text-xs font-medium text-slate-600 mb-0.5">Documento original</p>
              <p className="font-medium text-slate-800 truncate" title={doc}>{doc.split(/[\\/]/).pop()}</p>
            </div>
          )}
          <div>
            <p className="text-xs font-medium text-slate-600 mb-0.5">Tipo de firma</p>
            <p className="font-medium text-slate-800">
              {profile.estampado
                ? (profile.qrVerificable ? "Sello Penké con QR verificable" : "Sello Penké")
                : "Firma electrónica invisible"}
            </p>
          </div>
          {!batchMode && outputName && (
            <div className="min-w-0">
              <p className="text-xs font-medium text-slate-600 mb-0.5">Archivo de salida</p>
              <p className="font-medium text-slate-800 truncate" title={outputName}>{outputName}</p>
            </div>
          )}
          <div className="sm:col-span-2 pt-2 border-t border-slate-100">
            <div className="flex items-center justify-between gap-2 flex-wrap mb-1">
              <p className="text-xs font-medium text-slate-600 flex items-center gap-1.5">
                <FolderOpen size={14} aria-hidden /> Carpeta de destino
              </p>
              <div className="flex items-center gap-2">
                {folderInfo.isCustom && (
                  <button
                    type="button"
                    disabled={signing}
                    onClick={() => setFolderOverride("")}
                    className="inline-flex items-center gap-1 text-xs font-medium text-slate-600 hover:text-slate-900 px-2 py-1 rounded-md hover:bg-slate-100 cursor-pointer disabled:opacity-40"
                  >
                    <RotateCcw size={12} aria-hidden /> Usar predeterminada
                  </button>
                )}
                <button
                  type="button"
                  disabled={signing}
                  onClick={cambiarDestino}
                  className="text-xs font-semibold text-blue-700 hover:text-blue-900 px-2 py-1 rounded-md hover:bg-blue-50 cursor-pointer disabled:opacity-40"
                >
                  Cambiar destino
                </button>
              </div>
            </div>
            <p className="font-mono text-xs text-slate-700 break-all">{outputFolder}</p>
          </div>
        </div>

        {/* Lista de lote */}
        {batchMode && <BatchSignList files={batchFiles} onRemove={() => {}} />}

        {/* Lista de comprobación real (D03) */}
        <div className="pt-3 border-t border-slate-100 space-y-1.5">
          <Req ok={reqDoc} label={batchMode ? `${batchFiles.filter((f) => f.status === "pending").length} documentos en cola` : "Documento seleccionado"} />
          {hasVisibleStamp && (
            <Req
              ok={reqStamp}
              label={stamps.length === 1
                ? `Posición del sello lista (página ${stamps[0].pagina})`
                : `${stamps.length} posiciones de sello listas`}
            />
          )}
          <Req ok={reqCert} label="Certificado listo para firmar" />
          <Req
            ok={true}
            label={folderInfo.isCustom ? "Carpeta personalizada configurada" : "Destino predeterminado listo"}
          />
          <Req
            ok={reqClave}
            label={reqClave
              ? (tipoFirma === "token" ? "PIN del token ingresado" : "Contraseña del certificado ingresada")
              : (tipoFirma === "token" ? "Falta ingresar el PIN del token abajo" : "Falta ingresar la contraseña del certificado abajo")}
          />
        </div>
      </div>

      {/* Contraseña */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-2">
        <PasswordInput
          ref={claveRef}
          label={tipoFirma === "token" ? "PIN del token" : "Contraseña del certificado"}
          value={clave}
          onChange={(v) => { setClave(v); setSavedInVault(false); }}
          onEnter={() => (batchMode ? firmarLote() : firmar())}
          disabled={signing}
          hint={tipoFirma === "token"
            ? "El PIN se envía solo al token conectado a este equipo."
            : "La contraseña solo se usa en este equipo para abrir tu certificado."}
        />
        {savedInVault && (
          <p className="flex items-center gap-2 text-xs text-green-800">
            <ShieldCheck size={14} aria-hidden /> Contraseña guardada de forma segura en este equipo.
            <button
              type="button"
              onClick={forgetPassword}
              className="ml-auto inline-flex items-center gap-1 px-2 py-1 rounded-md text-slate-600 hover:text-red-700 hover:bg-red-50 cursor-pointer">
              <Trash2 size={13} aria-hidden /> Olvidar
            </button>
          </p>
        )}
      </div>

      {/* Progreso */}
      <AnimatePresence>
        {signing && (
          <motion.div initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }}>
            <SignProgress
              active={signing}
              done={false}
              fileName={!batchMode ? (doc.split(/[\\/]/).pop()) : undefined}
              outputFolder={outputFolder}
            />
          </motion.div>
        )}
      </AnimatePresence>

      {/* Error */}
      <AnimatePresence>
        {error && !signing && (
          <motion.div initial={{ opacity: 0, y: -8 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }}
            role="alert"
            className="flex items-start gap-3 p-4 rounded-xl bg-red-50 border border-red-200">
            <AlertCircle size={16} className="text-red-600 flex-shrink-0 mt-0.5" aria-hidden />
            <p className="text-sm text-red-800">{error}</p>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Acción principal */}
      <div className="flex justify-between items-center">
        <Button variant="secondary" onClick={onBack} disabled={signing} icon={<ArrowLeft size={14} aria-hidden />}>
          Atrás
        </Button>
        <Button
          onClick={batchMode ? firmarLote : firmar}
          disabled={!canSign}
          loading={signing}
          size="lg"
        >
          {signing ? "Firmando…" : batchMode
            ? `Firmar ${batchFiles.filter((f) => f.status === "pending").length} documentos`
            : "Firmar documento"}
        </Button>
      </div>
    </div>
  );
}
