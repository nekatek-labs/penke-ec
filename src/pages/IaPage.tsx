import { useEffect, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { Check, Copy, Lock, Plug, RefreshCw, Sparkles, ShieldAlert } from "lucide-react";
import { Collapsible } from "../components/Collapsible";
import { toast } from "../components/Toast";

type Cliente = {
  id: "claude-desktop" | "claude-code" | "codex" | "cursor";
  nombre: string;
  instalado: boolean;
  conectado: boolean;
  archivos: string[];
};

type Configuracion = {
  json: string;
  claude_code: string;
  codex: string;
  toml: string;
  clientes: Cliente[];
};

const REINICIO: Record<Cliente["id"], string> = {
  "claude-desktop": "Cierra Claude Desktop por completo (también desde la bandeja del sistema) y vuelve a abrirlo.",
  "claude-code": "Abre una sesión nueva de Claude Code.",
  codex: "Abre una sesión nueva de Codex (terminal, editor o app).",
  cursor: "Reinicia Cursor o recarga los servidores MCP en sus ajustes.",
};

const EJEMPLO_PRUEBA = "Firma con Penké el PDF C:\\Ruta\\a\\mi-documento.pdf";

function BotonCopiar({ texto, etiqueta, rotulo = "Copiar" }: { texto: string; etiqueta: string; rotulo?: string }) {
  const [copiado, setCopiado] = useState(false);
  return (
    <button
      type="button"
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(texto);
          setCopiado(true);
          setTimeout(() => setCopiado(false), 1800);
        } catch {
          toast("No se pudo copiar.", "error");
        }
      }}
      aria-label={etiqueta}
      className="inline-flex items-center gap-1.5 h-8 px-2.5 rounded-lg text-xs font-semibold text-blue-700 hover:text-blue-900 hover:bg-blue-50 transition-colors cursor-pointer"
    >
      {copiado ? <Check size={14} aria-hidden /> : <Copy size={14} aria-hidden />}
      {copiado ? "Copiado" : rotulo}
    </button>
  );
}

