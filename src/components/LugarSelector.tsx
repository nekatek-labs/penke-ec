import { useState, useRef, useEffect, useCallback, useId } from "react";
import { MapPin, X, ChevronDown } from "lucide-react";
import { LUGARES_EC } from "../data/ecuador-geo";

// Derivar provincias y cantones del dataset
const PROVINCIAS: string[] = Array.from(
  new Set(
    LUGARES_EC.map((l) => {
      const parts = l.split(", ");
      return parts[parts.length - 1];
    }),
  ),
).sort();

function cantonesDeProvinca(provincia: string): string[] {
  return Array.from(
    new Set(
      LUGARES_EC
        .filter((l) => l.endsWith(`, ${provincia}`))
        .map((l) => {
          const parts = l.split(", ");
          return parts.length >= 2 ? parts[parts.length - 2] : parts[0];
        }),
    ),
  ).sort();
}

interface Props {
  value: string; // "Cantón, Provincia"
  onChange: (value: string) => void;
  className?: string;
}

interface ComboProps {
  items: string[];
  value: string;
  onChange: (v: string) => void;
  placeholder: string;
  ariaLabel: string;
  clearLabel: string;
  disabled?: boolean;
  icon?: React.ReactNode;
}

function Combobox({
  items,
  value,
  onChange,
  placeholder,
  ariaLabel,
  clearLabel,
  disabled,
  icon,
}: ComboProps) {
  const [query, setQuery] = useState(value);
  const [open, setOpen] = useState(false);
  const [cursor, setCursor] = useState(-1);
  const listboxId = useId();
  const inputRef = useRef<HTMLInputElement>(null);
  const listRef = useRef<HTMLUListElement>(null);
  const wrapperRef = useRef<HTMLDivElement>(null);

  useEffect(() => { setQuery(value); }, [value]);

  const filtered = useCallback((): string[] => {
    if (!query.trim()) return items.slice(0, 10);
    const q = query.toLowerCase();
    return items.filter((i) => i.toLowerCase().includes(q)).slice(0, 10);
  }, [query, items]);

  const list = filtered();

  function select(item: string) {
    setQuery(item);
    onChange(item);
    setOpen(false);
    setCursor(-1);
    inputRef.current?.blur();
  }

  function clear() {
    setQuery("");
    onChange("");
    inputRef.current?.focus();
  }

  function handleKeyDown(e: React.KeyboardEvent) {
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setOpen(true);
      setCursor((c) => Math.min(c + 1, list.length - 1));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setCursor((c) => Math.max(c - 1, 0));
    } else if (e.key === "Enter" && cursor >= 0 && list[cursor]) {
      e.preventDefault();
      select(list[cursor]);
    } else if (e.key === "Escape") {
      setOpen(false);
    }
  }

  useEffect(() => {
    if (cursor >= 0 && listRef.current) {
      const li = listRef.current.children[cursor] as HTMLElement;
      li?.scrollIntoView({ block: "nearest" });
    }
  }, [cursor]);

  useEffect(() => {
    function handler(e: MouseEvent) {
      if (wrapperRef.current && !wrapperRef.current.contains(e.target as Node)) setOpen(false);
    }
    document.addEventListener("mousedown", handler);
    return () => document.removeEventListener("mousedown", handler);
  }, []);

  const showDropdown = open && list.length > 0 && !disabled;

  return (
    <div ref={wrapperRef} className="relative flex-1">
      <div className="relative">
        {icon && (
          <span className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-500 pointer-events-none" aria-hidden>
            {icon}
          </span>
        )}
        <input
          ref={inputRef}
          type="text"
          role="combobox"
          aria-label={ariaLabel}
          aria-expanded={showDropdown}
          aria-controls={showDropdown ? listboxId : undefined}
          aria-autocomplete="list"
          aria-activedescendant={showDropdown && cursor >= 0 ? `${listboxId}-opt-${cursor}` : undefined}
          value={query}
          disabled={disabled}
          onChange={(e) => {
            setQuery(e.target.value);
            onChange(e.target.value);
            setCursor(-1);
            setOpen(true);
          }}
          onFocus={() => setOpen(true)}
          onKeyDown={handleKeyDown}
          placeholder={placeholder}
          autoComplete="off"
          className={[
            "w-full rounded-lg border border-slate-300 py-2.5 text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500 transition-shadow bg-white",
            icon ? "pl-9" : "pl-3.5",
            query ? "pr-9" : "pr-8",
            disabled ? "opacity-50 cursor-not-allowed bg-slate-50" : "",
          ].join(" ")}
        />
        {query && !disabled && (
          <button
            type="button"
            onClick={clear}
            aria-label={clearLabel}
            title={clearLabel}
            className="absolute right-1 top-1/2 -translate-y-1/2 w-7 h-7 rounded-md flex items-center justify-center text-slate-500 hover:text-slate-800 hover:bg-slate-100 transition-colors cursor-pointer"
          >
            <X size={14} aria-hidden />
          </button>
        )}
        {!query && !disabled && (
          <ChevronDown size={14} className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 pointer-events-none" aria-hidden />
        )}
      </div>

      {showDropdown && (
        <ul
          id={listboxId}
          ref={listRef}
          role="listbox"
          aria-label={ariaLabel}
          className="absolute z-50 mt-1 w-full bg-white border border-slate-200 rounded-xl shadow-lg overflow-y-auto max-h-48 py-1"
        >
          {list.map((item, i) => (
            <li
              key={item}
              id={`${listboxId}-opt-${i}`}
              role="option"
              aria-selected={i === cursor}
              onMouseDown={(e) => {
                e.preventDefault();
                select(item);
              }}
              className={[
                "w-full text-left px-3.5 py-2 text-sm transition-colors cursor-pointer",
                i === cursor ? "bg-blue-50 text-blue-800 font-medium" : "hover:bg-slate-50 text-slate-800",
              ].join(" ")}
            >
              {item}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

export function LugarSelector({ value, onChange, className }: Props) {
  const parseValue = (v: string): [string, string] => {
    const idx = v.lastIndexOf(", ");
    if (idx === -1) return ["", v];
    return [v.slice(0, idx), v.slice(idx + 2)];
  };

  const [initCanton, initProv] = parseValue(value);
  const [provincia, setProvincia] = useState(initProv);
  const [canton, setCanton] = useState(initCanton);

  useEffect(() => {
    const [c, p] = parseValue(value);
    setProvincia(p);
    setCanton(c);
  }, [value]);

  const cantones = provincia ? cantonesDeProvinca(provincia) : [];

  function handleProvincia(p: string) {
    setProvincia(p);
    setCanton("");
    if (p) onChange(`${p}`);
    else onChange("");
  }

  function handleCanton(c: string) {
    setCanton(c);
    if (c && provincia) onChange(`${c}, ${provincia}`);
    else if (provincia) onChange(provincia);
    else onChange(c);
  }

  return (
    <div className={`flex gap-2 ${className ?? ""}`}>
      <Combobox
        items={PROVINCIAS}
        value={provincia}
        onChange={handleProvincia}
        placeholder="Provincia"
        ariaLabel="Provincia"
        clearLabel="Borrar provincia"
        icon={<MapPin size={14} />}
      />
      <Combobox
        items={cantones}
        value={canton}
        onChange={handleCanton}
        placeholder="Ciudad"
        ariaLabel="Ciudad"
        clearLabel="Borrar ciudad"
        disabled={!provincia}
      />
    </div>
  );
}
