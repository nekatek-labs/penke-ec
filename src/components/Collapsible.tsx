import { useId, useState, type ReactNode } from "react";
import { ChevronDown } from "lucide-react";

interface Props { label: string; children: ReactNode; defaultOpen?: boolean; }

export function Collapsible({ label, children, defaultOpen = false }: Props) {
  const [open, setOpen] = useState(defaultOpen);
  const id = useId();
  const panelId = `collapsible-panel-${id}`;
  const triggerId = `collapsible-trigger-${id}`;

  return (
    <div className="border border-slate-200 rounded-2xl overflow-hidden bg-white shadow-sm">
      <button
        type="button"
        id={triggerId}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen((o) => !o)}
        className="w-full flex items-center justify-between gap-3 px-5 py-3.5 bg-slate-50/80 hover:bg-slate-100 transition-colors text-left text-sm font-semibold text-slate-800 cursor-pointer"
      >
        <span className="min-w-0">{label}</span>
        <ChevronDown size={16} className={["transition-transform duration-200 text-slate-600 flex-shrink-0", open ? "rotate-180" : ""].join(" ")} aria-hidden />
      </button>
      {open && (
        <div
          id={panelId}
          role="region"
          aria-labelledby={triggerId}
          className="px-5 py-4 space-y-4 bg-white border-t border-slate-100"
        >
          {children}
        </div>
      )}
    </div>
  );
}
