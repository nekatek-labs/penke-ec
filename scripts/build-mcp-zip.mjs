#!/usr/bin/env node
// Paquete suelto del MCP de Penké: el runtime Java embebido, el backend y un
// lanzador, para usar Penké desde una IA sin instalar la app.
// Requiere haber corrido antes build:backend y build:runtime.
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { join, resolve, dirname } from "node:path";
import { spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const raiz = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const version = JSON.parse(readFileSync(join(raiz, "package.json"), "utf8")).version;
const recursos = join(raiz, "src-tauri", "resources");
const jar = join(recursos, "penke-backend.jar");
const runtime = join(recursos, "runtime");
for (const p of [jar, runtime]) {
  if (!existsSync(p)) throw new Error(`Falta ${p}: corre antes npm run build:backend y npm run build:runtime.`);
}

const win = process.platform === "win32";
const so = { win32: "windows", darwin: "macos", linux: "linux" }[process.platform] ?? process.platform;
const nombre = `penke-mcp-${version}-${so}-${process.arch}`;
const salida = join(raiz, "dist-mcp");
const carpeta = join(salida, "penke-mcp");
rmSync(salida, { recursive: true, force: true });
mkdirSync(carpeta, { recursive: true });

cpSync(runtime, join(carpeta, "runtime"), { recursive: true });
cpSync(jar, join(carpeta, "penke-backend.jar"));

const clase = "com.nekateklabs.penke.mcp.McpMain";
if (win) {
  writeFileSync(join(carpeta, "penke-mcp.cmd"),
    `@"%~dp0runtime\\bin\\java.exe" -cp "%~dp0penke-backend.jar" ${clase} %*\r\n`);
} else {
  writeFileSync(join(carpeta, "penke-mcp.sh"),
    `#!/bin/sh\nd="$(cd "$(dirname "$0")" && pwd)"\nexec "$d/runtime/bin/java" -cp "$d/penke-backend.jar" ${clase} "$@"\n`,
    { mode: 0o755 });
}

const lanzador = win ? "penke-mcp.cmd" : "./penke-mcp.sh";
writeFileSync(join(carpeta, "LEEME.txt"), `Penké MCP ${version}
===================

Firma PDF con tu certificado (.p12/.pfx o token USB) desde una IA que use MCP:
Claude Desktop, Claude Code, Cursor y otras. La IA busca dónde va la firma, te
muestra la página y te pregunta; al firmar, Penké abre su propia ventana para
que confirmes y escribas la contraseña. La IA nunca ve tu contraseña.

1. Deja esta carpeta donde vaya a quedarse (por ejemplo, en Documentos).
2. En una terminal, dentro de esta carpeta, corre:

     ${lanzador} --config

   Muestra la configuración con las rutas de esta carpeta, lista para pegar
   en "mcpServers" de tu IA, y el comando para Claude Code.
3. Reinicia tu IA y pídele: "Firma con Penké el PDF <ruta del archivo>".

Si instalas la app Penké EC no necesitas este paquete: en la app, "Conectar con
tu IA" lo configura por ti.
`.replace(/\n/g, win ? "\r\n" : "\n"));

const zip = join(salida, `${nombre}.zip`);
const r = win
  ? spawnSync("powershell", ["-NoProfile", "-Command",
      `Compress-Archive -Path '${carpeta}' -DestinationPath '${zip}' -Force`], { stdio: "inherit" })
  : spawnSync("zip", ["-qr", zip, "penke-mcp"], { cwd: salida, stdio: "inherit" });
if (r.status !== 0) process.exit(r.status ?? 1);
console.log(`Paquete del MCP: ${zip}`);
