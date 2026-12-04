import { useEffect } from "react";
import { useNavigate } from "react-router-dom";
import { open } from "@tauri-apps/plugin-dialog";
import { Dialog } from "./ui";

export const SECCIONES = [
  { key: "1", to: "/",          label: "Inicio" },
  { key: "2", to: "/firmar",    label: "Firmar PDF" },
  { key: "3", to: "/verificar", label: "Verificar firmas" },
  { key: "4", to: "/historial", label: "Historial" },
  { key: "5", to: "/perfiles",  label: "Perfiles de firma" },
  { key: "6", to: "/validar",   label: "Revisar certificado" },
  { key: "7", to: "/ia",        label: "Conectar con tu IA" },
];

const ATAJOS: { teclas: string[]; accion: string }[] = [
  { teclas: ["Ctrl", "O"], accion: "Elegir un PDF y firmarlo" },
  ...SECCIONES.map((s) => ({ teclas: ["Alt", s.key], accion: `Ir a ${s.label}` })),
  { teclas: ["F1"], accion: "Mostrar estos atajos" },
  { teclas: ["Esc"], accion: "Cerrar ventanas y visores" },
];

function escribiendo(target: EventTarget | null) {
  const el = target as HTMLElement | null;
  return !!el && (el.isContentEditable || ["INPUT", "TEXTAREA", "SELECT"].includes(el.tagName));
}

/** Atajos globales de la aplicación y la ventana que los explica (F1). */
export function KeyboardShortcuts({ open: abierto, onOpenChange }: { open: boolean; onOpenChange: (v: boolean) => void }) {
  const navigate = useNavigate();

  useEffect(() => {
    async function onKey(e: KeyboardEvent) {
      if (e.key === "F1") {
        e.preventDefault();
        onOpenChange(true);
        return;
      }
      if (e.ctrlKey && !e.shiftKey && !e.altKey && e.key.toLowerCase() === "o") {
        e.preventDefault();
        const pdf = await open({ filters: [{ name: "PDF", extensions: ["pdf"] }], multiple: false }).catch(() => null);
        if (pdf && typeof pdf === "string") navigate("/firmar", { state: { doc: pdf } });
        return;
      }
      if (e.altKey && !e.ctrlKey && !escribiendo(e.target)) {
        const seccion = SECCIONES.find((s) => s.key === e.key);
        if (seccion) {
          e.preventDefault();
          navigate(seccion.to);
        }
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [navigate, onOpenChange]);

  return (
    <Dialog open={abierto} onClose={() => onOpenChange(false)} title="Atajos de teclado">
      <dl className="divide-y divide-slate-100">
        {ATAJOS.map(({ teclas, accion }) => (
          <div key={accion} className="flex items-center justify-between gap-6 py-2.5">
            <dt className="text-sm text-slate-800">{accion}</dt>
            <dd className="flex gap-1 flex-shrink-0">
              {teclas.map((t) => (
                <kbd key={t} className="min-w-7 px-2 py-0.5 rounded-md border border-slate-300 bg-slate-50 text-xs font-mono text-slate-800 text-center">
                  {t}
                </kbd>
              ))}
            </dd>
          </div>
        ))}
      </dl>
    </Dialog>
  );
}
