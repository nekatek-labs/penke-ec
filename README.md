<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="./brand/master/penke-logo-blanco.svg" />
    <img src="./brand/master/penke-logo.svg" alt="Penké" width="320" />
  </picture>
</p>

<p align="center"><strong>Tu firma digital, auténtica.</strong></p>

<p align="center">
  <a href="https://github.com/nekatek-labs/penke-ec/actions/workflows/ci.yml"><img src="https://github.com/nekatek-labs/penke-ec/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/nekatek-labs/penke-ec/releases/latest"><img src="https://img.shields.io/github/v/release/nekatek-labs/penke-ec?display_name=tag&sort=semver" alt="Última versión" /></a>
  <img src="https://img.shields.io/badge/plataformas-Windows%20%7C%20macOS%20%7C%20Linux-2563eb" alt="Plataformas" />
  <img src="https://img.shields.io/badge/licencia-MIT-16a34a" alt="Licencia MIT" />
</p>

Penké es una aplicación de escritorio gratuita y de código abierto para firmar, verificar y validar documentos PDF con certificados de firma electrónica acreditados en Ecuador. Las firmas son PAdES estándar y se validan en FirmaEC y Adobe Acrobat. Todo pasa en tu computadora: tu certificado y tu contraseña no salen de ella, y no necesitas instalar Java ni nada más.

