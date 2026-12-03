<p align="center">
  <img src="./brand/master/penke-imagotipo.svg" alt="Penké" width="360" />
</p>

<p align="center"><strong>Tu firma digital, auténtica.</strong></p>

<p align="center">
  <a href="https://github.com/nekatek-labs/penke-ec/actions/workflows/ci.yml"><img src="https://github.com/nekatek-labs/penke-ec/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/nekatek-labs/penke-ec/releases/latest"><img src="https://img.shields.io/github/v/release/nekatek-labs/penke-ec?display_name=tag&sort=semver" alt="Última versión" /></a>
  <img src="https://img.shields.io/badge/plataformas-Windows%20%7C%20macOS%20%7C%20Linux-2563eb" alt="Plataformas" />
  <img src="https://img.shields.io/badge/licencia-MIT-16a34a" alt="Licencia MIT" />
</p>

Penké es una aplicación de escritorio para firmar, verificar y validar documentos PDF con certificados digitales acreditados en Ecuador. Funciona de forma local y no requiere instalar Java ni componentes adicionales para utilizarla.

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

- Configuración guiada de la identidad digital.
- Compatibilidad con certificados `.p12` / `.pfx` y tokens USB (HSM).
- Visor PDF integrado con posicionamiento de firma por clic.
- Firma individual y firma en lote de múltiples documentos.
- Perfiles de firma guardados para reutilizar configuraciones.
- Contraseña local protegida mediante almacenamiento seguro.
- Autocomplete de provincias, cantones y parroquias del Ecuador.
- Selección de carpeta de destino e historial de documentos firmados.
- Validación e inspección de firmas digitales existentes.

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

El workflow de GitHub Actions genera automáticamente los instaladores para Windows, macOS y Linux al publicar un tag `v*`. En Windows también prepara un paquete `.msix` para Microsoft Store. Las variables `MSIX_IDENTITY_NAME` y `MSIX_PUBLISHER` deben contener los valores exactos asignados por Partner Center; el workflow detiene la publicación si faltan.

Las releases incluyen artefactos firmados para que el actualizador pueda verificar su autenticidad. La clave privada nunca debe entrar al repositorio. La primera vez, guárdala como secreto de GitHub desde PowerShell:

```powershell
Get-Content -LiteralPath .tauri-updater.key -Raw | gh secret set TAURI_SIGNING_PRIVATE_KEY --repo nekatek-labs/penke-ec
```

Conserva `.tauri-updater.key` en un lugar seguro y no la compartas. Si se pierde, las instalaciones existentes no podrán validar nuevas actualizaciones; en ese caso habría que generar una nueva clave y publicar una nueva versión base.

## Recursos de marca

Los assets maestros de identidad están en [`brand/master/`](./brand/master/):

| Archivo | Uso |
|---|---|
| `penke-isotipo.svg` | Símbolo para iconos, avatares e indicadores |
| `penke-logotipo.svg` | Nombre tipográfico para encabezados y documentos |
| `penke-imagotipo.svg` | Símbolo + nombre para uso principal |
| `penke-imagotipo-descriptor.svg` | Imagotipo con descriptor institucional |
| `penke-app-icon.svg/png` | Fuente maestra del icono de escritorio |

## Aviso legal

Este proyecto es software independiente y **no es un producto oficial** del Ministerio de Telecomunicaciones y de la Sociedad de la Información (MINTEL) del Ecuador, ni está afiliado, respaldado ni autorizado por MINTEL.

“FirmaEC” y los logos asociados son marcas de MINTEL Ecuador.

Penké firma y valida con un motor propio basado en Apache PDFBox y Bouncy Castle. Las firmas son PAdES estándar y se validan en el validador oficial FirmaEC. Los certificados se validan contra las entidades de certificación acreditadas en Ecuador (`penke-backend/src/main/resources/ca`), con consulta de revocación por OCSP o CRL.

La validez de cada firma depende del certificado utilizado, su vigencia, la integridad del documento y la normativa aplicable. El software se proporciona “tal cual”, sin garantía de ningún tipo; su uso es responsabilidad exclusiva del usuario.

## Licencia

MIT © 2025 Charlie Cárdenas Toledo
