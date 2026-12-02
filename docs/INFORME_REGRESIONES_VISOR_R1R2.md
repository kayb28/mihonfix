# INFORME_REGRESIONES_VISOR_R1R2 — Líneas negras entre páginas (R1) y caída a la primera página (R2) tras el fix del Fallo F

> **SNAPSHOT CONGELADO** (reglas del sistema documental compactado): se publica una vez; correcciones futuras = nota fechada en append. Todo lo citado fue verificado sobre el git local del fork (main `e3b95ff78` = fork.43; el delta de visor fork.42→fork.43 es vacío — la fork.43 añadió docs+portadas) y sobre el árbol de la ventana `df543f9..e3b95ff78` con `git log`/`git show`. Lo no verificable en este entorno (dispositivo) se marca **[NO VERIFICADO AQUÍ]**.

## 0. Reporte del usuario (sin interpretar, orden §0)

Sobre la build del ciclo del Fallo F (fork.42; la instalable vigente es fork.43 con el mismo visor): visor EXPERIMENTAL — R1 líneas negras ENTRE PÁGINAS (antiguo problema que regresa); R2 al reentrar a un capítulo salta de la posición guardada a la PRIMERA página (variante del viejo Fallo B: antes corría hacia delante, ahora cae al inicio). La compresión de tiras largas YA NO es problema. Ventana declarada: `df543f9` (fork.40, sin síntomas) → actual.

## 1. Bisect de la ventana (§1.0) — qué cambió en el visor