También puedes firmar desde el navegador en [penke.nekateklabs.com/firmar](https://penke.nekateklabs.com/firmar), o pedirle a tu IA (Claude, Codex o Cursor) que firme por ti.

> El nombre *Penké* se inspira en una expresión de la lengua Shuar asociada con lo auténtico y verdadero.

## Descargas

Siempre la versión más reciente, desde la página de Penké: **[penke.nekateklabs.com](https://penke.nekateklabs.com)**.

| Sistema | Paquete | Enlace |
|---|---|---|
| Windows 10 y 11 | `.exe` | [Descargar para Windows](https://penke.nekateklabs.com/descargar?os=windows) |
| macOS con Apple Silicon (M1 o más nuevo) | `.dmg` | [Descargar para macOS](https://penke.nekateklabs.com/descargar?os=mac) |
| macOS con procesador Intel | `.dmg` | [Descargar para Mac Intel](https://penke.nekateklabs.com/descargar?os=mac-intel) |
| Ubuntu, Debian y derivadas | `.deb` | [Descargar paquete DEB](https://penke.nekateklabs.com/descargar?os=deb) |
| Fedora, RHEL, openSUSE y derivadas | `.rpm` | [Descargar paquete RPM](https://penke.nekateklabs.com/descargar?os=rpm) |
| Penké desde tu IA, sin instalar la app (Windows) | `.zip` | [Descargar paquete MCP](https://penke.nekateklabs.com/descargar?os=mcp) |

El `.msi`, el `.AppImage` y los demás paquetes están en la [página de releases](https://github.com/nekatek-labs/penke-ec/releases), con el historial y las notas de cada versión.

### Actualizaciones desde la aplicación

Penké comprueba silenciosamente si existe una nueva versión unos segundos después de iniciar. Si encuentra una actualización, muestra la versión y sus notas de cambios antes de descargarla. También puedes usar **Buscar actualizaciones** en la barra lateral para comprobar manualmente.

La instalación requiere confirmación, descarga el paquete firmado y reinicia la aplicación. En Windows el instalador puede cerrar Penké durante el proceso; vuelve a abrirla cuando termine si no se inicia automáticamente.

## Funcionalidades

- Certificados `.p12` / `.pfx` y tokens USB de las entidades acreditadas en Ecuador.
- Visor PDF integrado: pones la firma con un clic y puedes achicarla hasta el 40 % si el espacio es pequeño.
- Sello con QR verificable en línea y la cédula enmascarada.
- Firma individual y firma en lote de varios documentos.
- Perfiles de firma guardados para no repetir la configuración.
- Contraseña protegida en el almacenamiento seguro del sistema.
- Verificación de PDF firmados y revisión de certificados (vigencia y revocación por OCSP o CRL).
- Historial de documentos firmados y carpeta de destino a elección.
- Tema claro y oscuro, atajos de teclado y actualizaciones automáticas firmadas.

## Firma desde tu IA (MCP)

Penké trae un servidor [MCP](https://modelcontextprotocol.io) para firmar desde Claude Desktop, Claude Code, Codex o Cursor:

1. En Penké, entra a **Conectar con tu IA** y pulsa **Conectar** junto a tu IA.
2. Reinicia tu IA y pídele, por ejemplo: “Firma con Penké este oficio”.
3. La IA busca dónde va la firma y te muestra los lugares posibles; tú eliges uno.
4. Penké abre su propia ventana: eliges el certificado, escribes la contraseña y confirmas.

La IA recibe la imagen de la página y el texto cercano a la firma para mostrártela. Nunca ve tu contraseña ni tu certificado, y sin tu confirmación no hay firma. ChatGPT todavía no puede conectarse, porque solo acepta conectores en internet; si usas OpenAI, conecta Codex.

Si solo quieres usarlo desde la IA, hay un [paquete MCP para Windows](https://penke.nekateklabs.com/descargar?os=mcp) que no necesita instalar la app: descomprímelo y corre `penke-mcp.cmd --config` para obtener la configuración de tu IA.

## Requisitos de uso

Los instaladores incluyen el backend y no requieren Java, Maven, Rust ni Node.js. Solo necesitas:

- Windows, macOS o Linux compatible.
- Un certificado digital `.p12` / `.pfx` válido o un token USB compatible.
- Un documento PDF que deseas firmar.

## Desarrollo local

### Requisitos

- Node.js 22.13 o superior (recomendado: Node.js 24).
- Java 17 o superior.
- Maven 3.9 o superior.
- Rust con el toolchain estable.

### Comandos

```bash
# Instalar dependencias del frontend
npm install

# Ejecutar la aplicación completa en modo desarrollo
npm run dev:desktop

# Ejecutar pruebas del frontend
npm test

# Crear el build de producción para escritorio
npm run build:desktop
```

`npm run dev:desktop` compila el backend Java, inicia el servicio local y abre la aplicación Tauri. En Windows, Maven debe estar disponible en el `PATH` o definirse mediante `MAVEN_HOME`.

## Arquitectura

```text
Penké EC
├── Frontend: React 19 + TypeScript + Tailwind CSS v4
├── Desktop:  Tauri 2 (Rust) — ventana nativa y acceso al sistema
└── Backend:  Java 17 + Javalin — servicio local en 127.0.0.1:8765
              └── Motor de firma propio: PDFBox + BouncyCastle (PAdES)
```

El backend Java se inicia y se cierra junto con la aplicación. El instalador incluye el backend empaquetado, por lo que el usuario final no necesita instalar software adicional.

| Capa | Tecnología |
|---|---|
| Escritorio | Tauri 2 (Rust) |
| Frontend | React 19 + TypeScript |
| Estilos | Tailwind CSS v4 |
| Animaciones | Framer Motion |
| Visor PDF | pdfjs-dist |
| Backend | Java 17 + Javalin |
| Firma PDF | Apache PDFBox 3 — PAdES `ETSI.CAdES.detached` |
| Criptografía | Bouncy Castle (CMS, OCSP, CRL) |
| QR | ZXing |

## Releases

Para crear una nueva versión desde un entorno autorizado:

```bash
npm run release patch   # Correcciones
npm run release minor   # Nuevas funcionalidades compatibles
npm run release major   # Cambios incompatibles
```

Al publicar un tag `v*`, GitHub Actions arma los instaladores con tres workflows independientes (`release-windows.yml`, `release-macos.yml` y `release-linux.yml`): si uno se demora o falla, los demás publican igual. macOS sale en dos instaladores, uno para Apple Silicon y otro para Intel, cada uno armado en su propia máquina. Para rearmar un sistema de una versión ya publicada:

```bash
gh workflow run release-macos.yml -f tag=v1.0.15
```

Las releases incluyen artefactos firmados para que el actualizador pueda verificar su autenticidad. La clave privada nunca debe entrar al repositorio. La primera vez, guárdala como secreto de GitHub desde PowerShell:

```powershell
Get-Content -LiteralPath .tauri-updater.key -Raw | gh secret set TAURI_SIGNING_PRIVATE_KEY --repo nekatek-labs/penke-ec
```

Conserva `.tauri-updater.key` en un lugar seguro y no la compartas. Si se pierde, las instalaciones existentes no podrán validar nuevas actualizaciones; en ese caso habría que generar una nueva clave y publicar una nueva versión base.

## Recursos de marca

El símbolo de Penké es una huella dibujada con una sola línea que termina en la línea de firma y un punto azul. Los archivos maestros están en [`brand/master/`](./brand/master/), y en [`brand/README.md`](./brand/README.md) están la paleta, los tamaños mínimos y cómo regenerar los íconos.

| Archivo | Uso |
|---|---|
| `penke-logo.svg` / `penke-logo-blanco.svg` | Símbolo + nombre, sobre fondo claro u oscuro |
| `penke-simbolo.svg` / `penke-simbolo-blanco.svg` | Símbolo solo |
| `penke-simbolo-32.svg` / `penke-simbolo-16.svg` | Símbolo simplificado para tamaños pequeños |
| `penke-icono-app-1024.png` | Fuente de los íconos de la app |

## Aviso legal

Este proyecto es software independiente y **no es un producto oficial** del Ministerio de Telecomunicaciones y de la Sociedad de la Información (MINTEL) del Ecuador, ni está afiliado, respaldado ni autorizado por MINTEL.

“FirmaEC” y los logos asociados son marcas de MINTEL Ecuador.

Penké firma y valida con un motor propio basado en Apache PDFBox y Bouncy Castle. Las firmas son PAdES estándar y se validan en el validador oficial FirmaEC. Los certificados se validan contra las entidades de certificación acreditadas en Ecuador (`penke-backend/src/main/resources/ca`), con consulta de revocación por OCSP o CRL.

La validez de cada firma depende del certificado utilizado, su vigencia, la integridad del documento y la normativa aplicable. El software se proporciona “tal cual”, sin garantía de ningún tipo; su uso es responsabilidad exclusiva del usuario.

## Licencia

MIT © 2025 Charlie Cárdenas Toledo