/** Registra el servidor MCP de Penké en las IA instaladas en este equipo. */
export function IaPage() {
  const [config, setConfig] = useState<Configuracion | null>(null);
  const [error, setError] = useState("");
  const [ocupado, setOcupado] = useState<string | null>(null);
  const [recienConectado, setRecienConectado] = useState<Cliente["id"] | null>(null);
  const [verAlcance, setVerAlcance] = useState(false);
  const alcanceRef = useRef<HTMLDivElement>(null);

  async function cargar() {
    try {
      setConfig(await invoke<Configuracion>("mcp_configuracion"));
      setError("");
    } catch (e) {
      setError(String(e));
    }
  }

  useEffect(() => { void cargar(); }, []);

  async function cambiar(c: Cliente, conectar: boolean) {
    setOcupado(c.id);
    try {
      setConfig(await invoke<Configuracion>(conectar ? "mcp_conectar" : "mcp_desconectar", { cliente: c.id }));
      if (conectar) {
        setRecienConectado(c.id);
        toast(`Penké quedó conectado a ${c.nombre}.`, "success");
      } else {
        if (recienConectado === c.id) setRecienConectado(null);
        toast(`Penké se desconectó de ${c.nombre}.`, "info");
      }
    } catch (e) {
      toast(String(e), "error");
    } finally {
      setOcupado(null);
    }
  }

  function mostrarDetallesPrivacidad() {
    setVerAlcance(true);
    requestAnimationFrame(() => {
      alcanceRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
    });
  }

  const conectados = config?.clientes.filter((c) => c.conectado) ?? [];
  const clienteDestacado = config?.clientes.find((c) => c.id === recienConectado && c.conectado) ?? conectados[0] ?? null;

  return (
    <div className="max-w-2xl mx-auto space-y-5">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">Conectar con tu IA</h1>
        <p className="text-sm text-slate-600 mt-1">
          Pídele a Claude, Codex o Cursor que prepare la firma de un PDF. La contraseña siempre la escribes tú en la ventana local de Penké.
        </p>
      </div>

      {error && (
        <div role="alert" className="rounded-xl border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-800">
          {error}
        </div>
      )}

      {/* 1. Tarjetas con estado y aviso de privacidad junto a cada acción Conectar (D15 + D16) */}
      <section aria-label="Asistentes compatibles" className="bg-white rounded-2xl border border-slate-200 divide-y divide-slate-100 overflow-hidden shadow-sm">
        {config === null && !error && (
          <p className="px-5 py-4 text-sm text-slate-600">Detectando asistentes instalados en este equipo…</p>
        )}
        {config?.clientes.map((c) => (
          <div key={c.id} className="px-5 py-4 space-y-2.5">
            <div className="flex items-center gap-4 flex-wrap">
              <div className="w-9 h-9 rounded-xl bg-slate-100 flex items-center justify-center flex-shrink-0">
                <Plug size={17} className="text-slate-700" aria-hidden />
              </div>
              <div className="flex-1 min-w-0">
                <p className="text-sm font-semibold text-slate-800">{c.nombre}</p>
                <p className="text-xs text-slate-600">
                  {!c.instalado
                    ? "No detectado en esta computadora"
                    : c.conectado
                    ? "Conectado a esta versión de Penké"
                    : "Instalado · sin conectar"}
                </p>
              </div>
              {c.instalado && (c.conectado ? (
                <div className="flex items-center gap-2">
                  <span className="inline-flex items-center gap-1 h-7 px-2.5 rounded-full bg-emerald-50 border border-emerald-200 text-emerald-800 text-xs font-semibold">
                    <Check size={13} aria-hidden /> Conectado
                  </span>
                  <button
                    type="button"
                    disabled={ocupado === c.id}
                    onClick={() => cambiar(c, false)}
                    className="h-9 px-3 rounded-lg text-xs font-medium text-slate-700 hover:text-red-700 hover:bg-red-50 disabled:opacity-50 cursor-pointer"
                  >
                    Desconectar
                  </button>
                </div>
              ) : (
                <button
                  type="button"
                  disabled={ocupado === c.id}
                  onClick={() => cambiar(c, true)}
                  className="h-9 px-4 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold disabled:opacity-50 cursor-pointer"
                >
                  {ocupado === c.id ? "Conectando…" : "Conectar"}
                </button>
              ))}
            </div>

            {/* Aviso breve y claro junto a cada acción Conectar (D16) */}
            {c.instalado && !c.conectado && (
              <div className="pl-13 flex items-start gap-2 text-xs text-slate-600">
                <ShieldAlert size={14} className="text-amber-600 flex-shrink-0 mt-0.5" aria-hidden />
                <p>
                  La IA recibirá imagen y texto del documento que le pidas analizar; tu clave nunca sale de Penké.{" "}
                  <button
                    type="button"
                    onClick={mostrarDetallesPrivacidad}
                    className="font-semibold text-blue-700 hover:underline cursor-pointer"
                  >
                    Ver detalles
                  </button>
                </p>
              </div>
            )}
          </div>
        ))}
      </section>

      <div className="flex items-center justify-between gap-3">
        <button
          type="button"
          onClick={() => void cargar()}
          className="inline-flex items-center gap-1.5 text-xs font-medium text-slate-600 hover:text-blue-700 cursor-pointer"
        >
          <RefreshCw size={13} aria-hidden /> Volver a detectar programas
        </button>
      </div>

      {/* 2. Siguiente paso y prueba de funcionamiento tras conectar (D15) */}
      {clienteDestacado && (
        <section className="rounded-2xl border border-blue-200 bg-blue-50/70 p-5 space-y-3">
          <div className="flex items-start gap-2.5">
            <Sparkles size={18} className="text-blue-700 flex-shrink-0 mt-0.5" aria-hidden />
            <div>
              <h2 className="text-sm font-bold text-slate-900">
                Siguiente paso para probar en {clienteDestacado.nombre}
              </h2>
              <p className="text-xs text-slate-700 mt-0.5">
                1. {REINICIO[clienteDestacado.id]}
              </p>
              <p className="text-xs text-slate-700 mt-1">
                2. Envíale esta instrucción cambiando la ruta por la de un PDF de prueba:
              </p>
            </div>
          </div>
          <div className="flex items-center justify-between gap-2 rounded-xl border border-blue-200 bg-white px-3.5 py-2">
            <code className="text-xs font-mono text-slate-800 truncate">{EJEMPLO_PRUEBA}</code>
            <BotonCopiar texto={EJEMPLO_PRUEBA} etiqueta="Copiar mensaje de prueba para la IA" rotulo="Copiar prueba" />
          </div>
        </section>
      )}

      {/* 3. Privacidad y alcance detallados (D16) */}
      <div ref={alcanceRef}>
        <Collapsible
          key={verAlcance ? "alcance-open" : "alcance-closed"}
          defaultOpen={verAlcance}
          label="Privacidad: qué recibe la IA y qué permanece en tu computadora"
        >
          <div className="space-y-3 text-sm text-slate-700">
            <div className="flex items-start gap-2.5 rounded-xl border border-emerald-200 bg-emerald-50 px-3.5 py-3">
              <Lock size={16} className="mt-0.5 text-emerald-700 flex-shrink-0" aria-hidden />
              <p className="text-xs sm:text-sm text-emerald-950">
                <strong>Nunca sale de Penké:</strong> tu archivo <code className="font-mono">.p12</code> / token USB, tu clave privada y tu contraseña. La IA no puede firmar ningún documento sin que tú escribas la contraseña y confirmes en la ventana de Penké.
              </p>
            </div>
            <p className="text-xs sm:text-sm text-slate-700 leading-relaxed">
              <strong>Lo que sí recibe tu proveedor de IA cuando le pides analizar un PDF:</strong> una imagen de la página donde se ubicará la firma y el texto cercano a los recuadros de firma, únicamente del archivo que tú le indiques. Si trabajas con documentos sujetos a reserva o secreto profesional, revisa las políticas de privacidad de tu proveedor de IA o firma directamente desde la sección «Firmar PDF».
            </p>
          </div>
        </Collapsible>
      </div>

      {/* 4. Cómo funciona y ChatGPT / Codex */}
      <Collapsible label="Cómo funciona paso a paso y uso con ChatGPT">
        <div className="space-y-4 text-sm text-slate-700">
          <ol className="space-y-1.5 list-decimal pl-5">
            <li>Conecta tu asistente en la lista superior y reinícialo una vez.</li>
            <li>Pídele: <span className="font-medium text-slate-900">«Firma con Penké el PDF C:\Users\…\contrato.pdf»</span>.</li>
            <li>La IA te mostrará la página con los lugares sugeridos numerados para que elijas cuál usar.</li>
            <li>Se abrirá la ventana local de Penké para confirmar el certificado e ingresar tu contraseña.</li>
          </ol>
          <div className="rounded-xl border border-slate-200 bg-slate-50 px-4 py-3">
            <p className="text-xs font-semibold text-slate-800">¿Por qué no aparece la app de escritorio de ChatGPT?</p>
            <p className="text-xs text-slate-600 mt-1 leading-relaxed">
              La app de ChatGPT solo admite conectores remotos en internet, mientras que Penké ejecuta el servidor MCP en tu computadora para proteger tu certificado. Si usas cuenta de OpenAI, conecta <strong>Codex</strong> (funciona con tu misma suscripción).
            </p>
          </div>
        </div>
      </Collapsible>

      {/* 5. Configuración manual plegada (D15) */}
      {config && (
        <Collapsible label="Configuración avanzada (otra IA o instalación manual)">
          <div className="space-y-3">
            <p className="text-xs text-slate-600">
              Si usas otro cliente compatible con MCP, copia el bloque correspondiente en su archivo de configuración:
            </p>
            <div className="rounded-xl border border-slate-200 bg-slate-50">
              <div className="flex items-center justify-between px-3 pt-2">
                <span className="text-xs font-semibold text-slate-700">JSON (mcpServers)</span>
                <BotonCopiar texto={config.json} etiqueta="Copiar configuración JSON" />
              </div>
              <pre className="px-3 pb-3 text-xs text-slate-800 overflow-x-auto whitespace-pre">{config.json}</pre>
            </div>
            <div className="rounded-xl border border-slate-200 bg-slate-50">
              <div className="flex items-center justify-between px-3 pt-2">
                <span className="text-xs font-semibold text-slate-700">Claude Code (terminal)</span>
                <BotonCopiar texto={config.claude_code} etiqueta="Copiar comando de Claude Code" />
              </div>
              <pre className="px-3 pb-3 text-xs text-slate-800 overflow-x-auto whitespace-pre">{config.claude_code}</pre>
            </div>
            <div className="rounded-xl border border-slate-200 bg-slate-50">
              <div className="flex items-center justify-between px-3 pt-2">
                <span className="text-xs font-semibold text-slate-700">Codex (~/.codex/config.toml)</span>
                <BotonCopiar texto={config.toml} etiqueta="Copiar configuración de Codex" />
              </div>
              <pre className="px-3 pb-3 text-xs text-slate-800 overflow-x-auto whitespace-pre">{config.toml}</pre>
            </div>
          </div>
        </Collapsible>
      )}
    </div>
  );
}
