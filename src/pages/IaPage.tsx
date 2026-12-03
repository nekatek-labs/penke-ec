import { useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { Check, Copy, Lock, Plug, RefreshCw } from "lucide-react";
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
  "claude-desktop": "Cierra Claude Desktop por completo (también desde la bandeja) y vuelve a abrirlo.",
  "claude-code": "Abre una sesión nueva de Claude Code.",
  codex: "Abre una sesión nueva de Codex (terminal, editor o app).",
  cursor: "Reinicia Cursor o recarga los servidores MCP en sus ajustes.",
};

function BotonCopiar({ texto, etiqueta }: { texto: string; etiqueta: string }) {
  const [copiado, setCopiado] = useState(false);
  return (
    <button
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
      className="inline-flex items-center gap-1.5 h-8 px-2.5 rounded-lg text-xs font-medium text-slate-700 hover:text-blue-700 hover:bg-blue-50"
    >
      {copiado ? <Check size={14} aria-hidden /> : <Copy size={14} aria-hidden />}
      {copiado ? "Copiado" : "Copiar"}
    </button>
  );
}

/** Registra el servidor MCP de Penké en las IA instaladas en este equipo. */
export function IaPage() {
  const [config, setConfig] = useState<Configuracion | null>(null);
  const [error, setError] = useState("");
  const [ocupado, setOcupado] = useState<string | null>(null);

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
      toast(conectar ? `Penké quedó conectado a ${c.nombre}. ${REINICIO[c.id]}` : `Penké se quitó de ${c.nombre}.`, "success");
    } catch (e) {
      toast(String(e), "error");
    } finally {
      setOcupado(null);
    }
  }

  return (
    <div className="max-w-2xl mx-auto space-y-6">
      <div>
        <h1 className="text-2xl font-bold text-slate-800">Conectar con tu IA</h1>
        <p className="text-sm text-slate-600 mt-1">
          Firma PDF desde Claude, Codex, Cursor u otra IA compatible con MCP. La IA encuentra dónde va la firma, te
          muestra la página y te pregunta dónde firmar. Para firmar, Penké abre su propia ventana.
        </p>
      </div>

      <div className="flex items-start gap-3 rounded-2xl border border-emerald-200 bg-emerald-50 px-4 py-3">
        <Lock size={16} className="mt-0.5 text-emerald-700 flex-shrink-0" aria-hidden />
        <p className="text-sm text-emerald-900">
          La contraseña de tu certificado la escribes tú en la ventana de Penké, en esta computadora.
          La IA no la ve ni puede firmar sin que confirmes.
        </p>
      </div>
      <p className="-mt-3 text-xs text-slate-600">
        Lo que sí recibe tu IA: la imagen de la página que se va a firmar y el texto junto a los lugares de firma,
        para mostrártelos. Si el documento es confidencial, tenlo en cuenta según las condiciones de tu proveedor de IA.
      </p>

      {error && <p className="text-sm text-red-700">{error}</p>}

      <section className="bg-white rounded-2xl border border-slate-200 divide-y divide-slate-100 overflow-hidden">
        {config === null && !error && <p className="px-5 py-4 text-sm text-slate-600">Buscando programas…</p>}
        {config?.clientes.map((c) => (
          <div key={c.id} className="flex items-center gap-4 px-5 py-4">
            <div className="w-9 h-9 rounded-xl bg-slate-100 flex items-center justify-center flex-shrink-0">
              <Plug size={17} className="text-slate-600" aria-hidden />
            </div>
            <div className="flex-1 min-w-0">
              <p className="text-sm font-semibold text-slate-800">{c.nombre}</p>
              <p className="text-xs text-slate-600">
                {!c.instalado ? "No está instalado en esta computadora"
                  : c.conectado ? "Conectado a esta versión de Penké"
                  : "Sin conectar"}
              </p>
            </div>
            {c.instalado && (c.conectado ? (
              <div className="flex items-center gap-2">
                <span className="inline-flex items-center gap-1 h-7 px-2.5 rounded-full bg-emerald-50 text-emerald-700 text-xs font-semibold">
                  <Check size={13} aria-hidden /> Listo
                </span>
                <button disabled={ocupado === c.id} onClick={() => cambiar(c, false)}
                  className="h-9 px-3 rounded-lg text-sm font-medium text-slate-600 hover:text-red-700 hover:bg-red-50 disabled:opacity-50">
                  Quitar
                </button>
              </div>
            ) : (
              <button disabled={ocupado === c.id} onClick={() => cambiar(c, true)}
                className="h-9 px-4 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-sm font-semibold disabled:opacity-50">
                {ocupado === c.id ? "Conectando…" : "Conectar"}
              </button>
            ))}
          </div>
        ))}
      </section>
      <button onClick={() => void cargar()}
        className="-mt-3 inline-flex items-center gap-1.5 text-xs font-medium text-slate-600 hover:text-blue-700">
        <RefreshCw size={13} aria-hidden /> Volver a buscar
      </button>

      <section className="rounded-2xl border border-slate-200 bg-slate-50 px-5 py-4">
        <h2 className="text-sm font-semibold text-slate-800">¿Y ChatGPT?</h2>
        <p className="text-sm text-slate-600 mt-1">
          La app de ChatGPT solo acepta conectores en internet, y Penké firma en tu computadora para que tu
          certificado no salga de ella. Si usas OpenAI, conecta Codex: funciona en la terminal, en tu editor y en
          su app, con tu misma cuenta de ChatGPT.
        </p>
      </section>

      <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-3">
        <h2 className="text-base font-semibold text-slate-800">Cómo se usa</h2>
        <ol className="text-sm text-slate-700 space-y-2 list-decimal pl-5">
          <li>Conecta tu IA arriba y reiníciala.</li>
          <li>Pídele algo como: <span className="font-medium text-slate-900">«Firma con Penké el PDF C:\Users\…\contrato.pdf»</span>.</li>
          <li>Te mostrará la página con los lugares de firma numerados. Dile cuál prefieres.</li>
          <li>Se abre la ventana de Penké: elige tu certificado, escribe la contraseña y confirma.</li>
        </ol>
        <p className="text-xs text-slate-600">
          El PDF firmado queda en la carpeta «Penké Firmas», junto al original. El original no se modifica.
        </p>
      </section>

      {config && (
        <section className="bg-white rounded-2xl border border-slate-200 p-5 space-y-4">
          <div>
            <h2 className="text-base font-semibold text-slate-800">Otra IA o configuración a mano</h2>
            <p className="text-sm text-slate-600 mt-1">Pega esto en la sección «mcpServers» de tu cliente MCP.</p>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50">
            <div className="flex items-center justify-between px-3 pt-2">
              <span className="text-xs font-medium text-slate-600">JSON</span>
              <BotonCopiar texto={config.json} etiqueta="Copiar configuración JSON" />
            </div>
            <pre className="px-3 pb-3 text-xs text-slate-800 overflow-x-auto whitespace-pre">{config.json}</pre>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50">
            <div className="flex items-center justify-between px-3 pt-2">
              <span className="text-xs font-medium text-slate-600">Claude Code (terminal)</span>
              <BotonCopiar texto={config.claude_code} etiqueta="Copiar comando de Claude Code" />
            </div>
            <pre className="px-3 pb-3 text-xs text-slate-800 overflow-x-auto whitespace-pre">{config.claude_code}</pre>
          </div>
          <div className="rounded-xl border border-slate-200 bg-slate-50">
            <div className="flex items-center justify-between px-3 pt-2">
              <span className="text-xs font-medium text-slate-600">Codex (~/.codex/config.toml)</span>
              <BotonCopiar texto={config.toml} etiqueta="Copiar configuración de Codex" />
            </div>
            <pre className="px-3 pb-3 text-xs text-slate-800 overflow-x-auto whitespace-pre">{config.toml}</pre>
          </div>        </section>
      )}
    </div>
  );
}
