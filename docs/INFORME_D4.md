# INFORME_D4.md — cierre del Fallo J / D4 (crash del reparador por 404 de fuente candidata)

> Informe del cierre de la fila **«Fallo J — crash del reparador por 404 de fuente
> candidata: «reparar enlaces» con 3 títulos en 404 tumba la app a los 3–5 s, con y sin
> auto-update corriendo (ORDEN FALLO J, 2026-12-07)»** de `docs/PROBLEMAS.md` — la fila que
> las pruebas de dispositivo del usuario llaman **D4**. Documento histórico del encargo
> **code(63)**: orden firmada [USUARIO | 2026-12-09 | cierre D4 con pruebas de dispositivo +
> fila de mejora del reparador + auditoría fork.62→69; docs-only]. Sin código, sin build,
> sin release. Etiquetas [V]/[I]/[N] y regla §3 de la orden: «vacío documentado >
> reconstrucción inventada». Fecha del cierre: 2026-12-09 (UTC; usuario en hora local
> São Paulo −03:00). Fuente de la verdad: la orden firmada y el repo (clon completo con
> historia íntegra y tags `v0.21.3-fork.61`…`fork.69`).

## 1. Las 3 reproducciones del crash (fork.61, 2026-12-07) — [V] usuario

Cadena idéntica las 3 veces [V]: `MetadataUpdateWorker$updateMetadata` →
`withTimeoutOrNull` → `getSearchManga` → `HttpException: HTTP error 404` → excepción NO
capturada → pantalla «¡Vaya!».

| # | Hora (−03:00) | Hecho distintivo del log |
|---|---|---|
| 1 | 19:26 | primera reproducción; cabecera del dispositivo: POCO peridot, Android 16 |
| 2 | 19:43 | un segundo 404 añadido como excepción Suppressed («… 13 more») |
| 3 | 19:52 | cayó ~27 s tras un arranque nuevo de la app (pid 29496) |

**Vacío documentado:** los 3 logs completos quedaron en la sesión de dispositivo del
07/12 (chat previo) y NO están adjuntos a esta orden ni a este informe. Aquí se registran
sus metadatos tal cual la orden los declara (horas, cabecera del dispositivo, Suppressed,
pid); el texto completo de las trazas NO se reconstruye. Si el usuario conserva los
textos, se pegan como anexo de esta sección en una sesión futura.

## 2. Pruebas de aislamiento del usuario (fork.69, 2026-12-09) — [V] usuario

- **P1** [V]: dos fuentes en los títulos; una es LeerCapitulo — fuente que cambia
  enlaces/nombres (la causa misma de existir el reparador) → el 404 ahí es RUTINA, no
  anomalía.
- **P3** [V]: 2 h de lectura sin tocar el reparador → SIN CRASH.
- **P4** [V]: actualización parada + solo reparador → SIN CRASH. El modo simulación mostró
  2 títulos; al reparar: 1 «fallido», 1 «ok» (y luego, en la prueba positiva, 2 «Fallo») —
  el reparador MANEJA los 404 solo, pero SIN MOTIVO visible en la UI (observación que abre
  la fila de mejora §1.3 de la orden; ver «Abiertos conocidos»).
- **Prueba positiva** (la que faltaba) [V]: actualización de biblioteca CORRIENDO +
  reparador activo sobre los mismos títulos → SIN CRASH (3/3 intentos en fork.69).
- **P5** [N]: no testeable — el reparador solo opera sobre títulos con error → [N] vacío
  documentado, NO prueba fallida.

**Veredicto de estado** [V]: «Reproducido 3× en fork.61; NO reproducible en fork.69
(3/3 intentos de aislamiento)». La fila NO se cierra como «nunca pasó»: los crashes son
reales (log + pantalla).

## 3. Auditoría fork.62→69 (§1.1 de la orden) — método, tramo y veredicto

**Método** (solo lectura, con clon completo): `git log 0676e0e14..5df3d32b3` y hasta la
punta actual `98d0bc59b` (docs de la entrega del PR #79; 44 commits en el tramo, 8
merges/bumps) · pickaxe `-S` de los 5 símbolos de la ruta del crash (`getSearchManga`,
`MetadataUpdateWorker`, `withTimeoutOrNull`, `HttpException`, `RepairLinksViewModel`) más
`SourceSearchIsolationPolicy` y `supervisorScope` · log acotado por ruta de los 3 ficheros
de la ruta. El sha del fix citado abajo se verificó presente en el clon
(`git cat-file -e`).

### (a) Los 8 merges/bumps del tramo — una línea cada uno

| Bump | Merge | PR | Qué hizo (una línea) |
|---|---|---|---|
| 61→62 | `50bfb2caf` (2026-12-08 00:02 UTC) | #72 | Fallo J: aislamiento por fuente en los getSearchManga DIRECTOS del reparador — un 404 de UNA fuente candidata jamás tumba la app |
| 62→63 | `2ce45a549` | #73 | Visor experimental de DOBLE PÁGINA (A11): el paginado horizontal STOCK lee a doble página |
| 63→64 | `b48cd2719` | #74 | EXPERIMENTAL: backend GLES nativo en sustitución de androidx.webgpu |
| 64→65 | `bf2ee27f2` | #75 | Fix del vertex shader GLES: coma final ilegal en el constructor de array de GLSL ES 3.00 |
| 65→66 | `325def08d` | #76 | CALIDAD TOTAL de páginas altas en todos los modos: la ruta por regiones revive en los verticales |
| 66→67 | `eb694db7f` | #77 | CICLO LIVE: piso de 1 tesela universal (gigantes jamás negras) + la capa hi-res sigue el desplazamiento |
| 67→68 | `859cd0c30` | #78 | Fix-up del #77: el cable del kill-switch vuelve a `decodeAndUpload` |
| 68→69 | `5df3d32b3` | #79 | CICLO LIVE ciclo 2: el candidato y la geometría leen el MARCO DEL ARCHIVO, no el piso guardado |

