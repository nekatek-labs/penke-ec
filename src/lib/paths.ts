/**
 * Normaliza separadores de ruta para presentar rutas coherentes en todas las
 * pantallas (en Windows siempre con "\").
 */
export function useBackslash(): boolean {
  if (typeof navigator !== "undefined" && /win/i.test(navigator.userAgent)) {
    return true;
  }
  return false;
}

export function normalizeDisplayPath(rawPath: string, forceWindows?: boolean): string {
  const trimmed = rawPath.trim();
  if (!trimmed) return "";
  const isWin = forceWindows ?? (useBackslash() || /^[A-Za-z]:/.test(trimmed) || trimmed.includes("\\"));
  if (isWin) {
    const isUnc = trimmed.startsWith("\\\\");
    const body = (isUnc ? trimmed.slice(2) : trimmed).replace(/[\\/]+/g, "\\");
    return isUnc ? `\\\\${body}` : body;
  }
  return trimmed.replace(/[\\/]+/g, "/");
}

function canonicalFolder(p?: string | null): string {
  if (!p) return "";
  return p.trim().replace(/[\\/]+/g, "/").replace(/\/+$/, "").toLowerCase();
}

export function isSameFolder(a?: string | null, b?: string | null): boolean {
  const ca = canonicalFolder(a);
  const cb = canonicalFolder(b);
  return Boolean(ca && cb && ca === cb);
}

/**
 * Calcula la ruta mostrada de salida ("...\Penké Firmas") y si realmente
 * corresponde a una carpeta personalizada elegida por el usuario (y no a la
 * carpeta Documentos predeterminada del sistema).
 */
export function resolveOutputFolderInfo(
  carpetaBaseUsuario?: string | null,
  defaultDocsFolder?: string | null,
  forceWindows?: boolean,
): { displayPath: string; isCustom: boolean } {
  const rawBase = (carpetaBaseUsuario ?? "").trim();
  if (!rawBase) {
    const base = (defaultDocsFolder ?? "").trim() || "Documentos";
    return {
      displayPath: normalizeDisplayPath(`${base}/Penké Firmas`, forceWindows),
      isCustom: false,
    };
  }

  const isDefaultAlias =
    canonicalFolder(rawBase) === "documentos" ||
    canonicalFolder(rawBase) === "documents" ||
    (defaultDocsFolder ? isSameFolder(rawBase, defaultDocsFolder) : false);

  return {
    displayPath: normalizeDisplayPath(`${rawBase}/Penké Firmas`, forceWindows),
    isCustom: !isDefaultAlias,
  };
}
