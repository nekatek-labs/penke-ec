import React from "react";
import ReactDOM from "react-dom/client";
import "./index.css";
import App from "./App";
import { clearLegacyPasswords } from "./lib/secureStore";
import { aplicarTemaInicial } from "./hooks/useTheme";

// Migración única: elimina contraseñas en texto plano guardadas en localStorage
clearLegacyPasswords();
aplicarTemaInicial();

ReactDOM.createRoot(document.getElementById("root") as HTMLElement).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>,
);