| Cambio | Commit | Qué toca | Efecto sobre R1/R2 |
|---|---|---|---|
| F1: página alta a fit-ancho+ventana, delegación en `LongStripFitPolicy` | `1162a24d8` (merge `697f2a8ad`, PR #21) | ruta PAGINADA del renderer | tiras multitesela legibles: aumenta los quads por página |
| F2: gestos a fit (pan + edge-turn) | `d02783454` | paginado | (sin efecto en continuo) |
| Extracción de la ruta real a `PagedPagePlacement` | `5cd74e749` (ciclo 2, PR #45, fork.42) | paginado | fail-loud POR PÁGINA (no aplica al continuo) |
| **Techo de spec 8192 cuando la lectura de límites falla** | **`f3484e780`** (ciclo 2) | `GpuTilePlanPolicy.kt:23` (COMPARTIDO) | **dispara R1**: una tira de 800×50000 pasa de 4 teselas (16384) a **7** (8192) → dos tiras visibles = 14 quads > 12 |
| `setPage` limpia `placedPages` | `9e9e7bcc7` | paginado | — |
| El continuo (`AndroidxWebGpuContinuousViewer.kt`, `ReaderViewModel.kt`, `ChapterLoader.kt`) | **INTACTO en la ventana** (último cambio `d3255b6d5`, previo a df543f9) | — | R2 no la dispara ningún commit de la ventana: la dispara el NUEVO tamaño real de las tiras |

## 2. R1 — dónde queda el fondo sin cubrir (§1.1)

- El clear del pass pinta TODO el viewport con el color del tema (`backgroundClearValue()` y `loadOp = LoadOp.Clear`, continuo): el fondo CUBRE el hueco — el problema es quads que faltan.
- El frame continuo expande cada página colocada a un quad por tesela (`expandToTileQuads`, `AndroidxWebGpuSurfaceRenderer.kt`) y añade TODAS las teselas de TODAS las páginas visibles sin mirar el viewport, recortando en silencio al presupuesto compartido: `placedPages.filter { !it.image.destroyed }.take(PARAMS_SLOTS)` y `if (quads.size >= maxQuads) break@placed` con `PARAMS_SLOTS = 12`.
- Con el techo 8192 del ciclo 2 una tira larga = 7 teselas; **dos tiras visibles = 14 quads > 12** → las teselas de cola (o la tira siguiente entera) no se dibujan → banda del color del fondo (negro en tema BLACK, `backgroundColor` default `0xFF000000`) «entre páginas», SIN overlay de error porque el estado de página es Drawn.
- La ruta PAGINADA está protegida (fail-loud por página en `PagedPagePlacement.kt:52-55` + unión exacta de teselas con tests): R1 es del continuo.
- El gap fijo `CHAPTER_GAP_FRACTION = 0.1f` entre capítulos del modo CONTINUOUS_VERTICAL (`relayout`, `AndroidxWebGpuContinuousViewer.kt`) pinta una banda legítima del color del tema entre capítulos: es diseño del visor nuevo, NO el síntoma R1 (bandas entre páginas dentro del flujo de lectura), pero IGNORA el ajuste «Gap» del usuario (default 0 desde `92a71bd0e`, el fix histórico de las «barras negras» del modo tira vertical, TRASPASO §23) — anotado como candidato aparte, fuera de este ciclo (§5).

## 3. R2 — la restauración frente al mapeo de la colocación nueva (§1.2)

- El restore del continuo ancla el viewport a la página restaurada (`onCurrentChanged`: `anchorPending = current` + snap a su offset) y `relayout()` re-deriva `scrollPos` desde el offset del ancla mientras `anchorPending != null` — el diseño correcto.
- La condición de liberación del ancla (`onPageScrolled`): solo «ancla centrada + superficie con ancho real». El ancho real no implica forma real: mientras el aspecto del ancla siga siendo el placeholder `DEFAULT_PAGE_ASPECT = 0.7` (la textura aún no llegó), los offsets son decenas de veces menores que los reales de una tira a fit-ancho (aspecto 60+).
- Secuencia del fallo: liberación temprana en el primer `onPageScrolled` → cada `onPageStored` (textura que llega) → `relayout()` SIN ancla → la tira crece bajo un `scrollPos` huérfano → el viewport cae en una página temprana (típicamente la 1) → `reportedPage()` (regla P1, `ContinuousPageReportPolicy`) la reporta → `activity.onPageSelected` → `updateChapterProgress` **la guarda** — la posición se pierde para siempre.
- Fragilidad previa (`d3255b6d5`, familia del Fallo B), benigna con páginas normales (placeholder 0.7 ≈ aspecto real) y fatal con tiras desde que el fix del Fallo F las renderiza a fit-ancho. El usuario la experimenta como regresión de ventana: correcto — el disparador del cambio de tamaño es de la ventana.
- El paginado restaura por página (`requestedPage` en `setChapters`) y no cae a la 1: su limitación conocida es otra (la ventana intra-tira no se guarda; reentra al TOPE de la página guardada, `resetZoom` + `baseOffsetY` top-pinned) — NO es el síntoma reportado.

## 4. Veredicto (§1.3)

**No es el mismo commit, sí la misma ruta (el continuo del EXPERIMENTAL).** R1 la dispara `f3484e780` (techo de spec 8192 → 7 teselas por tira → presupuesto compartido de 12 quads truncado en silencio); R2 es la carrera preexistente del ancla hecha fatal por las tiras a fit-ancho de la misma ventana. Modos afectados: **continuo (webtoon / vertical continuo)**; el paginado queda protegido por el fail-loud del ciclo 2 y por los tests de unión exacta de `PagedPagePlacement`.

## 5. Fix (§2) — dos cambios, un cambio por commit

1. **R1** — `ContinuousTileSelectionPolicy` (policy pura + tests): el frame continuo dibuja SOLO las teselas que intersecan el viewport NDC (una pantalla sostiene partes de unas pocas páginas) y un desbordamiento real tras el recorte **falla alto** (sesión degradada, nunca banda silenciosa). El renderer delega en la policy. REGLA DURA: `LongStripFitPolicy`/`PagedPagePlacement` y sus tests quedan intactos; se añaden los tests de selección que faltaban.
2. **R2** — `ContinuousRestorePolicy` (policy pura + tests): el ancla no se libera hasta que el aspecto REAL de su página llegó (`aspects[page] != null`); la cola sigue pegada a su página mientras la tira crece.

Serie roja por comportamiento: `evidence/r1r2-red` (policies en forma baseline + los mismos tests; 3 tests fallan). Riesgos residuales (honestos): (a) tras liberar el ancla, los aspectos de páginas POR ENCIMA pueden seguir llegando y mover el documento ligeramente (deriva ≤ ventana de preload, preexistente, no cae a la 1); (b) si la textura del ancla nunca llega, el ancla mantiene su pegado en los relayout que sigan ocurriendo y la página muestra su estado de carga — aceptable frente a perder la posición; (c) el fail-loud de R1 deja el frame sin dibujar hasta que el usuario sale de la zona — inalcanzable en lectura real tras el recorte (≤12 teselas intersecando viewport exige >8 páginas simultáneas en pantalla).

## 6. Ronda de validación (§3 de la orden)

Ronda del visor a 3 puntos (nueva sección en `docs/VALIDACION_DISPOSITIVO.md`): R1 sin líneas · R2 restaura la posición · tira larga sin regresión (REGLA DURA). El OK del usuario cierra las dos filas nuevas de `docs/PROBLEMAS.md`.

---

## Nota (2026-12-02, enmienda v2 a la orden R1/R2): el síntoma es el GAP entre capítulos — FIX 0

**Re-chequeo del usuario (la V4 de la ronda, respondida antes de la build):** las líneas son ENTRE CAPÍTULOS, solo en algunas fronteras (dos títulos comprobados) → PROMUEVE el candidato §2 de este informe (el gap fijo que ignora el ajuste «Gap»). El diagnóstico R1/R2 de arriba no cambia: el truncamiento silencioso del presupuesto (R1) queda como HARDENING — su firma (bandas grandes) no coincide con las rayas finas reportadas — y R2 sigue siendo real.

**Causa con anclas (estado pre-fix, base `e3b95ff78`):** `relayout()` en `AndroidxWebGpuContinuousViewer.kt` pinta el gap SOLO en las transiciones de capítulo — `if (lastChapter != null && page.chapter !== lastChapter) y += gap` (:439-440) — con `val gap = if (useGap) width * CHAPTER_GAP_FRACTION else 0f` (:432) y `CHAPTER_GAP_FRACTION = 0.1f` fijo (:58-59): un 10 % del ancho de superficie ignorando el ajuste «Gap» del usuario (`ReaderPreferences.kt:223`, `webgpu_continuous_gap`, 0..100, default 0 desde `92a71bd0e` — el fix histórico de las «barras negras», TRASPASO §23). Esa franja no pertenece a ninguna página: solo la pinta el clear del frame (color del tema) → la banda/línea negra ENTRE CAPÍTULOS reportada. La reaparición es literal: el visor nuevo endureció como constante fija justo lo que el ajuste del usuario dejaba en 0.

**Condición de visibilidad (POR QUÉ solo en algunas fronteras):**
1. Solo las transiciones ENTRE capítulos llevan gap (ancla :439-440): las fronteras página-a-página dentro de un capítulo van pegadas (offsets contiguos, sin franja) → sin línea. En la tira solo conviven 2 transiciones (prev→curr y curr→next).
2. Los anchos/escalados de las vecinas NO explican la variación: la tira es a ancho único (`stripPageWidthPx()`, :621) — todas las páginas comparten ancho y escala; descartado.
3. Estado de carga: una frontera solo existe cuando ambos capítulos vecinos tienen páginas en la tira (prev/curr/next en `relayout()`); y mientras la primera página del vecino no tiene textura, `drawVisible()` no la coloca (`?: continue`, ~:587) → su extensión también queda en color de fondo y la franja se ve MÁS ANCHA transitoriamente, cerrándose al cargar. → Por eso «solo en algunas fronteras» y con aspecto variable (raya fina o banda más ancha) según qué había cargado a cada lado.
4. La V4 de la ronda de dispositivo (describir la línea en fronteras con y sin rayas: fija/banda, ancho) cierra esta condición con datos.

**FIX 0 (rama `fix/regresiones-visor-r1r2`, PR #48):** `ContinuousGapPolicy.chapterGapPx(useGap, gapPercent, surfaceWidthPx) = if (useGap) surfaceWidthPx * gapPercent / 100f else 0f` — el gap sigue el ajuste «Gap» (default 0 → sin banda); `CHAPTER_GAP_FRACTION` sale de relayout. El valor se lee de `activity.settingsViewModel.webgpuLongStrip` (la misma lectura del HQ: `continuousGap / 100f`, `WebGpuViewer.kt:998-999`) y un cambio del ajuste re-layouta y redibuja en vivo (`collectChanges`, patrón de `WebGpuViewer.kt:917-921`). REGLA DURA: la colocación fit-ancho+ventana y R2 quedan intactas (la línea del gap en relayout es ortogonal al cálculo de aspects/offsets y al ancla).
