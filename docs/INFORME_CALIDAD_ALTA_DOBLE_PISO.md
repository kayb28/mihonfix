# INFORME — Calidad total de páginas altas en el EXPERIMENTAL (doble piso, sin pantalla negra)

**Encargo:** DOCUMENTO INSTRUCTIVO del usuario 2026-12-06 «Restaurar la calidad total de páginas
altas en el EXPERIMENTAL (sin pantalla negra)».
**Método:** el de PR #70 (fase zoom) — «la cláusula de verificación §2 se aplicó ANTES de tocar código».
**Estado de partida verificado:** main `22b47f082` (docs de la entrega PR #70) sobre release
`v0.21.3-fork.60` (merge-commit `3c7d58aa7`, bump 59→60 dentro del merge, Regla 1) — clon resincronizado
contra origin y punta cruzada con la API ([V]: `git fetch --prune` == `branches/main` == release `target_commitish`).

## §1 Verificación §2 del Paso 1 — hallazgos etiquetados

| # | Hallazgo | Etiqueta / fuente |
| --- | --- | --- |
| 1 | La condición «demasiado alto ⇒ degradar calidad» es la **garantía single-tile de RUTA B**: un frame confiado que excede UNA textura nunca se coloca — el ladder salta al primer peldaño proporcional que quepa (repro p2 800×49740 → ×2 → **200×12435**, «VISIBLE but soft — RUTA B guarantees VISIBILITY, not parity», KDoc de `SingleTileFramePolicy`). Cables: los 4 guards `singleTileGuarantee` de `AndroidxWebGpuBaseViewer.decodeAndUpload` + `fallbackStartSample(…, singleTileGuarantee)`. | [V] código main `22b47f082` (`SingleTileFramePolicy.kt`, `AndroidxWebGpuBaseViewer.decodeAndUpload`, `storeProportionalFallback`) |
| 2 | El «descuido» del usuario **existió**: RUTA B (fork.53) aplicó el kill-switch y la garantía de 1 tesela UNIFORMEMENTE a todos los modos — «RUTA B's UNIFORM kill-switch (fork.53) degraded it by accident (giants soft at ~200px)» (KDoc P2), y el REGISTRO del merge PR #65 cita al usuario: «el negro de fork.52 vivía SOLO en los verticales y el horizontal dibujaba PERFECTO con la ruta nativa — el kill-switch uniforme degradó el horizontal sin querer». | [V] `git log --grep` (merge `494814cb2`, docs `bf977d86e`) + KDoc `RegionDecodePolicy` |
| 3 | El efecto del descuido sobre los modos que no lo necesitaban **ya fue revertido en main** por el P2 (PR #65 → fork.55, merge-commit `494814cb2` con bump 54→55): `RegionDecodePolicy.routeKilled(mode)` / `singleTileGuaranteed(mode)` por modo (L2R/R2L → false; verticales → true) y `fallbackStartSample(…, singleTileGuarantee)` (el horizontal arranca por presupuesto de píxeles, conducta fork.52). Verificado leyendo el código vigente, no la memoria. | [V] código main `22b47f082` (`RegionDecodePolicy.kt`, `SingleTileFramePolicy.kt`, `AndroidxWebGpuBaseViewer.kt`) |
| 4 | PR #70 (fork.60) no tocó decode: su diff solo lleva zoom (`ContinuousZoomPolicy` + gestos del continuo + prefs/i18n/docs) — «la ruta por regiones SIGUE muerta en verticales, kill-switch P2 respetado». | [V] `git show 3c7d58aa7 --stat` + mensaje del merge |
| 5 | **HOY la degradación vive SOLO en los modos verticales** (VERTICAL = vertical discontinuo, WEBTOON = vertical continuo, CONTINUOUS_VERTICAL) — exactamente los modos donde el instructivo dice que «la degradación corresponde». El paginador horizontal (L2R/R2L) recupera calidad total: ruta por regiones viva (bandas a full-res en el techo efectivo HQ), frame gigante colocado como decodificado, fallback por presupuesto. | [V] código (P2) + tests del contrato 1 y 2 de la serie roja |
| 6 | **No existe en main ninguna «línea/condición con mode ausente» que degradar** — la premisa del mecanismo opción 1 del instructivo («añadir el modo a la condición») NO está presente hoy: todo el eje de degradación ya es mode-aware desde fork.55. | [V] lectura íntegra de los puntos de decisión (Paso 1.1) |
| 7 | **No hay fila propia del «descuido» en PROBLEMAS.md** (hipótesis (a) del instructivo §2): el registro del descuido vive en REGISTRO (`bf977d86e` + tramo del merge PR #65) y en los KDoc; las filas S1 y Fallo I siguen ABIERTAS hasta la V9 con su historia completa. El «descuido» queda documentado también aquí, y la brecha restante recibe fila NUEVA (la de este encargo). | [N] vacío documentado — escaneo de las 35 filas de PROBLEMAS.md (19 abiertas) + REGISTRO |
| 8 | **La brecha restante frente al objetivo §1** («calidad total sin pantalla negra»): en los verticales los gigantes son blandos **POR DEFECTO** — el piso seguro es lo único que se dibuja jamás allí. El instructivo trae el mecanismo para cerrarlo: el **doble piso** (§5 Paso 3, opción 2). | [I] síntesis del instructivo (§1 + §4 RUTA B + §5 opción 2: «degradar al fallar, no por defecto») |

## §2 Decisión de mecanismo (tras el Paso 1, sin improvisar antes)

- **Opción 1 descartada** («si es una línea/condición con mode ausente: añadir el modo»): sin premisa en
  main (hallazgo 6). Ya la ejecutó el P2 fork.55.
- **Opción 2 adoptada** («si es más profundo: política pura tipo TallPagePolicy + cable único, con doble
  piso de presentación»): en movimiento → piso seguro actual (1 tesela, nunca negro); en reposo →
  re-render de la región visible a resolución completa vía la maquinaria de regiones, SOLO en los modos
  donde corresponde (los verticales); si el piso hi-res falla → se queda el piso seguro.
- **Flag default OFF** (§5 Paso 3.3): el cambio toca modos que hoy funcionan (el piso seguro es la
  presentación actual) — precedente PR #70: apagar restaura el estado sin build nueva.

## §3 Diseño del doble piso (lo que aterrizó en la rama)

- **`TallPageHiResPolicy` (pura, JVM-testable)** — `enabled(flagOn, singleTileGuarantee)` (SOLO
  verticales + flag); `settled(msSinceLastMotion, zoom)` (ventana 350 ms [I], solo a fit zoom≤1 [I]);
  `visibleFrameRect(...)` (la porción visible del frame en px de frame, derivada de la MISMA colocación
  NDC que ya dibuja — `LongStripFitPolicy.Fit` en el paginado, `PageDraw` en el continuo);
  `regionFor(...)` (recorte al marco + corte a UNA tesela en el techo efectivo HQ
  `regionBandCeiling`, ENMIENDA v1 — la forma de la garantía RUTA B: jamás multi-tile, jamás negro).
- **Tesela SUELTA, no una imagen de página nueva**: el overlay se decodifica con `decode(region, sample 1)`
  (la confianza por banda de la ruta por regiones: el frame entregado debe conservar las proporciones de
  la región) y se sube con `uploadRegionTile` como tesela suelta con wrapper `PageImage` de DIBUJO — las
  texturas del piso RUTA B quedan INTACTAS debajo (el piso es «siempre presente»; jamás hay un hueco sin
  dibujar durante el swap, que no existe).
- **Presupuesto compartido (lección R1)**: el overlay entra DESPUÉS de los quads del piso (orden pintor)
  y SOLO si queda hueco en los 16 slots — jamás desaloja un quad del piso. Gigantes = 1 tesela por RUTA B:
  un frame peor caso (3 páginas visibles + 2 overlays) sigue ≤ 8 quads.
- **Ciclo de vida completo** (el pool del Fallo H mantiene el device vivo — una fuga sería memoria GPU
  real): suelta en cada pulso de movimiento, en la evicción de `trimCache`, en el re-store de la página
  (`storeImage`), en `surfaceDestroyed` y en `destroy()`; el cierre es NonCancellable y el wrapper se
  marca muerto ANTES de cerrar la textura (ningún frame muestrea una textura cerrada).
- **S1DIAG**: línea `hi-res región WxH@x,y -> textura ok (doble piso)` / `-> falló (…) — el piso se queda`
  con `mode=` coherente por modo (V9/V16).

## §4 Serie roja y tests del contrato (los MISMOS aterrizan verdes en la rama)

`evidence/calidad-alta-red` (skeleton = conducta de HOY: `enabled` stub false) + 8 tests en
`TallPageHiResPolicyTest`:
1. **El horizontal NO degrada la página alta** — el descuido fork.53 está revertido (regresión del P2).
2. **Los verticales conservan el piso de 1 tesela** — jamás pantalla negra (regresión RUTA B).
3. **El eje de modo viaja con el visor y no muta a runtime** (coherencia routeKilled↔singleTileGuaranteed↔modeLabel).
4. **El doble piso**: activación (flag + verticales), reposo (350 ms, fit), región del repro a resolución
   COMPLETA (800×1200 @ y=6000 exactos en el fixture de escala 2.0f), corte al techo HQ, recortes y
   degenerados → null.

## §5 Decisiones [I] del alcance (documentadas, pendientes de la V16 si el usuario las cuestiona)

- Zoom > 1 (opción de zoom del Fallo A) NO aplica piso hi-res: `settled` exige zoom ≤ 1 — el estado
  zoomeado conserva exactamente la presentación de hoy (la nitidez del zoom sigue siendo la textura
  nativa completa del piso).
- Ventana de reposo 350 ms; la región cortada conserva el TOP (la posición de lectura); solo las páginas
  cuyo frame excede UNA textura reciben overlay (una normal ya es full-res bit a bit).
- La flag NO se lee en caliente para el cable de gestos — se consulta por aplicación (un cambio de flag
  surte efecto en el siguiente asentamiento; apagarla suelta los overlays en el próximo pulso).
