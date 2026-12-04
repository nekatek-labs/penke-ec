/**
 * Enmascara un número de cédula o RUC dejando visibles únicamente los últimos
 * 4 caracteres por privacidad visual (capturas, videollamadas, equipos compartidos).
 */
export function maskCedula(cedula?: string | null): string {
  const clean = (cedula ?? "").trim();
  if (!clean) return "";
  if (clean.length <= 4) return clean;
  const visible = clean.slice(-4);
  const hiddenCount = Math.min(Math.max(clean.length - 4, 4), 9);
  return `${"•".repeat(hiddenCount)}${visible}`;
}
