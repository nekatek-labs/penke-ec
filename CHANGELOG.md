# Changelog

## [1.0.18] — 2026-12-09

### Conexión con la IA
- Arreglado: el servidor MCP de Penké se cerraba al arrancar en entornos que bloquean sockets locales (error "Unable to establish loopback connection"), por lo que Claude y otras IAs no lograban conectarse. El cliente de verificación ahora se crea solo al enviar, y si no se puede, el registro queda en cola.

## [1.0.17] — 2026-12-03

### Más claridad antes y después de firmar
- Antes de firmar ahora ves la miniatura real de la página con tu sello puesto en su lugar exacto, su tamaño en centímetros y un botón para cambiar la posición o la carpeta de destino.
- En el visor, la posición inicial en la esquina inferior derecha se marca como sugerida para que revises que no tape texto; también ves la lista de firmas colocadas y puedes añadir firmas en otras páginas o quitarlas una por una.
- Al terminar de firmar puedes comprobar el PDF ahí mismo con "Verificar ahora".
- El asistente suma "Cancelar firma" con aviso si ya habías avanzado.

### Privacidad visual y verificación detallada
- Tu número de cédula o RUC ya no queda expuesto entero en pantalla: se muestran solo los últimos 4 dígitos y un botón para verlo completo cuando lo necesites.
- "Verificar PDF firmado" ahora explica punto por punto qué se comprobó (integridad, cadena de confianza, vigencia al firmar, revocación en línea y sello de tiempo) e indica cuándo una consulta no pudo completarse.

### Navegación, perfiles e IA
- Menú lateral organizado por grupos, con acceso directo a "Perfiles de firma" y atajos de teclado `Alt+1` a `Alt+7`.
- Crear un perfil separa lo obligatorio de lo opcional, sin precargar una ciudad que no elegiste.
- "Conectar con tu IA" muestra junto a cada botón qué recibe la IA, incluye un ejemplo listo para probar y agrupa aparte la configuración manual.
- Mejor contraste y etiquetas visibles en las acciones de Inicio e Historial ("Ver en Penké", "Abrir en lector PDF", "Verificar", "Compartir" y "Mostrar en carpeta").

## [1.0.16] — 2026-12-03

### Marca nueva
- Penké estrena logo: una huella dibujada con una sola línea que termina en la línea de firma y un punto azul.
- Al abrir la app, la huella se dibuja de un trazo mientras carga. Respeta el tema claro u oscuro y el movimiento reducido del sistema.
- Íconos nuevos de la app y del instalador, con versiones simplificadas para los tamaños chicos (barra de tareas y menús).
- La ventana de confirmación de firma desde tu IA también usa la marca nueva.

### macOS
- Ahora hay un instalador para Mac con Apple Silicon y otro para Mac con procesador Intel.

## [1.0.15] — 2026-12-03

### Corregido
- En Windows, la versión 1.0.14 se cerraba al abrirse. Si la tienes instalada, descarga esta versión una vez desde penke.nekateklabs.com/descargar; las siguientes llegarán solas.

Incluye todo lo de la 1.0.14: firma desde tu IA (Claude, Codex, Cursor), sello sin borde y firma que se achica hasta el 40 %.
## [1.0.14] — 2026-12-03

### Firma desde tu IA
- Nueva sección "Conectar con tu IA": conecta Penké con Claude Desktop, Claude Code, Codex o Cursor en un clic. Luego pídele a tu IA que firme un PDF.
- La IA busca dónde va la firma, te muestra la página con los lugares numerados y te pregunta cuál usar. Si el espacio es pequeño, achica el sello en su sitio, centrado o alineado con el texto.
- Para firmar, Penké abre su propia ventana: eliges el certificado (.p12 o token), escribes la contraseña y confirmas. La IA nunca ve tu contraseña ni tu certificado.
- El PDF firmado queda en la carpeta "Penké Firmas", junto al original.
- Para quien solo quiere usarlo desde la IA, hay un paquete MCP suelto para Windows en penke.nekateklabs.com, sin instalar la app.
- ChatGPT no puede conectarse porque solo acepta conectores en internet. Si usas OpenAI, conecta Codex.

### Sello
- El sello ya no lleva borde: queda más limpio sobre la línea de firma.
- La firma se puede achicar hasta el 40 % cuando el espacio es pequeño, y el QR se sigue leyendo impreso.

### Visor
- El visor de PDF ocupa toda la ventana.
## [1.0.13] — 2026-09-30

### Motor de firma propio
- Penké firma y valida con su propio motor (PDFBox + Bouncy Castle). Las firmas son PAdES estándar y se validan en FirmaEC y Adobe Acrobat.
- El certificado se valida contra las entidades acreditadas en Ecuador, con consulta de revocación por OCSP o CRL.

### Sello y QR
- Sello nuevo sin fondo, con los datos según el tipo de certificado: cargo, razón social y RUC para representantes legales.
- QR en el sello; opcionalmente un QR verificable que abre una página de comprobación en penke.nekateklabs.com.

### Firmar
- Visor de PDF nuevo: todas las páginas se recorren con la rueda del mouse, Ctrl + rueda hace zoom y la vista es más nítida.
- La firma se ubica con un clic, se arrastra entre páginas y se agranda o achica desde sus esquinas.
- Multifirma: la misma firma en varias hojas del documento con el botón "Otra firma".
- Aviso cuando la firma tapa otra firma existente o cuando queda demasiado pequeña para leer el QR.

