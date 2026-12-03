# INFORME_REGRESION_VISOR_R2B — salto a las primeras páginas al PRIMER DESLIZ tras volver a la app

> Orden del usuario 2026-12-02 «R2b (variante de R2, disparador app-reentry)» + enmienda v2
> (teoría del usuario + repro «solo ocurre una vez»). Estado: base `54b3c80ff` (fork.46).
> Familia: R2 (fila cerrada 2026-12-02, ronda V2, `v0.21.3-fork.44`) — misma familia, ruta nueva.

## 0. Reporte del usuario (sin interpretar, orden §0)

1. Leer un capítulo hasta la mitad (visor EXPERIMENTAL, modo continuo).
2. Salir de la app. 3. Volver a entrar y abrir el capítulo.
4. ABRE en la página correcta (la restauración de entrada funciona).
5. Al primer desliz de pantalla, la posición salta hacia las primeras páginas.

Persiste en fork.44 (y por tanto en fork.45/46: el área no cambió). «Solo ocurre una vez».

## 1.0 Rutas de reentrada (§1.0) — ambas probadas por lectura de código

- **(a) App barrida de memoria (proceso muerto, recarga completa):** el viewer se recrea con su
  mapa de aspects VACÍO (`aspects = ConcurrentHashMap<ReaderPage, Float>` es un campo de la
  instancia, `AndroidxWebGpuContinuousViewer.kt:148`) — TODAS las páginas empiezan otra vez en
  el placeholder 0.7. Los ARCHIVOS de imagen sí sobreviven en disco (`ChapterCache.putImage`,
  la misma pieza del Fallo D), pero decodificar+subir a textura lleva su tiempo página a página.
- **(b) Ir a inicio y volver (proceso vivo, Activity recreada):** mismo mecanismo — el viewer
  nuevo nace con aspects vacíos — pero los archivos ya están en el `ChapterCache` y la
  decodificación local es mucho más rápida que la red: la ventana cercana recibe sus aspects
  reales casi de inmediato, y el usuario suele deslizar DESPUÉS. Por eso la vía (b) casi no se
  ve y la (a) es la reportada.

## 1.1 Hipótesis PRINCIPAL (la del usuario, enmienda v2 §1.1a) — CONFIRMADA por lectura de código

**Relayout con crecimiento de páginas POR ENCIMA del ancla.** `relayout()` mide cada página como
`y += pageWidth / (aspects[page] ?: DEFAULT_PAGE_ASPECT)` (`AndroidxWebGpuContinuousViewer.kt:452-458`;
`DEFAULT_PAGE_ASPECT = 0.7f` en `:57`). Una tira a fit-ancho tiene aspecto real 60+: al llegar su
textura mide decenas de veces el placeholder. Tras una reentrada (a), TODAS las páginas por
encima de la guardada están en placeholder; conforme sus texturas llegan (la cola de descarga las
trae AL FINAL, §1.1c) cada `onPageStored` (`:383-393`) dispara `relayout()` — y el documento crece
POR ENCIMA de un `scrollPos` que nadie re-deriva: la única re-derivación del scroll es el bloque
del ancla de restauración (`:465-477`), que SOLO corre con `anchorPending != null`. **Dirección del
salto = a las primeras páginas: encaja** (lo de arriba crece → el mismo `scrollPos` cae cada vez
más atrás).

## 1.1b Qué dispara el PRIMER DESLIZ (§1.1b) — el detonante, con ancla

La capa del gesto CANCELA el ancla por la fuerza: `ScrollableState { delta -> anchorPending = null … }`
(`:115-121`, con el comentario de diseño «once the user moves the strip themselves, the glue no
longer owns where the viewport points»). La entrada abre bien porque el ancla de R2 pega el
viewport a la página restaurada (R2 de entrada FUNCIONA — coincide con el punto 4 del reporte);
pero el primer desliz suelta el pegado **mientras las páginas por encima siguen placeholder**, y
el siguiente `onPageStored` de las de arriba produce el salto. La política de liberación de R2
(`onPageScrolled:507-513`, `ContinuousRestorePolicy.shouldReleaseAnchor`) libera correctamente
cuando el aspect REAL de la página ANCLA llegó — pero no dice nada de las demás: el ancla protege
la ENTRADA, no el resto de la carga (riesgo residual (a) documentado en la fila R2, estimado
entonces como «deriva ≤ ventana de preload»; con recarga completa de reentrada la deriva es TODO
el tramo de páginas por encima — la caída reportada).

**«Solo ocurre una vez» (verificado con ancla):** los aspects NO se persisten (mapa en memoria por
viewer, `:148`); lo que sobrevive es el ARCHIVO en `ChapterCache` (disco) — la segunda entrada
decodifica sin red, los aspects de la ventana llegan antes del primer desliz y no hay ventana de
salto. Además el propio salto termina de descargar las de arriba, que quedan en caché.

## 1.1c La cadena del gesto (§1.1c)

El desliz además mueve el centro → `onPageScrolled` actualiza `current` → `updatePageWindow` pide
la ventana nueva → más `onPageStored` → más `relayout()` DURANTE el gesto (amplifica el efecto
mientras el usuario tiene el dedo en la pantalla).

## 1.2 Gravedad: ¿la posición errónea se GUARDA? (§1.1c de la orden original)

