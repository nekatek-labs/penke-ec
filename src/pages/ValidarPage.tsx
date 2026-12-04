import { useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { motion, AnimatePresence } from "framer-motion";
import {
  ShieldCheck, ShieldX, ShieldAlert, HelpCircle,
  AlertCircle, ArrowRight, Info,
} from "lucide-react";
import { DropZone }              from "../components/DropZone";
import { CedulaMask }            from "../components/CedulaMask";
import { PasswordInput }         from "../components/ui";
import { toast }                 from "../components/Toast";
import { useLocalStorage }       from "../hooks/useLocalStorage";
import { sessionStore }          from "../hooks/useSessionStore";
import { api, type ValidarResponse } from "../lib/api";

export function ValidarPage() {
  const navigate = useNavigate();
  const [cert, setCert]   = useLocalStorage("firmaec.cert", "");
  const [clave, setClave] = useState(() => sessionStore.get("firmaec.clave") ?? "");
  const [loading, setLoading] = useState(false);
  const [data, setData]       = useState<ValidarResponse | null>(null);
  const [error, setError]     = useState("");
  const location = useLocation();

  // Un .p12 soltado sobre la ventana llega por navegación
  useEffect(() => {
    const incoming = (location.state as { cert?: string } | null)?.cert;
    if (incoming) { setCert(incoming); setData(null); setError(""); }
  }, [location.key]); // eslint-disable-line react-hooks/exhaustive-deps

  async function validar() {
    if (!cert || !clave) { setError("Selecciona el certificado e ingresa la contraseña."); return; }
    setLoading(true); setError(""); setData(null);
    try {
      const res = await api.validar(cert, clave);
      setData(res);
      sessionStore.set("firmaec.clave", clave);
      const estado = res.revocado ? "revocado" : res.caducado ? "caducado" : "válido";
      toast(`Certificado ${estado}`, res.valido ? "success" : "error");
    } catch (e: unknown) {
      const msg = e instanceof Error ? e.message : String(e);
      setError(msg); toast(msg, "error");
    } finally { setLoading(false); }
  }

  function badge(d: ValidarResponse) {
    if (d.revocado) return { Icon: ShieldX,    bg: "bg-red-50 border-red-200",       text: "text-red-800",    label: "Revocado"      };
    if (d.caducado) return { Icon: ShieldAlert, bg: "bg-yellow-50 border-yellow-200", text: "text-yellow-800", label: "Caducado"      };
    if (d.valido)   return { Icon: ShieldCheck, bg: "bg-green-50 border-green-200",   text: "text-green-800",  label: "Válido"        };
    return             { Icon: HelpCircle,  bg: "bg-slate-50 border-slate-200",    text: "text-slate-700",  label: "Sin verificar" };
  }

  function diasRestantes(fecha: string) {
    return Math.ceil((new Date(fecha).getTime() - Date.now()) / 86400000);
  }

  return (
    <div className="max-w-2xl mx-auto space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">Revisar certificado</h1>
        <p className="text-sm text-slate-600 mt-1">Comprueba que tu certificado esté vigente y no haya sido revocado antes de firmar.</p>
      </div>

      <div className="bg-white rounded-2xl border border-slate-100 shadow-sm p-5 space-y-4">
        <div>
          <p className="text-sm font-medium text-slate-700 mb-1.5">
            Archivo del certificado (.p12 o .pfx)
            {cert && <span className="ml-2 text-xs font-normal text-slate-600">· el último que usaste</span>}
          </p>
          <DropZone
            label="Seleccionar certificado"
            accept={["p12", "pfx"]}
            value={cert}
            onChange={(p) => { setCert(p); setData(null); }}
          />
        </div>

        <PasswordInput
          label="Contraseña del certificado"
          value={clave ?? ""}
          onChange={setClave}
          onEnter={validar}
        />

        {/* Nota OCSP */}
        <div className="flex items-start gap-2 px-3 py-2.5 rounded-lg bg-slate-50 border border-slate-100">
          <Info size={14} className="text-slate-500 flex-shrink-0 mt-0.5" aria-hidden />
          <p className="text-xs text-slate-600 leading-relaxed">
            Penké consulta en línea a la entidad que emitió tu certificado para saber si sigue vigente o fue revocado.
            Necesitas conexión a Internet. Tu contraseña no sale de este equipo.
          </p>
        </div>

        <AnimatePresence>
          {error && (
            <motion.div
              initial={{ opacity: 0, y: -6 }} animate={{ opacity: 1, y: 0 }} exit={{ opacity: 0 }}
              role="alert"
              className="bg-red-50 border border-red-200 text-red-700 rounded-xl px-4 py-3 text-sm flex gap-2 items-start"
            >
              <AlertCircle size={14} className="flex-shrink-0 mt-0.5" />
              <span>{error}</span>
            </motion.div>
          )}
        </AnimatePresence>

        <motion.button
          whileTap={{ scale: 0.985 }}
          onClick={validar}
          disabled={loading}
          className="w-full py-3 rounded-xl bg-blue-600 hover:bg-blue-700 disabled:opacity-50 text-white font-semibold text-sm transition-all shadow-md"
        >
          {loading ? "Revisando certificado…" : "Revisar certificado"}
        </motion.button>
      </div>

      {/* Resultados */}
      <div aria-live="polite" aria-atomic="true">
        <AnimatePresence>
          {data && (() => {
            const { Icon, bg, text, label } = badge(data);
            const dias = diasRestantes(data.validoHasta);
            return (
              <motion.div initial={{ opacity: 0, y: 16 }} animate={{ opacity: 1, y: 0 }} className="space-y-4">
                {/* Banner de estado */}
                <div className={`rounded-2xl px-6 py-5 border ${bg} flex items-center gap-4`}>
                  <Icon size={40} className={text} aria-hidden />
                  <div className="flex-1 min-w-0">
                    <p className={`text-xl font-bold ${text}`}>{label}</p>
                    {!data.caducado && !data.revocado && (
                      <p className={`text-sm mt-0.5 ${dias < 30 ? "text-yellow-600 font-semibold" : "text-slate-500"}`}>
                        {dias > 0 ? `Vence en ${dias} días (${data.validoHasta})` : "Vencido"}
                      </p>
                    )}
                    {data.caducado && (
                      <p className="text-sm mt-0.5 text-yellow-700">
                        Venció el {data.validoHasta}. Renueva tu certificado con la entidad emisora.
                      </p>
                    )}
                    {data.revocado && (
                      <p className="text-sm mt-0.5 text-red-700">
                        Este certificado fue revocado por la entidad certificadora. No debe usarse para firmar.
                      </p>
                    )}
                  </div>
                </div>

                {/* CTA: usar para firmar (solo si el cert es válido) */}
                {data.valido && !data.revocado && !data.caducado && (
                  <button
                    onClick={() => navigate("/firmar", { state: { cert, clave } })}
                    className="w-full flex items-center justify-center gap-2 py-3 rounded-xl bg-blue-600 hover:bg-blue-700 text-white font-semibold text-sm transition-all shadow-md"
                  >
                    Usar este certificado para firmar <ArrowRight size={14} />
                  </button>
                )}

                {/* Recomendaciones si hay problemas */}
                {(data.revocado || data.caducado) && (
                  <div className="bg-amber-50 border border-amber-200 rounded-xl px-5 py-4 space-y-2">
                    <p className="text-xs font-semibold text-amber-800 uppercase tracking-wide">Qué hacer</p>
                    <ul className="text-sm text-amber-900 space-y-1.5 list-disc list-inside">
                      {data.revocado && (
                        <>
                          <li>Contacta a tu entidad certificadora (Security Data, FirmaSegura, BCE, Uanataca, etc.) para obtener un nuevo certificado.</li>
                          <li>No uses este certificado para firmar documentos: las firmas generadas con él no son legalmente válidas.</li>
                          <li>Si sospechas que el certificado fue comprometido, repórtalo a tu entidad certificadora.</li>
                        </>
                      )}
                      {data.caducado && !data.revocado && (
                        <>
                          <li>Renueva tu certificado digital. Puedes hacerlo en línea o presencialmente con tu entidad certificadora.</li>
                          <li>Las firmas generadas con un certificado caducado pueden no ser reconocidas por entidades públicas.</li>
                        </>
                      )}
                    </ul>
                  </div>
                )}

                {/* Datos del titular */}
                <motion.div
                  initial={{ opacity: 0 }} animate={{ opacity: 1 }} transition={{ delay: 0.1 }}
                  className="bg-white rounded-2xl border border-slate-200 shadow-sm p-6"
                >
                  <h2 className="text-xs font-semibold text-slate-600 uppercase tracking-wide mb-4">Datos del titular</h2>
                  <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-8 gap-y-4">
                    <div>
                      <dt className="text-xs font-medium text-slate-600">Nombre completo</dt>
                      <dd className="text-sm font-semibold text-slate-800 mt-0.5">{data.nombre} {data.apellido}</dd>
                    </div>
                    <div>
                      <dt className="text-xs font-medium text-slate-600">Documento de identidad</dt>
                      <dd className="text-sm font-semibold text-slate-800 mt-0.5">
                        <CedulaMask cedula={data.cedula} prefix="" />
                      </dd>
                    </div>
                    {([
                      ["Cargo",        data.cargo       || "—"],
                      ["Institución",  data.institucion || "—"],
                      ["Válido desde", data.validoDesde],
                      ["Válido hasta", data.validoHasta],
                    ] as [string, string][]).map(([k, v]) => (
                      <div key={k}>
                        <dt className="text-xs font-medium text-slate-600">{k}</dt>
                        <dd className="text-sm font-semibold text-slate-800 mt-0.5">{v}</dd>
                      </div>
                    ))}
                  </dl>
                </motion.div>

                {/* Entidad emisora */}
                <motion.div
                  initial={{ opacity: 0 }} animate={{ opacity: 1 }} transition={{ delay: 0.15 }}
                  className="bg-white rounded-2xl border border-slate-200 shadow-sm px-5 py-4"
                >
                  <p className="text-xs font-medium text-slate-600 mb-1">Entidad certificadora emisora</p>
                  <p className="text-xs font-mono text-slate-700 break-all leading-relaxed">{data.emisor}</p>
                </motion.div>

                {/* Nota sobre OCSP en resultados */}
                <p className="text-xs text-slate-600 text-center">
                  Estado consultado a la entidad certificadora · {new Date().toLocaleString("es-EC", { dateStyle: "short", timeStyle: "short" })}
                </p>
              </motion.div>
            );
          })()}
        </AnimatePresence>
      </div>
    </div>
  );
}
