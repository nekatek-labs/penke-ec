import { forwardRef, useId, useState } from "react";
import { Eye, EyeOff, Lock } from "lucide-react";

interface Props {
  label: string;
  value: string;
  onChange: (value: string) => void;
  onEnter?: () => void;
  placeholder?: string;
  disabled?: boolean;
  /** Texto de ayuda permanente bajo el campo. */
  hint?: string;
  autoFocus?: boolean;
}

/** Campo de contraseña o PIN con etiqueta visible y opción de mostrar el texto. */
export const PasswordInput = forwardRef<HTMLInputElement, Props>(function PasswordInput(
  { label, value, onChange, onEnter, placeholder, disabled, hint, autoFocus }, ref,
) {
  const id = useId();
  const [visible, setVisible] = useState(false);
  return (
    <div>
      <label htmlFor={id} className="text-sm font-medium text-slate-700 mb-1.5 block">{label}</label>
      <div className="relative">
        <Lock size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-500 pointer-events-none" aria-hidden />
        <input
          ref={ref}
          id={id}
          type={visible ? "text" : "password"}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          onKeyDown={(e) => e.key === "Enter" && onEnter?.()}
          placeholder={placeholder}
          disabled={disabled}
          autoFocus={autoFocus}
          autoComplete="off"
          spellCheck={false}
          aria-describedby={hint ? `${id}-hint` : undefined}
          className="w-full h-11 pl-10 pr-12 rounded-xl border border-slate-300 bg-white text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500 focus:border-blue-500 disabled:opacity-50 disabled:cursor-not-allowed"
        />
        <button
          type="button"
          onClick={() => setVisible((v) => !v)}
          disabled={disabled}
          aria-label={visible ? "Ocultar" : "Mostrar"}
          aria-pressed={visible}
          className="absolute right-1 top-1/2 -translate-y-1/2 w-10 h-9 rounded-lg flex items-center justify-center text-slate-500 hover:text-slate-800 hover:bg-slate-100 cursor-pointer"
        >
          {visible ? <EyeOff size={16} aria-hidden /> : <Eye size={16} aria-hidden />}
        </button>
      </div>
      {hint && <p id={`${id}-hint`} className="text-xs text-slate-600 mt-1.5">{hint}</p>}
    </div>
  );
});
