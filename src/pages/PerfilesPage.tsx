import { useEffect, useId, useRef, useState } from "react";
import { motion, AnimatePresence } from "framer-motion";
import { useLocation, useNavigate } from "react-router-dom";
import { invoke } from "@tauri-apps/api/core";
import { open as openDialog } from "@tauri-apps/plugin-dialog";
import {
  KeyRound, HardDrive, SlidersHorizontal, Bookmark, Trash2, FolderOpen,
  ArrowRight, ArrowLeft, CheckCircle2, AlertCircle, Loader2,
  RefreshCw, Search, Check, Plus, ShieldCheck, FolderCheck, X, Pencil, MapPin,
} from "lucide-react";

import { DropZone }       from "../components/DropZone";
import { Collapsible }    from "../components/Collapsible";
import { CedulaMask }     from "../components/CedulaMask";
import { PasswordInput }  from "../components/ui";
import { LugarSelector }  from "../components/LugarSelector";
import { toast }          from "../components/Toast";
import { usePresets, claveStoreKey, type Preset } from "../hooks/usePresets";
import { api, type TokenInfo } from "../lib/api";
import { secureStore }    from "../lib/secureStore";
import { certStatus }     from "../lib/certUtils";
import { normalizeDisplayPath, resolveOutputFolderInfo } from "../lib/paths";

type Estampado = "QR" | "";
type ViewMode = "list" | "new" | "edit";

// ─── ProfileCard ──────────────────────────────────────────────────────────────
export function ProfileCard({
  profile,
  defaultDocs,
  onSelect,
  onDelete,
  onEdit,
  ctaLabel = "Firmar con este perfil",
}: {
  profile: Preset;
  defaultDocs?: string;
  onSelect: () => void;
  onDelete: () => void;
  onEdit: () => void;
  ctaLabel?: string;
}) {
  const [confirming, setConfirming] = useState(false);
  const status = certStatus(profile.certValidoHasta);
  const esToken = (profile.tipoFirma ?? "archivo") === "token";
  const certName = esToken
    ? (profile.tokenNombre || "Token USB")
    : (profile.cert?.split(/[\\/]/).pop() || "Certificado");
  const folderInfo = resolveOutputFolderInfo(profile.carpetaBaseUsuario, defaultDocs);
  const statusColor = status.variant === "expired"
    ? "text-red-700"
    : status.variant === "expiring"
    ? "text-amber-800"
    : "text-slate-700";

  return (
    <div className={[
      "h-full bg-white rounded-2xl border shadow-sm overflow-hidden flex flex-col transition-shadow hover:shadow-md",
      status.variant === "expired" ? "border-red-200" : status.variant === "expiring" ? "border-amber-200" : "border-slate-200",
    ].join(" ")}>
      <div className="p-5 flex-1">
        <div className="flex items-start gap-3 mb-3">
          <div className="w-10 h-10 rounded-xl bg-blue-50 flex items-center justify-center flex-shrink-0">
            {esToken
              ? <HardDrive size={18} className="text-blue-700" aria-hidden />
              : <KeyRound  size={18} className="text-blue-700" aria-hidden />}
          </div>
          <div className="flex-1 min-w-0">
            <h2 className="text-base font-bold text-slate-800 leading-tight [overflow-wrap:anywhere]">{profile.nombre}</h2>
            <p className="text-xs text-slate-600 truncate mt-0.5" title={certName}>{certName}</p>
          </div>
          <div className="flex items-center gap-1 -mr-2 -mt-1">
            {confirming ? (
              <div className="flex items-center gap-1" role="group" aria-label="Confirmar eliminación">
                <button type="button" onClick={() => setConfirming(false)}
                  className="px-3 py-1.5 text-xs font-medium text-slate-700 hover:bg-slate-100 rounded-lg cursor-pointer">
                  Cancelar
                </button>
                <button type="button" onClick={onDelete}
                  className="px-3 py-1.5 text-xs rounded-lg bg-red-600 hover:bg-red-700 text-white font-semibold cursor-pointer">
                  Eliminar
                </button>
              </div>
            ) : (
              <>
                <button type="button" onClick={onEdit}
                  aria-label={`Editar perfil ${profile.nombre}`} title="Editar perfil"
                  className="w-9 h-9 flex items-center justify-center rounded-lg text-slate-600 hover:text-blue-700 hover:bg-blue-50 cursor-pointer">
                  <Pencil size={16} aria-hidden />
                </button>
                <button type="button" onClick={() => setConfirming(true)}
                  aria-label={`Eliminar perfil ${profile.nombre}`} title="Eliminar perfil"
                  className="w-9 h-9 flex items-center justify-center rounded-lg text-slate-600 hover:text-red-700 hover:bg-red-50 cursor-pointer">
                  <Trash2 size={16} aria-hidden />
                </button>
              </>
            )}
          </div>
        </div>

        {profile.certTitular && (
          <p className="text-sm font-semibold text-slate-800">{profile.certTitular}</p>
        )}
        {profile.certCedula && (
          <div className="text-xs text-slate-600 mt-0.5">
            <CedulaMask cedula={profile.certCedula} />
          </div>
        )}
        <p className={`text-xs mt-1.5 flex items-center gap-1.5 font-medium ${statusColor}`}>
          <span className={`w-2 h-2 rounded-full flex-shrink-0 ${status.dot}`} aria-hidden />
          {status.variant === "expiring" ? `${status.text}: renuévalo para seguir firmando` : status.text}
        </p>

        <dl className="mt-4 grid grid-cols-[auto_1fr] gap-x-3 gap-y-1.5 text-xs">
          <dt className="text-slate-600 font-medium">Sello</dt>
          <dd className="text-slate-800">{profile.estampado ? (profile.qrVerificable ? "Sello Penké con QR verificable" : "Sello Penké") : "Sin sello visible"}</dd>
          {profile.lugar && (<><dt className="text-slate-600 font-medium">Lugar</dt><dd className="text-slate-800 truncate">{profile.lugar}</dd></>)}
          {profile.razon && (<><dt className="text-slate-600 font-medium">Razón</dt><dd className="text-slate-800 truncate">{profile.razon}</dd></>)}
          <dt className="text-slate-600 font-medium">Destino</dt>
          <dd className="text-slate-800 truncate font-mono" title={folderInfo.displayPath}>{folderInfo.displayPath}</dd>
        </dl>
      </div>

      <button type="button" onClick={onSelect}
        disabled={status.variant === "expired"}
        className="w-full border-t border-slate-100 bg-slate-50 hover:bg-blue-600 hover:text-white text-blue-700 px-5 py-3 flex items-center justify-between text-sm font-semibold transition-colors disabled:cursor-not-allowed disabled:text-slate-500 disabled:hover:bg-slate-50 cursor-pointer">
        {status.variant === "expired" ? "Certificado vencido" : ctaLabel}
        <ArrowRight size={16} aria-hidden />
      </button>
    </div>
  );
}

