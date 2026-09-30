import { NavLink } from "react-router-dom";
import { PenLine, ShieldCheck, BadgeCheck, Home, RefreshCw } from "lucide-react";
import imagotipoWhite from "../assets/penke-imagotipo-white.svg";

const links = [
  { to: "/",           Icon: Home,        label: "Inicio" },
  { to: "/firmar",     Icon: PenLine,     label: "Firmar PDF" },
  { to: "/verificar",  Icon: ShieldCheck, label: "Verificar PDF firmado" },
  { to: "/validar",    Icon: BadgeCheck,  label: "Revisar certificado" },
];

const APP_VERSION = __APP_VERSION__;

export function Sidebar({ onCheckUpdates }: { onCheckUpdates: () => void }) {
  return (
    <aside className="sticky top-0 flex h-screen max-h-screen flex-col w-56 lg:w-60 bg-[#0f172a] text-white flex-shrink-0 overflow-hidden">
      <div className="px-5 py-4 border-b border-white/10">
        <img src={imagotipoWhite} alt="Penké" className="w-40 mb-1.5" />
        <p className="text-xs text-slate-400">Versión {APP_VERSION}</p>
      </div>

      <nav aria-label="Secciones" className="min-h-0 flex-1 overflow-y-auto px-3 py-4 space-y-1">
        {links.map(({ to, Icon, label }) => (
          <NavLink key={to} to={to} end={to === "/"}
            className={({ isActive }) => [
              "flex items-center gap-3 px-4 py-3 rounded-lg text-sm font-medium transition-colors",
              isActive ? "bg-blue-600 text-white shadow-md" : "text-slate-300 hover:bg-white/10 hover:text-white",
            ].join(" ")}
          >
            <Icon size={18} strokeWidth={2} aria-hidden />
            {label}
          </NavLink>
        ))}
      </nav>

      <div className="px-5 py-4 border-t border-white/10">
        <button onClick={onCheckUpdates} className="mb-3 -mx-2 px-2 py-1.5 rounded-md flex items-center gap-2 text-xs font-medium text-slate-300 transition-colors hover:text-white hover:bg-white/10">
          <RefreshCw size={13} /> Buscar actualizaciones
        </button>
        <p className="text-xs text-slate-400 leading-relaxed">Compatible con los certificados de las entidades acreditadas en Ecuador</p>
      </div>
    </aside>
  );
}