### (b) Resultado del grep sobre la ruta del crash

En todo el tramo (44 commits), los ÚNICOS commits cuyo contenido toca la ruta son:

- `ea614f95e` (2026-12-07 23:44 UTC, fix del PR #72): crea `SourceSearchIsolationPolicy.kt`
  (`app/src/main/java/eu/kanade/tachiyomi/data/search/`) y recablea `crossSourceSearch` en
  `RepairLinksViewModel.kt` (guard por fuente + `supervisorScope` en los lotes).
- `686cbab4b` (2026-12-08 00:40 UTC): SOLO documentación de la entrega del PR #72.

Resto del tramo, verificado por pickaxe y log acotado por ruta [V]:

- `MetadataUpdateWorker.kt`: **0 commits** del tramo lo tocan.
- `RepairLinksViewModel.kt`: **1 commit** del tramo (`ea614f95e`).
- El único `supervisorScope` añadido fuera del PR #72 (`072364ac8`, visor A11) vive en
  `ui/reader/viewer/pager/dual/*` — fuera de la ruta del reparador.

### (c) Veredicto etiquetado — [V] «este cambio pudo matar el crash», con ancla

**Ancla: fix `ea614f95e` · merge `50bfb2caf` · PR #72 · tag `v0.21.3-fork.62` (bump 61→62,
2026-12-08 UTC).** Guard vigente en la punta: `SourceSearchIsolationPolicy.searchIsolated`
(guard por fuente: fallo → «ESA fuente no aporta candidatos»;
`CancellationException` SIEMPRE se relanza) + `supervisorScope` en el lote del resolver
cruzado (`RepairLinksViewModel.kt:329`) + `withTimeoutOrNull` por fuente INTACTO (`:342`)
+ WARN «CrossSourceResolver: source … unavailable» con el error adjunto (`:351`). El
`MetadataUpdateWorker$updateMetadata` de la traza es solo el builder de corrutina del
stack — el worker real ya atrapa `Throwable` por manga (diagnóstico del propio fix,
conservado en la fila).

Los otros 7 bumps del tramo: **[V] «ningún cambio tocó la ruta»**. Encaje con el
dispositivo: los crashes ocurrieron SOLO en fork.61 (sin guard); el guard entró en
fork.62 y fork.69 (con todos los bumps encima) no reprodujo el crash 3/3. La hipótesis
del disparador estrecho prevista en la orden §1.1(c) («¿solo la actualización AUTOMÁTICA
programada de 12 h, no la manual?») queda SIN NECESIDAD: el caso verificado es el primero
de los dos posibles. Se declara aquí por trazabilidad como [I] NO aplicada, no como hecho.

## 4. Decisión de cierre (regla §1.2 de la orden)

Regla de la orden: «CERRADA si la §1.1 ancla el cambio que la resolvió (cerrar con esa
ancla); si no → ABIERTA-MONITOREO». La §1.1 ANCLA el cambio (§3c) → **la fila «Fallo J»
pasa a Cerrado con esa ancla**. Monitoreo pasivo que hereda el texto de la orden: reabrir
ante cualquier «¡Vaya!» con `getSearchManga` en el stack.

## 5. Abiertos conocidos (Regla 5 — lo abierto vive en el repo)

- **«Reparador: mostrar el MOTIVO del fallo (404 / red / fuente caída) en vez de «Fallo» a
  secas + botón de REPORTE de errores al fallar la reparación/migración»** — fila NUEVA de
  mejora abierta por esta misma orden (§1.3); esperando orden de ciclo propio (patrón
  serie roja → PR → release). NO se implementa en este cierre.
- **«D1 — «Páginas altas nítidas en reposo» SIN EFECTO en la tira (flag ON, página gigante
  generada, 20 s quieto, sin cambio)»**, **«D2 — paginado L2R/R2L: las páginas gigantes NO
  se dibujan y el lector SALTA a las que sí (sin espacio vacío ni marco ni error)»** y
  **«D3 — botón «Compartir diagnóstico S1» «no dispara nada» (discrepancia: el código dice
  que SIEMPRE abre el chooser)»** — NO tocadas por esta orden; sus protocolos
  V16bis/V17/V16 quedan como están y cierran con el dispositivo del usuario.
- **«EXPERIMENTAL/GLES — páginas altas aún en BAJA CALIDAD en los modos verticales (la
  degradación RUTA B heredada del visor viejo)»** — abierta hasta la re-ronda «GLES» del
  usuario sobre fork.69.

---

**📲 BUILD PARA INSTALAR: Ninguna — encargo sin build nueva** (docs-only, precedente P3:
sin código → sin release, sin bump; la instalable vigente sigue siendo
`v0.21.3-fork.69`, sha256 `c267ac6b0deab2b3ce423974452a6bc7d8c2055dfda867bfef1861fcee1fbc55`).