SÍ. Durante el salto, `onPageScrolled` (`:519-531`, con `anchorPending == null` → `restoring =
false`) reporta `reportedPage()` (página temprana) → `activity.onPageSelected`
(`ReaderActivity.kt:837`) → `viewModel.onPageSelected` (`ReaderViewModel.kt:533`) →
`updateChapterProgress` (`:543`) **la guarda**. Igual que en R2: la posición se pierde si el
usuario no la corrige a mano. El FIX A corta el salto y con él el reporte falso.

## 1.3 Veredicto (§1.2)

- **¿Misma política insuficiente o ruta nueva?** Ruta NUEVA. `ContinuousRestorePolicy` cubre solo
  la entrada (hasta que el aspect del ancla llega); el R2b ocurre DESPUÉS — con el ancla ya
  liberado (por gesto `:116` o por política `:513`) mientras el resto del documento sigue
  placeholder. Hace falta un ancla de CARGA: mientras haya placeholders, el relayout preserva la
  página bajo el centro del viewport (página actual + fracción intra-página).
- **¿Afecta al modo paginado?** NO. El paginado no tiene documento continuo bajo un `scrollPos`
  compartido: `relayout`/`offsets`/`aspects`-driven-strip son del continuo
  (`AndroidxWebGpuContinuousViewer.kt:438-478`); en el paginado cada página es su propia pantalla
  y el crecimiento de una página no mueve las demás. La fila queda acotada al continuo.

## 2. Fix (§2, enmienda v2) — dos frentes, un cambio por commit

### FIX A (estructural): ancla de carga durante TODO el periodo de carga

`ContinuousLoadingAnchorPolicy` (pura, JVM): mientras el documento tenga placeholders y no haya
`anchorPending`, cada `relayout()` re-deriva `scrollPos` para que **la página bajo el CENTRO del
viewport conserve su fracción intra-página** — el punto del documento que el usuario está leyendo
no se mueve, venga el crecimiento de donde venga (arriba en cadena, o la propia página del centro
al llegar su textura). Sin placeholders → `null` (scroll libre: comportamiento bit a bit con lo
ganado una vez cargado — REGLA DURA). El ancla de entrada de R2 sigue intacto y con prioridad.

Wiring (`relayout()`): el viewer guarda las alturas del último layout (campo `heights`) para que
el siguiente relayout conozca el layout VIEJO; con layout viejo + nuevo, la policy recoloca el
scroll. `scrollPos` se re-clampa con `maxScrollPx()` como siempre.

### FIX B (orden de carga — la memoria del usuario): down-first estricto

`ContinuousLoadOrderPolicy` (pura, JVM): la cola de descarga prioriza **desde la página de
referencia hacia abajo y las de arriba después** (el contrato del visor antiguo):
`[ref, ref+1 … fin, ref−1 … 0]`. El orden actual del loader era down-first PARCIAL con el vecino
de arriba intercalado (`HttpPageLoader.kt:188-199`: `index, index−1, index+1, +2…fin, arriba
reversed()`); la enmienda pide el contrato estricto: la página `ref−1` va con las de arriba,
después de las de abajo. La cola inicial del `getPages` (`:55`, arranca en la página 0 con chunk
1,1) no conoce la página guardada (la lista de páginas se necesita ANTES de restaurar); el
re-plan del `loadPage` del holder visible la cancela y replanifica down-first — documentado aquí
como carrera conocida, corregida de facto por el replan.

### REGLA DURA (§2 de la orden)

Lo ganado queda INTACTO y con sus tests: fit-ancho+ventana del Fallo F (`LongStripFitPolicy`,
`PagedPagePlacement`), gap entre capítulos (`ContinuousGapPolicy`, V1), R2 de entrada
(`ContinuousRestorePolicy`, V2), hardening R1 (`ContinuousTileSelectionPolicy`, V3/V4). Los tests
nuevos no tocan esas políticas; el wiring del FIX A solo añade la rama `else` del ancla en
`relayout()` y el campo `heights`; el del FIX B solo cambia el ORDEN de la cola de descarga
(misma ventana, mismo rolling-chunked).

### Serie roja red-green (§2 de la orden)

`evidence/r2b-red`: rama con las dos policies EN FORMA BASELINE (el ancla de carga que no hace
nada — comportamiento pre-fix — y el orden intercalado viejo) + los MISMOS tests de la rama del
fix → fallan (la CI de esa rama lo demuestra; misma forma que `evidence/r1r2-red`).

## 3. Test del escenario nuevo (§2 enmienda)

Tests de las policies (JVM): ancla con aspect real (cached) + aspects tardíos en secuencia desde
arriba + (el gesto simulado como relayout sin anchorPending) → sin salto: la página bajo el centro
conserva su fracción intra-página a medida que las de arriba crecen de 0.7 a 60+. Véanse
`ContinuousLoadingAnchorPolicyTest` (6 tests) y `ContinuousLoadOrderPolicyTest` (5 tests).

## 4. Ronda de validación (§3 de la orden)

Punto **V5** de la ronda del visor (`docs/VALIDACION_DISPOSITIVO.md`): dejar un capítulo a mitad
(en EXPERIMENTAL continuo, con tiras largas idealmente) → salir de la app (barrida de memoria
ideal) → volver a entrar → **el primer desliz no salta a las primeras páginas**. V1–V4 siguen
vigentes (no regresar). El OK del usuario cierra la fila (uso diario / ronda V5).
