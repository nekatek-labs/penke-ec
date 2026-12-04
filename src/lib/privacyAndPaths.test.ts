import { describe, expect, it } from "vitest";
import { maskCedula } from "./privacy";
import { isSameFolder, normalizeDisplayPath, resolveOutputFolderInfo } from "./paths";

describe("maskCedula (D02)", () => {
  it("oculta los dígitos iniciales y conserva los últimos 4", () => {
    expect(maskCedula("1104567890")).toBe("••••••7890");
    expect(maskCedula("1104567890001")).toBe("•••••••••0001");
  });

  it("maneja valores vacíos o cortos sin fallar", () => {
    expect(maskCedula("")).toBe("");
    expect(maskCedula(null)).toBe("");
    expect(maskCedula("1234")).toBe("1234");
  });
});

describe("paths y carpeta de destino (D03, D09)", () => {
  it("normaliza separadores mezclados para Windows", () => {
    expect(normalizeDisplayPath("C:\\Users\\Ana/Documents/Penké Firmas", true))
      .toBe("C:\\Users\\Ana\\Documents\\Penké Firmas");
    expect(normalizeDisplayPath("Documentos/Penké Firmas", true))
      .toBe("Documentos\\Penké Firmas");
  });

  it("detecta cuando carpetaBaseUsuario apunta a la carpeta Documentos predeterminada", () => {
    expect(isSameFolder("C:\\Users\\Ana\\Documents\\", "c:/users/ana/documents")).toBe(true);

    const defInfo = resolveOutputFolderInfo("C:\\Users\\Ana\\Documents", "C:\\Users\\Ana\\Documents", true);
    expect(defInfo.isCustom).toBe(false);
    expect(defInfo.displayPath).toBe("C:\\Users\\Ana\\Documents\\Penké Firmas");
  });

  it("marca carpeta personalizada solo cuando difiere de Documentos", () => {
    const customInfo = resolveOutputFolderInfo("D:\\Contratos/2026", "C:\\Users\\Ana\\Documents", true);
    expect(customInfo.isCustom).toBe(true);
    expect(customInfo.displayPath).toBe("D:\\Contratos\\2026\\Penké Firmas");

    const emptyInfo = resolveOutputFolderInfo(undefined, undefined, true);
    expect(emptyInfo.isCustom).toBe(false);
    expect(emptyInfo.displayPath).toBe("Documentos\\Penké Firmas");
  });
});