// ─── NewProfileForm (D11, D12, D13, D02, D09) ─────────────────────────────────
export function NewProfileForm({
  onSave,
  onCancel,
  initialCert = "",
  previousLugar = "",
}: {
  onSave: (p: Omit<Preset, "id">) => void;
  onCancel: () => void;
  initialCert?: string;
  previousLugar?: string;
}) {
  const nombreId = useId();
  const razonId = useId();

  const [nombre,    setNombre]    = useState("");
  const [tipoFirma, setTipoFirma] = useState<"archivo" | "token">("archivo");
  const [cert,      setCert]      = useState(initialCert);
  const [clave,     setClave]     = useState("");
  const [tokens,    setTokens]    = useState<TokenInfo[]>([]);
  const [selectedAlias, setSelectedAlias] = useState("");
  const [detecting,  setDetecting]  = useState(false);
  const [validating, setValidating] = useState(false);
  const [certInfo,   setCertInfo]   = useState<{ titular: string; cedula: string; validoHasta: string } | null>(null);
  const [certError,  setCertError]  = useState("");

  // Ajustes opcionales: valores predeterminados seguros y sin localidad falsa (D12)
  const [estampado, setEstampado] = useState<Estampado>("QR");
  const [qrVerificable, setQrVerificable] = useState(false);
  const [razon,     setRazon]     = useState("");
  const [lugar,     setLugar]     = useState("");
  const [carpetaBaseUsuario, setCarpetaBaseUsuario] = useState("");

  async function detectTokens() {
    setDetecting(true);
    try {
      const res = await api.tokens();
      setTokens(res.tokens);
      if (res.tokens.length === 0) toast("No se detectaron tokens USB conectados", "info");
    } catch (e) {
      toast(e instanceof Error ? e.message : "Error al detectar tokens", "error");
    } finally { setDetecting(false); }
  }

  async function verificarCert() {
    if (!cert || !clave) { setCertError("Selecciona el certificado e ingresa la contraseña"); return; }
    setValidating(true); setCertError("");
    try {
      const res = await api.validar(cert, clave);
      setCertInfo({ titular: `${res.nombre} ${res.apellido}`.trim(), cedula: res.cedula, validoHasta: res.validoHasta });
      setClave("");
    } catch (e) {
      setCertError(e instanceof Error ? e.message : "Error al verificar el certificado");
    } finally { setValidating(false); }
  }

  async function elegirCarpeta() {
    const selected = await openDialog({ directory: true, multiple: false });
    if (selected && typeof selected === "string") setCarpetaBaseUsuario(selected);
  }

  function save() {
    if (!nombre.trim()) { toast("Ingresa un nombre para el perfil", "error"); return; }
    if (tipoFirma === "archivo" && !cert) { toast("Selecciona el certificado .p12", "error"); return; }
    if (tipoFirma === "token" && !selectedAlias) { toast("Selecciona un certificado del token", "error"); return; }
    const tokenInfo = tokens.find((t) => t.alias === selectedAlias);
    onSave({
      nombre: nombre.trim(),
      tipoFirma,
      cert: tipoFirma === "archivo" ? cert : "",
      tokenAlias: tipoFirma === "token" ? selectedAlias : "",
      tokenNombre: tipoFirma === "token" ? (tokenInfo?.nombre ?? "") : "",
      razon,
      lugar,
      estampado,
      qrVerificable,
      carpetaBaseUsuario: carpetaBaseUsuario || undefined,
      certTitular:     certInfo?.titular     ?? (tipoFirma === "token" ? (tokenInfo?.nombre ?? "") : ""),
      certCedula:      certInfo?.cedula      ?? (tipoFirma === "token" ? (tokenInfo?.cedula ?? "") : ""),
      certValidoHasta: certInfo?.validoHasta ?? (tipoFirma === "token" ? (tokenInfo?.validoHasta ?? "") : ""),
    });
  }

  const destinoResumen = normalizeDisplayPath(
    carpetaBaseUsuario ? `${carpetaBaseUsuario}/Penké Firmas` : "Documentos/Penké Firmas",
  );
  const resumenSello = estampado
    ? (qrVerificable ? "Sello Penké con QR en línea" : "Sello Penké")
    : "Sin sello visible";

  return (
    <div className="max-w-2xl mx-auto space-y-5">
      <div>
        <button type="button" onClick={onCancel}
          className="flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900 mb-4 transition-colors cursor-pointer">
          <ArrowLeft size={15} aria-hidden /> Perfiles de firma
        </button>
        <h1 className="text-2xl font-bold text-slate-800">Nuevo perfil de firma</h1>
        <p className="text-sm text-slate-600 mt-1">
          Completa los datos básicos de tu certificado. El diseño del sello y la carpeta ya traen valores listos que puedes ajustar si lo necesitas.
        </p>
      </div>

      {/* 1. OBLIGATORIO: Nombre y Certificado */}
      <section aria-labelledby="obligatorio-heading" className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-5">
        <div className="flex items-center justify-between gap-2 border-b border-slate-100 pb-3">
          <h2 id="obligatorio-heading" className="text-sm font-bold text-slate-800">
            Datos obligatorios
          </h2>
          <span className="text-xs font-medium text-blue-700 bg-blue-50 px-2.5 py-0.5 rounded-full">
            Requerido
          </span>
        </div>

        <div>
          <label htmlFor={nombreId} className="text-sm font-medium text-slate-700 block mb-1.5">
            Nombre del perfil
          </label>
          <input
            id={nombreId}
            type="text"
            value={nombre}
            onChange={(e) => setNombre(e.target.value)}
            autoFocus
            placeholder="Ej. Mi firma personal, Gerencia, Contratos…"
            className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500 font-medium placeholder:font-normal"
          />
        </div>

        <div className="space-y-3">
          <p className="text-sm font-medium text-slate-700 flex items-center gap-2">
            <KeyRound size={15} className="text-slate-600" aria-hidden /> Certificado digital
          </p>
          <div role="group" aria-label="Tipo de certificado" className="inline-flex bg-slate-100 rounded-lg p-1">
            <button type="button" onClick={() => { setTipoFirma("archivo"); setCertInfo(null); }}
              aria-pressed={tipoFirma === "archivo"}
              className={`px-4 py-1.5 rounded-md text-xs font-semibold transition-all cursor-pointer ${tipoFirma === "archivo" ? "bg-white text-slate-800 shadow-sm" : "text-slate-600 hover:text-slate-900"}`}>
              Archivo .p12 / .pfx
            </button>
            <button type="button" onClick={() => { setTipoFirma("token"); setCertInfo(null); setCert(""); }}
              aria-pressed={tipoFirma === "token"}
              className={`px-4 py-1.5 rounded-md text-xs font-semibold transition-all flex items-center gap-1.5 cursor-pointer ${tipoFirma === "token" ? "bg-white text-slate-800 shadow-sm" : "text-slate-600 hover:text-slate-900"}`}>
              <HardDrive size={12} aria-hidden /> Token USB
            </button>
          </div>

          <AnimatePresence mode="wait">
            {tipoFirma === "archivo" ? (
              <motion.div key="archivo" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} className="space-y-3">
                <DropZone label="Seleccionar certificado .p12 o .pfx" accept={["p12", "pfx"]} value={cert}
                  onChange={(p) => { setCert(p); setCertInfo(null); setCertError(""); }} />

                {cert && !certInfo && (
                  <div className="space-y-2.5 pt-1">
                    <PasswordInput
                      label="Contraseña del certificado (opcional para verificar ahora)"
                      value={clave}
                      onChange={setClave}
                      onEnter={verificarCert}
                      hint="Permite comprobar el titular y la vigencia ahora; no se guarda en disco."
                    />
                    {certError && (
                      <div role="alert" className="flex items-center gap-2 text-red-700 text-xs bg-red-50 border border-red-200 rounded-lg px-3 py-2">
                        <AlertCircle size={14} className="flex-shrink-0" aria-hidden />{certError}
                      </div>
                    )}
                    <button type="button" onClick={verificarCert} disabled={validating || !clave}
                      className="w-full py-2.5 rounded-xl border border-slate-300 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50 flex items-center justify-center gap-2 transition-colors cursor-pointer">
                      {validating ? <Loader2 size={14} className="animate-spin" aria-hidden /> : <ShieldCheck size={14} aria-hidden />}
                      {validating ? "Verificando certificado…" : "Comprobar certificado ahora"}
                    </button>
                  </div>
                )}

                {certInfo && (
                  <motion.div initial={{ opacity: 0, y: 8 }} animate={{ opacity: 1, y: 0 }}
                    className="bg-green-50 border border-green-200 rounded-xl px-4 py-3 space-y-1">
                    <div className="flex items-center gap-2">
                      <CheckCircle2 size={15} className="text-green-700 flex-shrink-0" aria-hidden />
                      <p className="text-sm font-semibold text-green-900">{certInfo.titular}</p>
                    </div>
                    <div className="text-xs text-green-800 pl-6 flex items-center gap-2 flex-wrap">
                      <CedulaMask cedula={certInfo.cedula} buttonClassName="text-green-800 hover:bg-green-100" />
                      <span>· Vence: {certInfo.validoHasta}</span>
                    </div>
                    <button type="button" onClick={() => { setCertInfo(null); setCert(""); }}
                      className="text-xs font-medium text-green-800 hover:underline pl-6 pt-0.5 cursor-pointer">
                      Elegir otro archivo
                    </button>
                  </motion.div>
                )}
              </motion.div>
            ) : (
              <motion.div key="token" initial={{ opacity: 0 }} animate={{ opacity: 1 }} exit={{ opacity: 0 }} className="space-y-3">
                {tokens.length === 0 ? (
                  <div className="flex flex-col items-center gap-3 py-7 bg-slate-50 rounded-xl text-center">
                    <div className="w-12 h-12 rounded-2xl bg-white border border-slate-200 flex items-center justify-center">
                      <HardDrive size={22} className="text-slate-500" aria-hidden />
                    </div>
                    <div>
                      <p className="text-sm font-semibold text-slate-700">Conecta tu token USB</p>
                      <p className="text-xs text-slate-600 mt-0.5">Asegúrate de que el controlador oficial esté instalado.</p>
                    </div>
                    <button type="button" onClick={detectTokens} disabled={detecting}
                      data-fixed-palette className="inline-flex items-center gap-2 px-5 py-2.5 rounded-xl bg-slate-900 text-white text-xs font-semibold hover:bg-slate-800 disabled:opacity-50 transition-colors shadow-sm cursor-pointer">
                      {detecting ? <Loader2 size={13} className="animate-spin" aria-hidden /> : <Search size={13} aria-hidden />}
                      {detecting ? "Detectando…" : "Detectar tokens"}
                    </button>
                  </div>
                ) : (
                  <div className="space-y-2">
                    <p className="text-xs font-medium text-slate-600">Certificados disponibles en el token</p>
                    <div className="border border-slate-200 rounded-xl overflow-hidden divide-y divide-slate-100">
                      {tokens.map((t) => (
                        <button type="button" key={t.alias} onClick={() => setSelectedAlias(t.alias)}
                          className={`w-full text-left px-4 py-3 transition-colors flex items-center gap-3 cursor-pointer ${selectedAlias === t.alias ? "bg-blue-50" : "hover:bg-slate-50"}`}>
                          <div className={`w-4 h-4 rounded-full border-2 flex-shrink-0 flex items-center justify-center ${selectedAlias === t.alias ? "border-blue-600 bg-blue-600" : "border-slate-300"}`}>
                            {selectedAlias === t.alias && <Check size={9} className="text-white" aria-hidden />}
                          </div>
                          <div className="flex-1 min-w-0">
                            <p className="text-sm font-medium text-slate-800 truncate">{t.nombre}</p>
                            <div className="text-xs text-slate-600">
                              <CedulaMask cedula={t.cedula} />{t.cargo ? ` · ${t.cargo}` : ""}
                            </div>
                            <p className="text-xs text-slate-600">Vence {t.validoHasta}</p>
                          </div>
                        </button>
                      ))}
                    </div>
                    <button type="button" onClick={detectTokens} disabled={detecting}
                      className="flex items-center gap-1.5 text-xs font-medium text-slate-600 hover:text-slate-900 transition-colors cursor-pointer">
                      <RefreshCw size={12} aria-hidden /> Volver a detectar
                    </button>
                  </div>
                )}
              </motion.div>
            )}
          </AnimatePresence>
        </div>
      </section>

      {/* 2. OPCIONAL: Personalizar firma (D11 + D12) */}
      <Collapsible label={`Personalizar sello, razón y lugar (opcional · ${resumenSello}${lugar ? ` · ${lugar}` : ""})`}>
        <div className="space-y-4">
          <div>
            <p className="text-sm font-medium text-slate-700 mb-2 flex items-center gap-1.5">
              <SlidersHorizontal size={14} aria-hidden /> Tipo de estampado
            </p>
            <div className="flex gap-2 flex-wrap" role="radiogroup" aria-label="Tipo de estampado">
              {(["QR", ""] as Estampado[]).map((e) => (
                <button key={e} type="button" role="radio" aria-checked={estampado === e} onClick={() => setEstampado(e)}
                  className={`px-3.5 py-2 rounded-lg text-xs font-semibold border transition-all cursor-pointer ${estampado === e ? "bg-blue-600 text-white border-blue-600" : "bg-white text-slate-700 border-slate-300 hover:border-blue-400"}`}>
                  {e ? "Sello Penké (recomendado)" : "Sin sello visible"}
                </button>
              ))}
            </div>
          </div>

          {estampado && (
            <label className="flex items-start gap-3 pt-1 cursor-pointer">
              <input type="checkbox" checked={qrVerificable} onChange={(e) => setQrVerificable(e.target.checked)}
                className="mt-0.5 h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500" />
              <span>
                <span className="text-sm font-medium text-slate-800 block">QR verificable en línea</span>
                <span className="text-xs text-slate-600 block mt-0.5 leading-relaxed">
                  El QR abrirá una página en penke.nekateklabs.com para comprobar quién firmó y que el PDF no cambió (el documento nunca se sube). Si lo dejas desactivado, el QR lleva los datos en texto sin conexión.
                </span>
              </span>
            </label>
          )}

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <div>
              <label htmlFor={razonId} className="text-sm font-medium text-slate-700 mb-1.5 block">
                Razón de firma (opcional)
              </label>
              <input
                id={razonId}
                type="text"
                value={razon}
                onChange={(e) => setRazon(e.target.value)}
                placeholder="Ej. Aprobado, Revisado…"
                className="w-full rounded-lg border border-slate-300 px-3 py-2.5 text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500"
              />
            </div>
            <div>
              <div className="flex items-center justify-between gap-2 mb-1.5">
                <span className="text-sm font-medium text-slate-700">Localización (opcional)</span>
                {previousLugar && !lugar && (
                  <button
                    type="button"
                    onClick={() => setLugar(previousLugar)}
                    className="inline-flex items-center gap-1 text-xs font-medium text-blue-700 hover:underline cursor-pointer"
                  >
                    <MapPin size={11} aria-hidden /> Usar «{previousLugar}» (del perfil anterior)
                  </button>
                )}
              </div>
              <LugarSelector value={lugar} onChange={setLugar} />
            </div>
          </div>
        </div>
      </Collapsible>

      {/* 3. OPCIONAL: Destino de archivos (D11 + D09 + D13) */}
      <Collapsible label={`Carpeta de destino (opcional · ${destinoResumen})`}>
        <div className="space-y-3">
          <p className="text-xs text-slate-600">
            Si no eliges otra carpeta, los PDF firmados se guardarán en <span className="font-mono text-slate-800">{normalizeDisplayPath("Documentos/Penké Firmas")}</span>.
          </p>
          {carpetaBaseUsuario ? (
            <div className="flex items-start gap-3 px-4 py-3 bg-green-50 border border-green-200 rounded-xl">
              <FolderCheck size={16} className="text-green-700 flex-shrink-0 mt-0.5" aria-hidden />
              <div className="flex-1 min-w-0">
                <p className="text-xs font-semibold text-green-900">Carpeta personalizada</p>
                <p className="text-xs font-mono text-green-800 break-all mt-0.5">{destinoResumen}</p>
              </div>
              <button
                type="button"
                aria-label="Quitar carpeta personalizada y usar Documentos"
                onClick={() => setCarpetaBaseUsuario("")}
                className="w-8 h-8 flex items-center justify-center rounded-lg text-green-700 hover:text-red-700 hover:bg-red-50 flex-shrink-0 transition-colors cursor-pointer"
              >
                <X size={15} aria-hidden />
              </button>
            </div>
          ) : (
            <button type="button" onClick={elegirCarpeta}
              className="w-full flex items-center gap-3 px-4 py-3 rounded-xl border-2 border-dashed border-slate-300 hover:border-blue-400 hover:bg-blue-50/50 transition-all group cursor-pointer">
              <FolderOpen size={18} className="text-slate-500 group-hover:text-blue-600 transition-colors flex-shrink-0" aria-hidden />
              <div className="text-left">
                <p className="text-sm font-medium text-slate-700 group-hover:text-blue-700 transition-colors">Elegir carpeta personalizada</p>
                <p className="text-xs text-slate-600">Predeterminado: {normalizeDisplayPath("Documentos/Penké Firmas")}</p>
              </div>
            </button>
          )}
        </div>
      </Collapsible>

      {/* Resumen antes de guardar (D11) */}
      <div className="rounded-2xl border border-slate-200 bg-slate-50 px-5 py-3.5 text-xs text-slate-700 space-y-1">
        <p className="font-semibold text-slate-800">Resumen del perfil a guardar</p>
        <p>
          <strong>Nombre:</strong> {nombre.trim() || "Sin definir"} ·{" "}
          <strong>Medio:</strong> {tipoFirma === "archivo" ? "Archivo .p12" : "Token USB"} ·{" "}
          <strong>Sello:</strong> {resumenSello}
          {lugar ? <> · <strong>Lugar:</strong> {lugar}</> : ""}
        </p>
        <p className="font-mono text-slate-600 break-all">
          Destino: {destinoResumen}
        </p>
      </div>

      {/* Acciones */}
      <div className="flex gap-3">
        <button type="button" onClick={onCancel}
          className="flex-1 py-3 rounded-xl border border-slate-300 text-slate-700 text-sm font-medium hover:bg-slate-50 transition-colors cursor-pointer">
          Cancelar
        </button>
        <button type="button" onClick={save}
          className="flex-1 py-3 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-semibold text-sm shadow-md flex items-center justify-center gap-2 transition-colors cursor-pointer">
          <Bookmark size={15} aria-hidden /> Guardar perfil
        </button>
      </div>
    </div>
  );
}