### Después de firmar
- Botón Compartir para enviar el PDF firmado por WhatsApp, correo o Teams desde el panel de Windows, también en Firmados recientes e Historial.
- Corregido "Abrir en lector PDF", que no abría el archivo.

### Interfaz
- Navegación, perfiles e historial rediseñados; modo oscuro, atajos de teclado y arrastrar un PDF a cualquier parte de la ventana.
- Los nombres de archivo largos ya no se salen de las tarjetas y la miniatura del documento se ve correctamente.

### Actualizaciones
- Las actualizaciones se consultan en penke.nekateklabs.com. Si tienes la versión 1.0.12 o anterior, instala esta versión una vez desde penke.nekateklabs.com/descargar; las siguientes llegarán solas.

## [1.0.12] — 2026-09-14

> Describe los cambios de esta versión aquí antes de hacer el release.

## [1.0.11] — 2026-09-14

> Describe los cambios de esta versión aquí antes de hacer el release.

## [1.0.10] — 2026-09-14

> Describe los cambios de esta versión aquí antes de hacer el release.

## [1.0.9] — 2026-09-09

### Correcciones de firma y actualizaciones
- Corregida la desincronización del backend después de actualizar la aplicación en Windows.
- Penké usa siempre el runtime Java privado incluido en el instalador.
- El backend se cierra automáticamente cuando la aplicación termina o se actualiza.
- Añadido el proveedor criptográfico nativo requerido para certificados Windows-MY y tokens.
- Mejorado el mensaje cuando la sesión de firma queda desincronizada.

## [1.0.8] — 2026-09-09

### Correcciones de distribución
- Estabilizado el empaquetado Linux para publicar instaladores `.deb` y `.rpm` sin depender de `linuxdeploy`/AppImage en Ubuntu 24.04.
- Manteniendo la publicación de instaladores firmados para Windows y macOS.

## [1.0.7] — 2026-09-09

### Correcciones de distribución
- Corregida la generación del instalador AppImage en Ubuntu 24.04 mediante la ejecución compatible de las herramientas auxiliares de `linuxdeploy`.
- Conservados los instaladores firmados para Windows, macOS y Linux en el flujo de publicación.

## [1.0.6] — 2026-09-09

### Correcciones de distribución
- Corregido el workflow de integración continua para generar el runtime Java embebido antes de validar Rust en Linux.
- Verificada la compilación de `cargo check` en Ubuntu con el runtime incluido.
- Actualizada la versión de la aplicación a 1.0.6 para publicar los artefactos multiplataforma.

## [1.0.5] — 2026-09-08

### Correcciones de interfaz
- Fijado el sidebar a la ventana para que no desaparezca al desplazarse por el contenido.
- Separado el desplazamiento interno de los enlaces del pie de la barra lateral.
- La acción «Buscar actualizaciones» permanece visible en todo momento.

## [1.0.4] — 2026-09-08

### Nuevas funcionalidades
- Añadido actualizador integrado para comprobar nuevas versiones desde la aplicación.
- Se muestran la versión disponible y las notas de la release antes de instalar.
- Descarga e instalación de paquetes firmados con indicador de progreso y reinicio seguro.
- Disponible la comprobación manual desde la barra lateral.

### Distribución
- Configurados artefactos firmados para Windows, macOS y Linux.
- El workflow valida la clave de firmado antes de publicar cualquier release.

## [1.0.3] — 2026-09-08

### Mejoras
- Añadida la leyenda visible «Firmado mediante Penke» en los documentos con sello.
- La leyenda se incorpora antes de la firma PAdES para preservar la validez criptográfica.
- Actualizada la vista previa del posicionamiento para reflejar el sello final.

### Verificación
- Backend Java compilado correctamente en Windows.
- 18 pruebas Maven y 24 pruebas frontend aprobadas.

## [1.0.2] — 2026-09-07

### Correcciones
- Corregida la configuración CORS del backend para permitir las peticiones desde Tauri durante la firma.

## [1.0.0] — 2025

### Primera versión pública

#### Funcionalidades
- Onboarding guiado en 6 pasos para configurar certificado digital
- Soporte para certificados `.p12` / `.pfx` y Token USB (HSM)
- Visor de PDF integrado con posicionamiento de firma por clic
- Firma en lote — múltiples PDFs en una sola operación
- Perfiles de firma guardados con nombre personalizado
- Opción de recordar contraseña localmente (cifrada en disco)
- Autocomplete de localización con provincias, cantones y parroquias del Ecuador
- Selección de carpeta de destino para documentos firmados
- Historial de documentos firmados en el sidebar
- Verificación de firmas existentes en documentos PDF
- Validación de certificados digitales contra MINTEL

#### Técnico
- Tauri 2 (Rust) + React 19 + TypeScript + Tailwind CSS v4
- Backend Java 17 + Javalin bundleado — sin dependencias externas
- Usa FirmaDigital GPL v3 (MINTEL) para el proceso criptográfico
- Animaciones con Framer Motion
- Visor PDF con pdfjs-dist
