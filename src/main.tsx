import React from "react";
import ReactDOM from "react-dom/client";
import "./index.css";
import App from "./App";
import { clearLegacyPasswords } from "./lib/secureStore";
import { aplicarTemaInicial } from "./hooks/useTheme";

// Migración única: elimina contraseñas en texto plano guardadas en localStorage
clearLegacyPasswords();
aplicarTemaInicial();
document.documentElement.classList.add("tema-listo");

ReactDOM.createRoot(document.getElementById("root") as HTMLElement).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);

// El splash (index.html) dibuja la huella mientras arranca la app y se va cuando
// la animación termina. La animación empieza con el primer pintado de la ventana,
// no al abrirla, por eso se espera a que acabe y no a un tiempo fijo. Si algo la
// detiene, a los 4 s se quita igual.
const splash = document.getElementById("splash");
if (splash) {
  let quitado = false;
  const quitar = () => {
    if (quitado) return;
    quitado = true;
    splash.classList.add("fuera");
    window.setTimeout(() => splash.remove(), 320);
  };
  const animaciones = splash.getAnimations({ subtree: true });
  if (animaciones.length === 0) window.setTimeout(quitar, 300); // movimiento reducido
  else Promise.all(animaciones.map((a) => a.finished)).then(() => window.setTimeout(quitar, 150), quitar);
  window.setTimeout(quitar, 4000);
}
