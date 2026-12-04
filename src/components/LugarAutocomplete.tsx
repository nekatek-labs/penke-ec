import { useState, useRef, useEffect, useCallback, useId } from "react";
import { MapPin, X } from "lucide-react";
import { LUGARES_EC } from "../data/ecuador-geo";

interface Props {
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
  className?: string;
}

const MAX_SUGGESTIONS = 8;

export function LugarAutocomplete({ value, onChange, placeholder = "Ej. Cuenca, Azuay", className }: Props) {
  const [query,    setQuery]    = useState(value);
  const [open,     setOpen]     = useState(false);
  const [cursor,   setCursor]   = useState(-1);
  const listboxId  = useId();
  const inputRef   = useRef<HTMLInputElement>(null);
  const listRef    = useRef<HTMLUListElement>(null);
  const wrapperRef = useRef<HTMLDivElement>(null);

  useEffect(() => { setQuery(value); }, [value]);

  const suggestions = useCallback((): string[] => {
    if (query.trim().length < 2) return [];
    const q = query.toLowerCase();
    return LUGARES_EC.filter((l) => l.toLowerCase().includes(q)).slice(0, MAX_SUGGESTIONS);
  }, [query]);

  const items = suggestions();

  function select(item: string) {
    setQuery(item);
    onChange(item);
    setOpen(false);
    setCursor(-1);
    inputRef.current?.blur();
  }

  function handleInput(v: string) {
    setQuery(v);
    onChange(v);
    setCursor(-1);
    setOpen(true);
  }

  function handleKeyDown(e: React.KeyboardEvent) {
    if (!open || items.length === 0) return;
    if (e.key === "ArrowDown") {
      e.preventDefault();
      setCursor((c) => Math.min(c + 1, items.length - 1));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setCursor((c) => Math.max(c - 1, 0));
    } else if (e.key === "Enter" && cursor >= 0) {
      e.preventDefault();
      select(items[cursor]);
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
      if (wrapperRef.current && !wrapperRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    }
    document.addEventListener("mousedown", handler);
    return () => document.removeEventListener("mousedown", handler);
  }, []);

  const showDropdown = open && items.length > 0;

  return (
    <div ref={wrapperRef} className={`relative ${className ?? ""}`}>
      <div className="relative">
        <MapPin size={14} className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-500 pointer-events-none" aria-hidden />
        <input
          ref={inputRef}
          type="text"
          role="combobox"
          aria-label="Localización"
          aria-expanded={showDropdown}
          aria-controls={showDropdown ? listboxId : undefined}
          aria-autocomplete="list"
          value={query}
          onChange={(e) => handleInput(e.target.value)}
          onFocus={() => setOpen(true)}
          onKeyDown={handleKeyDown}
          placeholder={placeholder}
          autoComplete="off"
          className="w-full pl-9 pr-9 rounded-lg border border-slate-300 py-2.5 text-sm text-slate-800 placeholder:text-slate-500 focus:outline-none focus:ring-2 focus:ring-blue-500 transition-shadow bg-white"
        />
        {query && (
          <button
            type="button"
            aria-label="Borrar localización"
            title="Borrar localización"
            onClick={() => { setQuery(""); onChange(""); inputRef.current?.focus(); }}
            className="absolute right-1 top-1/2 -translate-y-1/2 w-7 h-7 rounded-md flex items-center justify-center text-slate-500 hover:text-slate-800 hover:bg-slate-100 transition-colors cursor-pointer"
          >
            <X size={14} aria-hidden />
          </button>
        )}
      </div>

      {showDropdown && (
        <ul
          id={listboxId}
          ref={listRef}
          role="listbox"
          aria-label="Localización"
          className="absolute z-50 mt-1 w-full bg-white border border-slate-200 rounded-xl shadow-lg overflow-y-auto max-h-52 py-1"
        >
          {items.map((item, i) => {
            const parts = item.split(", ");
            return (
              <li
                key={item}
                role="option"
                aria-selected={i === cursor}
                onMouseDown={(e) => { e.preventDefault(); select(item); }}
                className={[
                  "w-full text-left px-3.5 py-2 flex items-baseline gap-2 transition-colors cursor-pointer",
                  i === cursor ? "bg-blue-50" : "hover:bg-slate-50",
                ].join(" ")}
              >
                <span className="text-sm font-medium text-slate-800 shrink-0">{parts[0]}</span>
                {parts.length > 1 && (
                  <span className="text-xs text-slate-600 truncate">
                    {parts.slice(1).join(", ")}
                  </span>
                )}
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
