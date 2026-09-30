import { useEffect, useState } from "react";

export type Tema = "sistema" | "claro" | "oscuro";

const CLAVE = "penke.tema";
const media = () => window.matchMedia("(prefers-color-scheme: dark)");

function leer(): Tema {
  const v = localStorage.getItem(CLAVE);
  return v === "claro" || v === "oscuro" ? v : "sistema";
}

/** Aplica la clase .dark en <html>. */
function aplicar(tema: Tema) {
  const oscuro = tema === "oscuro" || (tema === "sistema" && media().matches);
  document.documentElement.classList.toggle("dark", oscuro);
}

/** Se llama en main.tsx antes de montar React, para no mostrar un destello claro. */
export function aplicarTemaInicial() {
  aplicar(leer());
}

/** Tema de la interfaz: sigue al sistema salvo que el usuario elija claro u oscuro. */
export function useTheme() {
  const [tema, setTemaState] = useState<Tema>(leer);

  useEffect(() => {
    aplicar(tema);
    if (tema !== "sistema") return;
    const mq = media();
    const onChange = () => aplicar("sistema");
    mq.addEventListener("change", onChange);
    return () => mq.removeEventListener("change", onChange);
  }, [tema]);

  function setTema(t: Tema) {
    localStorage.setItem(CLAVE, t);
    setTemaState(t);
  }

  return { tema, setTema };
}
