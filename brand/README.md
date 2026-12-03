# Marca de Penké

El símbolo es una huella de pulgar dibujada con una sola línea, sin levantar la pluma. Donde termina la huella empieza la línea de firma, y la firma cierra con un punto azul, como la tinta que queda al terminar de firmar.

## Archivos (`master/`)

| Archivo | Uso |
|---|---|
| `penke-logo.svg` / `.png` | Símbolo + nombre, uso principal sobre fondo claro |
| `penke-logo-blanco.svg` / `.png` | Símbolo + nombre sobre fondo oscuro (barra lateral de la app) |
| `penke-simbolo.svg` / `.png` | Símbolo solo: 6 surcos, para 48 px o más |
| `penke-simbolo-blanco.svg` / `.png` | Símbolo solo sobre fondo oscuro |
| `penke-simbolo-32.svg` | Símbolo simplificado de 4 surcos y trazo grueso, para 24–40 px |
| `penke-simbolo-16.svg` | Símbolo de 3 surcos, para 16–20 px |
| `penke-icono-app.svg` | Ícono de la app (cuadrado azul con la huella en blanco) |
| `penke-icono-app-1024.svg` / `.png` | Fuente de los íconos de escritorio, con el margen que piden macOS y Windows |
| `penke-icono-app-32px-1024.png` | Fuente del ícono para 32 px (4 surcos) |
| `penke-icono-app-16px-1024.png` | Fuente del ícono para 16–24 px (3 surcos) |

El nombre “penké” va en Bricolage Grotesque Bold (opsz 96), convertido a trazos en los SVG.

## Paleta

| Color | Hex | Uso |
|---|---|---|
| Tinta | `#141414` | Símbolo y nombre sobre fondo claro |
| Azul firma | `#3D5AFE` | Punto de la firma y fondo del ícono |
| Papel | `#F6F3EC` | Fondo claro; símbolo y nombre sobre fondo oscuro |
| Azul sobre oscuro | `#8592FF` | Punto de la firma sobre fondo oscuro |

## Regenerar los íconos de la app

```bash
npx tauri icon brand/master/penke-icono-app-1024.png
```

Después hay que rehacer `src-tauri/icons/icon.ico`, `32x32.png`, `Square30x30Logo.png` y `Square44x44Logo.png` con las fuentes simplificadas: 16–24 px salen de `penke-icono-app-16px-1024.png`, 32–40 px de `penke-icono-app-32px-1024.png` y el resto de `penke-icono-app-1024.png`. Con la huella completa, a 16 px los surcos se empastan.

## Animación

El splash de la app (`index.html`) dibuja la huella de un solo trazo, luego la línea de firma, luego el punto y al final aparece el nombre. Es solo CSS (`stroke-dashoffset`), porque la CSP de la app no permite scripts en línea.

## Usos incorrectos

- No quitar la tilde de Penké ni escribir “PENKE” o “Penke”.
- No separar la línea de firma de la huella ni quitar el punto.
- No rotar, deformar ni cambiar el grosor del trazo.
- No usar la huella de 6 surcos por debajo de 48 px: usar las versiones simplificadas.
- No poner la versión en tinta sobre fondos oscuros: usar la blanca.
