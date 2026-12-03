# Plan: Penké MCP (plan A, sin abrir la app)

Un servidor MCP local que cualquier IA (Claude Desktop, Claude Code, Cursor,
ChatGPT con MCP, Gemini CLI…) arranca en segundo plano para **detectar dónde va
la firma en un PDF, preguntar a la persona, ajustar el sello al espacio y
firmar**, con el mismo motor de Penké. No abre la app: solo aparece una ventana
pequeña de confirmación y contraseña en el momento de firmar.

## Qué ya existe y se reutiliza

Todo el motor está en `penke-backend` (Java 17, PDFBox 3 + BouncyCastle):

| Pieza | Uso en el MCP |
|---|---|
| `PenkeSigner` + `CmsSignatureSigner` | Firma PAdES incremental, varios sellos por documento |
| `PenkeStampPainter` + `StampGeometry` | Sello 170×56 pt con QR, sin borde; escala 0.40–2.0 |
| `KeyStores` | `.p12/.pfx` y almacén de Windows (tokens USB) |
| `CertValidator` | Validación contra entidades acreditadas + OCSP/CRL |
| `VerificationRegistry` | QR verificable en `penke.nekateklabs.com/v/<id>` |
| `PdfSignatureVerifier` | Herramienta `verificar` |
| Runtime jlink (`scripts/build-runtime.mjs`) | Ya incluye `java.desktop` para la ventana Swing |

**Decisión:** el MCP se escribe en Java, como un segundo punto de entrada
(`com.nekateklabs.penke.mcp.McpMain`) del mismo módulo, sobre stdio. En vez del SDK
oficial se implementa el protocolo (JSON-RPC por líneas: initialize, ping, tools,
prompts, progreso y cancelación) con Jackson, que el módulo ya trae: cero
dependencias nuevas y un runtime jlink igual de pequeño. Así no se duplica el motor ni se
mantiene otro lenguaje. La lógica de firma que hoy vive en `FirmarRoute` se
extrae a un servicio (`FirmaService`) que usan tanto la ruta HTTP como el MCP.

## Herramientas del MCP

1. **`analizar_pdf(ruta)`** → páginas, tamaños, firmas existentes y la lista de
   **candidatos** (id, página, rectángulo libre en puntos, motivo, confianza,
   escala del sello que cabe, si cabe o no).
2. **`vista_previa(ruta, pagina, candidatos?)`** → imagen PNG de la página con
   los candidatos numerados ①②③ y el sello fantasma dibujado a la escala
   calculada. La IA se la muestra a la persona para que elija.
3. **`firmar(ruta, ubicaciones[], certificado?, salida?, qr_verificable?)`** →
   `ubicaciones` acepta ids de candidato o posiciones manuales
   (`pagina, left, bottom, escala`). Abre la ventana de confirmación, firma y
   devuelve la ruta del PDF firmado y el enlace de verificación.
4. **`verificar(ruta)`** → firmas del documento, titulares, validez e integridad.
5. **`certificados()`** → certificados disponibles (archivos recordados y tokens
   del almacén de Windows) sin pedir contraseña.

Además, un *prompt* MCP `firmar_documento` que guía a la IA por el flujo:
analizar → mostrar vista previa → preguntar → firmar.

## Detección de espacios (el corazón)

Se hace con PDFBox, sin IA, para que sea determinista y rápido:

1. **Campos de firma vacíos** del AcroForm (`/FT /Sig` sin valor): confianza
   máxima, el rectángulo viene dado.
2. **Etiquetas de texto** con `PDFTextStripper` (posición de cada palabra):
   "Firma", "Firmado por", "Elaborado por", "Revisado por", "Aprobado por",
   "Autorizado", "Responsable", "Representante legal", "C.I.", "Recibí
   conforme", "Atentamente", etc. El espacio candidato es la zona libre
   **encima** de la etiqueta (o a su derecha si es "Firma: ____").
3. **Líneas de firma**: un `PDFGraphicsStreamEngine` recoge segmentos
   horizontales finos (y cadenas de `_____` en el texto). Una línea con texto
   debajo (nombre/cargo) y aire encima es una firma típica.
4. **Recuadros vacíos** (rectángulos dibujados sin texto dentro), sobre todo en
   tablas de firmas.

**Medir el espacio libre:** se arma un mapa de ocupación de la página (cajas
de cada glifo, imágenes y trazos) y, partiendo del ancla, se expande el
rectángulo hasta chocar con contenido o con el margen. Con ese rectángulo:

```
escala = min(ancho_libre / 170, alto_libre / 56)  // se limita a 2.0
```

- `escala ≥ 0.75` → cabe bien.
- `0.50 ≤ escala < 0.75` → QR_PEQUENO: cabe, con aviso de que el QR impreso puede
  costar leerse.
