#!/usr/bin/env node
/**
 * Notas de una versión, tomadas de su sección en CHANGELOG.md.
 *
 * Uso:
 *   node scripts/release-notes.mjs 1.0.13          → imprime las notas
 *   node scripts/release-notes.mjs v1.0.13 --github → además las escribe como
 *                                                    salida "body" del paso (GITHUB_OUTPUT)
 *
 * El repositorio es privado: el texto de la release no puede enlazar al
 * CHANGELOG, así que lleva las notas completas. Ese texto también llega al
 * actualizador de la app como "notes" de latest.json.
 */

import { appendFileSync, readFileSync } from "fs";

const version = (process.argv[2] ?? "").replace(/^v/, "");
if (!/^\d+\.\d+\.\d+$/.test(version)) {
  console.error("Uso: node scripts/release-notes.mjs <versión> [--github]");
  process.exit(1);
}

const changelog = readFileSync("CHANGELOG.md", "utf8").replace(/\r\n/g, "\n");
const lines = changelog.split("\n");
const start = lines.findIndex((l) => l.startsWith(`## [${version}]`));
let section = "";
if (start !== -1) {
  const end = lines.findIndex((l, i) => i > start && l.startsWith("## ["));
  section = lines.slice(start + 1, end === -1 ? undefined : end).join("\n").trim();
}
// El marcador que deja scripts/release.mjs no es una nota real
if (!section || section.startsWith("> Describe los cambios")) {
  section = "Mejoras y correcciones.";
}

const body = `${section}\n\nDescarga Penké en https://penke.nekateklabs.com/descargar`;

if (process.argv.includes("--github")) {
  const out = process.env.GITHUB_OUTPUT;
  if (!out) {
    console.error("GITHUB_OUTPUT no está definido");
    process.exit(1);
  }
  appendFileSync(out, `body<<PENKE_NOTES_EOF\n${body}\nPENKE_NOTES_EOF\n`);
}
console.log(body);