// ─── EditProfileForm ─────────────────────────────────────────────────────────
export function EditProfileForm({
  profile,
  defaultDocs,
  onSave,
  onCancel,
}: {
  profile: Preset;
  defaultDocs?: string;
  onSave: (updates: Partial<Omit<Preset, "id">>) => void;
  onCancel: () => void;
}) {
  const nombreId = useId();
  const razonId = useId();

  const initialFolderInfo = resolveOutputFolderInfo(profile.carpetaBaseUsuario, defaultDocs);
  const [nombre,   setNombre]   = useState(profile.nombre);
  const [razon,    setRazon]    = useState(profile.razon);
  const [lugar,    setLugar]    = useState(profile.lugar);
  const [estampado, setEstampado] = useState<Estampado>(profile.estampado ? "QR" : "");
  const [carpetaBaseUsuario, setCarpetaBaseUsuario] = useState(
    initialFolderInfo.isCustom ? (profile.carpetaBaseUsuario || "") : "",
  );
  const [qrVerificable, setQrVerificable] = useState(profile.qrVerificable ?? false);

  async function elegirCarpeta() {
    const selected = await openDialog({ directory: true, multiple: false });
    if (selected && typeof selected === "string") setCarpetaBaseUsuario(selected);
  }

  function save() {
    if (!nombre.trim()) { toast("Ingresa un nombre para el perfil", "error"); return; }
    onSave({
      nombre: nombre.trim(),
      razon,
      lugar,
      estampado,
      carpetaBaseUsuario: carpetaBaseUsuario || undefined,
      qrVerificable,
    });
  }

  const certName = (profile.tipoFirma ?? "archivo") === "token"
    ? (profile.tokenNombre || "Token USB")
    : (profile.cert?.split(/[\\/]/).pop()?.replace(/\.(p12|pfx)$/i, "") || "Certificado");
  const destinoResumen = normalizeDisplayPath(
    carpetaBaseUsuario ? `${carpetaBaseUsuario}/Penké Firmas` : "Documentos/Penké Firmas",
  );

  return (
    <div className="max-w-2xl mx-auto space-y-5">
      <div>
        <button type="button" onClick={onCancel}
          className="flex items-center gap-1.5 text-sm text-slate-600 hover:text-slate-900 mb-4 transition-colors cursor-pointer">
          <ArrowLeft size={15} aria-hidden /> Perfiles de firma
        </button>
        <h1 className="text-2xl font-bold text-slate-800">Editar perfil</h1>
        <p className="text-sm text-slate-600 mt-0.5">Modifica el nombre, el sello o la carpeta de destino de este perfil.</p>
      </div>

      {/* Certificado — solo lectura */}
      <div className="bg-slate-50 rounded-2xl border border-slate-200 p-4 flex items-center gap-3">
        <div className="w-10 h-10 rounded-xl bg-blue-50 flex items-center justify-center flex-shrink-0">
          {(profile.tipoFirma ?? "archivo") === "token"
            ? <HardDrive size={17} className="text-blue-700" aria-hidden />
            : <KeyRound  size={17} className="text-blue-700" aria-hidden />}
        </div>
        <div className="flex-1 min-w-0">
          <p className="text-xs font-semibold text-slate-600 mb-0.5">Certificado asociado (para cambiarlo crea un perfil nuevo)</p>
          <p className="text-sm font-semibold text-slate-800 truncate">{certName}</p>
          {(profile.certTitular || profile.certCedula) && (
            <div className="text-xs text-slate-600 mt-0.5 flex items-center gap-1.5 flex-wrap">
              {profile.certTitular && <span>{profile.certTitular}</span>}
              {profile.certTitular && profile.certCedula && <span aria-hidden>·</span>}
              {profile.certCedula && <CedulaMask cedula={profile.certCedula} />}
            </div>
          )}
        </div>
      </div>

      {/* Nombre */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-2">
        <label htmlFor={nombreId} className="text-sm font-medium text-slate-700 block">Nombre del perfil</label>
        <input id={nombreId} type="text" value={nombre} onChange={(e) => setNombre(e.target.value)} autoFocus
          onKeyDown={(e) => e.key === "Enter" && save()}
          className="w-full rounded-xl border border-slate-300 px-4 py-2.5 text-sm text-slate-800 focus:outline-none focus:ring-2 focus:ring-blue-500 font-medium" />
      </div>

      {/* Ajustes de firma */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-4">
        <p className="text-sm font-bold text-slate-800 flex items-center gap-2">
          <SlidersHorizontal size={15} className="text-slate-600" aria-hidden /> Ajustes de firma
        </p>
        <div>
          <p className="text-sm font-medium text-slate-700 mb-2">Tipo de estampado</p>
          <div className="flex gap-2 flex-wrap" role="radiogroup" aria-label="Tipo de estampado">
            {(["QR", ""] as Estampado[]).map((e) => (
              <button key={e} type="button" role="radio" aria-checked={estampado === e} onClick={() => setEstampado(e)}
                className={`px-3.5 py-2 rounded-lg text-xs font-semibold border transition-all cursor-pointer ${estampado === e ? "bg-blue-600 text-white border-blue-600" : "bg-white text-slate-700 border-slate-300 hover:border-blue-400"}`}>
                {e ? "Sello Penké" : "Sin sello visible"}
              </button>
            ))}
          </div>
        </div>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <div>
            <label htmlFor={razonId} className="text-sm font-medium text-slate-700 mb-1.5 block">Razón de firma</label>
            <input id={razonId} type="text" value={razon} onChange={(e) => setRazon(e.target.value)}
              placeholder="Ej. Aprobado, Revisado…"
              className="w-full rounded-lg border border-slate-300 px-3 py-2.5 text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500" />
          </div>
          <div>
            <span className="text-sm font-medium text-slate-700 mb-1.5 block">Localización</span>
            <LugarSelector value={lugar} onChange={setLugar} />
          </div>
        </div>
        {estampado && (
          <label className="flex items-start gap-3 pt-1 cursor-pointer">
            <input type="checkbox" checked={qrVerificable} onChange={(e) => setQrVerificable(e.target.checked)}
              className="mt-0.5 h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500" />
            <span>
              <span className="text-sm font-medium text-slate-800 block">QR verificable en línea</span>
              <span className="text-xs text-slate-600 block mt-0.5 leading-relaxed">
                El QR abrirá una página en penke.nekateklabs.com donde cualquiera que lo escanee verá tu nombre,
                cargo, empresa y RUC (o los 4 últimos dígitos de tu cédula) y la fecha de firma, y podrá comprobar
                que el PDF no fue modificado. Si lo desactivas, el QR contiene esos datos en texto, sin conexión.
              </span>
            </span>
          </label>
        )}
      </div>

      {/* Carpeta de destino */}
      <div className="bg-white rounded-2xl border border-slate-200 shadow-sm p-5 space-y-3">
        <p className="text-sm font-bold text-slate-800 flex items-center gap-2">
          <FolderOpen size={15} className="text-slate-600" aria-hidden /> Carpeta de destino
        </p>
        <p className="text-xs text-slate-600">
          Los documentos firmados se guardan dentro de la subcarpeta <span className="font-mono text-slate-800">Penké Firmas</span>.
        </p>
        {carpetaBaseUsuario ? (
          <div className="flex items-start gap-3 px-4 py-3 bg-green-50 border border-green-200 rounded-xl">
            <FolderCheck size={16} className="text-green-700 flex-shrink-0 mt-0.5" aria-hidden />
            <div className="flex-1 min-w-0">
              <p className="text-xs font-semibold text-green-900">Carpeta personalizada</p>
              <p className="text-xs font-mono text-green-800 break-all mt-0.5">{destinoResumen}</p>
            </div>
            <button
              type="button"
              aria-label="Quitar carpeta personalizada y usar Documentos"
              onClick={() => setCarpetaBaseUsuario("")}
              className="w-8 h-8 flex items-center justify-center rounded-lg text-green-700 hover:text-red-700 hover:bg-red-50 flex-shrink-0 transition-colors cursor-pointer"
            >
              <X size={15} aria-hidden />
            </button>
          </div>
        ) : (
          <button type="button" onClick={elegirCarpeta}
            className="w-full flex items-center gap-3 px-4 py-3.5 rounded-xl border-2 border-dashed border-slate-300 hover:border-blue-400 hover:bg-blue-50/50 transition-all group cursor-pointer">
            <FolderOpen size={18} className="text-slate-500 group-hover:text-blue-600 transition-colors flex-shrink-0" aria-hidden />
            <div className="text-left">
              <p className="text-sm font-medium text-slate-700 group-hover:text-blue-700 transition-colors">Elegir carpeta personalizada</p>
              <p className="text-xs text-slate-600">Predeterminado: {normalizeDisplayPath("Documentos/Penké Firmas")}</p>
            </div>
          </button>
        )}
      </div>

      {/* Acciones */}
      <div className="flex gap-3">
        <button type="button" onClick={onCancel}
          className="flex-1 py-3 rounded-xl border border-slate-300 text-slate-700 text-sm font-medium hover:bg-slate-50 transition-colors cursor-pointer">
          Cancelar
        </button>
        <button type="button" onClick={save}
          className="flex-1 py-3 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-semibold text-sm shadow-md flex items-center justify-center gap-2 transition-colors cursor-pointer">
          <Check size={15} aria-hidden /> Guardar cambios
        </button>
      </div>
    </div>
  );
}

// ─── PerfilesPage (/perfiles) ─────────────────────────────────────────────────
export function PerfilesPage() {
  const navigate = useNavigate();
  const location = useLocation();
  const { presets, savePreset, deletePreset, updatePreset } = usePresets();
  const [view, setView] = useState<ViewMode>("list");
  const [editingProfile, setEditingProfile] = useState<Preset | null>(null);
  const [initialCert, setInitialCert] = useState("");
  const [defaultDocs, setDefaultDocs] = useState("");
  const consumedKey = useRef<string | null>(null);

  useEffect(() => {
    invoke<string>("carpeta_penke_defecto")
      .then((d) => { if (d) setDefaultDocs(d); })
      .catch(() => {});
  }, []);

  useEffect(() => {
    if (!location.state || consumedKey.current === location.key) return;
    consumedKey.current = location.key;
    const { action, profileId, cert } = (location.state ?? {}) as {
      action?: string;
      profileId?: string;
      cert?: string;
    };
    if (action === "new" || cert) {
      setInitialCert(cert ?? "");
      setView("new");
      return;
    }
    if (action === "edit" && profileId) {
      const target = presets.find((p) => p.id === profileId);
      if (target) {
        setEditingProfile(target);
        setView("edit");
      }
    }
  }, [location.key, location.state, presets]);

  const previousLugar = presets.find((p) => p.lugar?.trim())?.lugar ?? "";

  if (view === "new") {
    return (
      <NewProfileForm
        initialCert={initialCert}
        previousLugar={previousLugar}
        onSave={(p) => {
          savePreset(p);
          setInitialCert("");
          setView("list");
          toast(`Perfil "${p.nombre}" creado`, "success");
        }}
        onCancel={() => {
          setInitialCert("");
          setView("list");
        }}
      />
    );
  }

  if (view === "edit" && editingProfile) {
    return (
      <EditProfileForm
        profile={editingProfile}
        defaultDocs={defaultDocs}
        onSave={(updates) => {
          updatePreset(editingProfile.id, updates);
          setEditingProfile(null);
          setView("list");
          toast("Perfil actualizado", "success");
        }}
        onCancel={() => {
          setEditingProfile(null);
          setView("list");
        }}
      />
    );
  }

  return (
    <div className="max-w-3xl mx-auto space-y-6">
      <div className="flex items-start justify-between gap-4 flex-wrap">
        <div>
          <h1 className="text-2xl font-bold text-slate-800">Perfiles de firma</h1>
          <p className="text-sm text-slate-600 mt-1">
            Administra tus certificados, el estilo del sello y la carpeta donde se guardan tus PDF firmados.
          </p>
        </div>
        <button
          type="button"
          onClick={() => setView("new")}
          className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold transition-all shadow-sm cursor-pointer"
        >
          <Plus size={15} aria-hidden /> Nuevo perfil
        </button>
      </div>

      <motion.div layout className="grid grid-cols-1 sm:grid-cols-2 gap-4">
        <AnimatePresence>
          {presets.map((p) => (
            <motion.div
              key={p.id}
              layout
              initial={{ opacity: 0, scale: 0.96 }}
              animate={{ opacity: 1, scale: 1 }}
              exit={{ opacity: 0, scale: 0.96 }}
              className="h-full"
            >
              <ProfileCard
                profile={p}
                defaultDocs={defaultDocs}
                onSelect={() => {
                  localStorage.setItem("firmaec.lastProfile", p.id);
                  navigate("/firmar", { state: { profileId: p.id } });
                }}
                onDelete={() => {
                  secureStore.remove(claveStoreKey(p.cert));
                  deletePreset(p.id);
                }}
                onEdit={() => {
                  setEditingProfile(p);
                  setView("edit");
                }}
              />
            </motion.div>
          ))}
        </AnimatePresence>
      </motion.div>
    </div>
  );
}