- `0.40 ≤ escala < 0.50` → QR_MUY_PEQUENO: QR de ~7 mm, se lee impreso a 300 dpi.
- `< 0.40` → no cabe; se propone el espacio libre más cercano o la persona
  elige una posición manual.

El sello se apoya justo encima de la línea/etiqueta, **centrado** si el nombre o
el rótulo está centrado (o en una celda) y **al inicio** si el texto va alineado a
la izquierda (cartas, «Firma: ____»). Si el espacio es corto, el sello se achica
en su lugar hasta 0.40 antes de correrlo; en una tabla no sale de su columna.

**Ranking:** campo de firma > etiqueta + línea > línea sola > recuadro >
etiqueta sola; desempate por página (las últimas primero) y por tamaño.

## Seguridad (no negociable)

- **La contraseña nunca pasa por la IA.** El MCP abre una ventana Swing propia
  con un resumen ("Firmar *contrato.pdf*: página 3, recuadro ②, como JUAN
  PÉREZ") y el campo de contraseña. La especificación de MCP prohíbe pedir
  datos sensibles por *elicitation* de formulario, así que no se usa para esto.
  Con tokens del almacén de Windows, el PIN lo pide el propio sistema.
- **Siempre hay confirmación humana** en esa ventana; la IA no puede firmar
  sola. Botón "Cancelar" devuelve un error claro a la IA.
- **Rutas**: solo PDFs existentes; el firmado se escribe junto al original
  (`*_firmado.pdf`) o en `salida`, sin sobrescribir nunca el original.
- Validación del certificado igual que en la app (vigencia, entidad
  acreditada, revocación) antes de firmar.
- Sin red salvo OCSP/CRL y el registro del QR verificable (opcional).

## Distribución

- **Dentro del instalador de Penké**: se agrega el lanzador `penke-mcp`
  (usa el runtime y el JAR que ya se empaquetan). En Ajustes de la app, un
  botón "Conectar con tu IA" copia la configuración lista para Claude Desktop,
  Cursor, etc.
- **Paquete suelto** (`penke-mcp-<versión>-<os>.zip` con runtime jlink) en las
  releases, para quien no instale la app.
- Configuración ejemplo:

```json
{ "mcpServers": { "penke": { "command": "C:\\Program Files\\Penke EC\\penke-mcp.exe" } } }
```

## Fases

1. **Refactor del motor**: extraer `FirmaService` de `FirmarRoute` sin cambiar
   comportamiento (los tests actuales deben seguir pasando).
2. **Detector**: `SignatureSpotDetector` + mapa de ocupación + cálculo de
   escala, con tests sobre PDFs de muestra (actas, contratos, facturas,
   formularios con campos de firma, documentos escaneados sin texto).
3. **Vista previa**: render con `PDFRenderer` y dibujo de candidatos y sello
   fantasma.
4. **Servidor MCP**: `McpMain` stdio con las 5 herramientas y el prompt.
5. **Ventana de confirmación** Swing y manejo de cancelación/errores.
6. **Empaquetado**: lanzador en el instalador, zip suelto y botón de
   configuración en la app.
7. **Prueba real**: firmar desde Claude Desktop y Claude Code un acta con
   varias firmas, un contrato, un formulario con campo de firma y un PDF
   escaneado; verificar los QR en `/verificar`.

## Límites conocidos

- **PDF escaneado (imagen sin texto)**: no hay etiquetas que leer. Primera
  versión: se detectan solo recuadros/zonas en blanco y se pide confirmar en la
  vista previa. Más adelante: OCR local opcional.
- **Páginas rotadas**: hay que transformar coordenadas igual que lo hace hoy el
  visor; incluir casos de prueba.
- **PDF ya firmado**: se firma de forma incremental (no rompe firmas previas);
  el detector excluye los espacios ya ocupados por otras firmas.

## Estado

- Fases 1–3 hechas: `FirmaService`, `DetectorFirmas` y `VistaPrevia`.
- Fase 4 hecha: `McpServer` (protocolo), `Herramientas` (las 5 herramientas),
  `Prompts` (`firmar_documento` e instrucciones), `CertificadosRecordados`
  (solo ruta y datos públicos, nunca la contraseña) y una primera
  `VentanaConfirmacion` Swing. Pruebas de punta a punta en `McpServerTest`.
- Fase 5 pendiente: pulir la ventana (miniatura de la página con el sello,
  ícono, textos), y probar cancelación y errores con la persona real.

## Probar ahora (antes del empaquetado)

Compilar el backend (`mvn package` en `penke-backend`) y registrar el servidor:

```
claude mcp add penke -- "C:\Users\<usuario>\jdk17\bin\java.exe" -cp "<repo>\penke-backend\target\penke-backend.jar" com.nekateklabs.penke.mcp.McpMain
```

En Claude Desktop, el mismo comando en `mcpServers.penke` (`command` = java.exe,
`args` = `["-cp", "<jar>", "com.nekateklabs.penke.mcp.McpMain"]`).