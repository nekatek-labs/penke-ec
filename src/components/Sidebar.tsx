import { NavLink } from "react-router-dom";
import {
  PenLine, ShieldCheck, BadgeCheck, Home, RefreshCw, History,
  Keyboard, Monitor, Sun, Moon, Plug, UserCheck,
} from "lucide-react";
import { useTheme, type Tema } from "../hooks/useTheme";
import logoBlanco from "../assets/penke-logo-blanco.svg";

const GRUPOS = [
  {
    titulo: "Documentos",
    items: [
      { to: "/firmar",    Icon: PenLine,     label: "Firmar PDF" },
      { to: "/verificar", Icon: ShieldCheck, label: "Verificar firmas" },
      { to: "/historial", Icon: History,     label: "Historial" },
    ],
  },
  {
    titulo: "Firma y certificados",
    items: [
      { to: "/perfiles",  Icon: UserCheck,   label: "Perfiles de firma" },
      { to: "/validar",   Icon: BadgeCheck,  label: "Revisar certificado" },
    ],
  },
  {
    titulo: "Integraciones",
    items: [
      { to: "/ia",        Icon: Plug,        label: "Conectar con tu IA" },
    ],
  },
] as const;

const APP_VERSION = __APP_VERSION__;

const TEMAS: { value: Tema; label: string; Icon: typeof Sun }[] = [
  { value: "sistema", label: "Sistema", Icon: Monitor },
  { value: "claro",   label: "Claro",   Icon: Sun },
  { value: "oscuro",  label: "Oscuro",  Icon: Moon },
];

export function Sidebar({
  onCheckUpdates,
  onShowShortcuts,
}: {
  onCheckUpdates: () => void;
  onShowShortcuts: () => void;
}) {
  const { tema, setTema } = useTheme();

  const navItemClass = ({ isActive }: { isActive: boolean }) =>
    [
      "flex items-center gap-3 px-3.5 py-2.5 rounded-lg text-sm font-medium transition-colors",
      isActive
        ? "bg-blue-600 text-white shadow-sm"
        : "text-slate-200 hover:bg-white/10 hover:text-white",
    ].join(" ");

  return (
    <aside
      data-fixed-palette
      className="sticky top-0 flex h-screen max-h-screen flex-col w-56 lg:w-60 bg-[#0f172a] text-white flex-shrink-0 overflow-hidden"
    >
      <div className="px-5 py-3.5 border-b border-white/10 flex items-center justify-between gap-2">
        <img src={logoBlanco} alt="Penké" className="w-28" />
        <span className="text-xs text-slate-400 tabular-nums">v{APP_VERSION}</span>
      </div>

      <nav aria-label="Navegación principal" className="min-h-0 flex-1 overflow-y-auto px-3 py-3 space-y-4">
        {/* Acceso discreto a Inicio encima de los grupos */}
        <div>
          <NavLink to="/" end className={navItemClass}>
            <Home size={17} strokeWidth={2} aria-hidden />
            <span>Inicio</span>
          </NavLink>
        </div>

        {GRUPOS.map((grupo) => (
          <div key={grupo.titulo} className="space-y-1">
            <p className="px-3.5 text-[11px] font-semibold uppercase tracking-wider text-slate-400 select-none">
              {grupo.titulo}
            </p>
            {grupo.items.map(({ to, Icon, label }) => (
              <NavLink key={to} to={to} className={navItemClass}>
                <Icon size={17} strokeWidth={2} aria-hidden />
                <span>{label}</span>
              </NavLink>
            ))}
          </div>
        ))}
      </nav>

      <div className="px-4 py-3 border-t border-white/10 space-y-2">
        <p className="px-1 text-[11px] font-semibold uppercase tracking-wider text-slate-400 select-none">
          Ajustes y ayuda
        </p>
        <div role="radiogroup" aria-label="Apariencia" className="grid grid-cols-3 gap-1 p-1 rounded-lg bg-white/5">
          {TEMAS.map(({ value, label, Icon }) => (
            <button
              key={value}
              type="button"
              role="radio"
              aria-checked={tema === value}
              onClick={() => setTema(value)}
              title={`Apariencia: ${label}`}
              className={[
                "flex flex-col items-center gap-0.5 py-1.5 rounded-md text-xs font-medium transition-colors cursor-pointer",
                tema === value ? "bg-white/15 text-white" : "text-slate-300 hover:text-white hover:bg-white/10",
              ].join(" ")}
            >
              <Icon size={14} aria-hidden /> {label}
            </button>
          ))}
        </div>
        <div className="space-y-0.5">
          <button
            type="button"
            onClick={onShowShortcuts}
            className="px-2 py-1.5 rounded-md flex w-full items-center gap-2 text-xs font-medium text-slate-200 transition-colors hover:text-white hover:bg-white/10 cursor-pointer"
          >
            <Keyboard size={14} aria-hidden /> Atajos de teclado
            <kbd className="ml-auto px-1.5 py-0.5 rounded border border-white/25 text-[11px] text-slate-300 font-mono">
              F1
            </kbd>
          </button>
          <button
            type="button"
            onClick={onCheckUpdates}
            className="px-2 py-1.5 rounded-md flex w-full items-center gap-2 text-xs font-medium text-slate-200 transition-colors hover:text-white hover:bg-white/10 cursor-pointer"
          >
            <RefreshCw size={14} aria-hidden /> Buscar actualizaciones
          </button>
        </div>
        <p className="px-1 pt-0.5 text-[11px] text-slate-400 leading-snug">
          Compatible con entidades certificadoras acreditadas en Ecuador
        </p>
      </div>
    </aside>
  );
}
