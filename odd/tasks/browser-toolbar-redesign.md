# Rediseño de barra del navegador + selector de pestañas

Objetivo: barra superior compacta de una sola fila, selector de pestañas en cuadrícula con
miniaturas y fondo nuevo para el navegador SuperPSX/MoCha. Rama: main. Entrega: re-release
manual V1.0 (versionCode 11) con APK. Test runner: Gradle 8.10 (`gradle test`).

## Specs

S1 - Barra de una sola fila: `[Inicio 40dp] [dirección peso 1, alto 40dp] [＋ 38dp] [contador 30dp]
[⋮ 36dp]`, alto total 40dp con padding vertical 6dp. La dirección incluye candado 14dp, texto
14sp, hint "Buscar o ingresar URL" y recarga 36dp dentro de la píldora. Se elimina la segunda
fila de dirección y el carrusel horizontal de pestañas. Referencia de proporciones:
`WhatsApp Image 2026-12-11 at 13.15.08.jpeg`. Se conservan los colores actuales (`br_*`,
`accent`), no los grises de la referencia.

S2 - Selector de pestañas: el contador abre un overlay a pantalla completa con encabezado
`[+ accent 44dp] ... [contador + icono grid] ... [⋮]` y cuadrícula de 2 columnas. Cada tarjeta
muestra título (1 línea, elipsis), miniatura y X para cerrar; la pestaña activa lleva borde
`accent` de 2dp. Tocar una tarjeta la activa y cierra el selector. Atrás cierra el selector
antes de navegar o cerrar pestañas. Sin buscador de pestañas en esta entrega.

S3 - Miniaturas: se captura al terminar la carga de la página activa y al abrir el selector;
las pestañas ocultas usan `INVISIBLE` (no `GONE`) para poder dibujarse; los bitmaps se reciclan
al cerrar pestañas o destruir la pantalla; si no hay miniatura, la tarjeta muestra el título y
el icono de nube. El fondo del selector usa `br_bg`.

S4 - Fondo nuevo: `C:\Users\Admin\Desktop\NewBackground.png` convertido a WebP reemplaza
`drawable-nodpi/ps4_bg.jpg` conservando el layout. El fondo anterior tenía una X central que se
cruzaba con el texto "TRANSFERENCIA DE ARCHIVO"; el nuevo no la tiene.

S5 - Sin regresiones: captura de PKG, guard MoCha (solo enlaces pegados/directos), cola,
conexión, progreso, descarga autónoma directa y respaldo relay quedan intactos. Los 44 tests
unitarios siguen pasando.

S6 - Release manual: versionName "1.0", versionCode 11 (supera la V1.0 anterior con código 10).
La publicación solo ocurre cuando el usuario lo pide; no hay bumps ni releases automáticos.

## Tasks

- T1 | S4 | inline | hecho | convertir PNG a WebP `ps4_bg.webp` (82 KB) y borrar `ps4_bg.jpg`
- T2 | S1 | inline | hecho | barra única en `buildUi`; fuera `tabsScroll`/`tabsRow` y segunda fila; `bg_br_counter`/`bg_br_address` ajustados
- T3 | S2-S3 | inline | hecho | overlay `buildTabSwitcher`, tarjetas, miniaturas, `INVISIBLE`, reciclado; `bg_br_card*`, `bg_br_newtab`, `ic_br_grid`
- T4 | S5-S6 | inline | hecho | `versionCode 11`; `gradle test assembleRelease`; APK `PKG-BRIDGE-V1.0.apk` (942964 bytes, SHA-256 `D3862B1B01FE2AF68E6806E4FE84FEC4AB11730238F67EF84CDE35E8BE414272`); `aapt` verifica versionCode 11 / versionName 1.0
- T5 | S1-S3 | inline | pendiente | validación visual en emulador (AVD `pkgbridge_test` creado con imagen google_apis_playstore android-35 x86_64); APK de la release instalada en el emulador, pero la verificación visual de capturas no se pudo hacer en esta sesión (sin visualización de imágenes disponible)
- T6 | S6 | inline | pendiente | commit, push, borrar tag/release previos, retag y `gh release create --latest` con notas en español

## Log

L1 (2026-12-11): el usuario aprobó el plan con "ok" y pidió el rediseño del navegador con barra
de una sola fila, selector de pestañas en cuadrícula y el fondo `NewBackground.png`; además,
releases solo manuales. (Reconstruido del resumen de sesión por compactación.)

L2: la referencia `13.15.08.jpeg` muestra una sola fila, así que se descarta la recomendación de
dos filas del análisis `analisis_barra_superior_navegador.md`.

L3: build `gradle test assembleRelease` pasó tras los cambios de UI y el bump a versionCode 11
(versionName 1.0). Los 44 tests siguen verdes. APK `PKG-BRIDGE-V1.0.apk` (942964 bytes) con
versionCode 11 verificado con aapt.
