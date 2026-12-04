import { useState } from "react";
import { Eye, EyeOff } from "lucide-react";
import { maskCedula } from "../lib/privacy";

interface Props {
  cedula?: string | null;
  prefix?: string;
  className?: string;
  buttonClassName?: string;
}

/**
 * Muestra únicamente los últimos 4 dígitos del documento de identidad por defecto
 * y ofrece un control accesible para ver u ocultar el número completo cuando haga falta.
 */
export function CedulaMask({
  cedula,
  prefix = "CI ",
  className = "",
  buttonClassName = "",
}: Props) {
  const [revealed, setRevealed] = useState(false);
  const clean = (cedula ?? "").trim();
  if (!clean) return null;

  const canMask = clean.length > 4;
  const shown = revealed || !canMask ? clean : maskCedula(clean);

  return (
    <span className={`inline-flex items-center gap-1.5 flex-wrap ${className}`}>
      <span className="font-mono tabular-nums">
        {prefix}
        {shown}
      </span>
      {canMask && (
        <button
          type="button"
          onClick={(e) => {
            e.stopPropagation();
            setRevealed((r) => !r);
          }}
          aria-pressed={revealed}
          aria-label={revealed ? "Ocultar identidad completa" : "Ver identidad completa"}
          className={[
            "inline-flex items-center gap-1 px-1.5 py-0.5 rounded text-xs font-medium transition-colors cursor-pointer",
            buttonClassName || "text-blue-700 hover:text-blue-900 hover:bg-blue-50",
          ].join(" ")}
        >
          {revealed ? <EyeOff size={12} aria-hidden /> : <Eye size={12} aria-hidden />}
          <span>{revealed ? "Ocultar" : "Ver identidad completa"}</span>
        </button>
      )}
    </span>
  );
}
