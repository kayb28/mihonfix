# Changelog

## [Mihon Fix fork.83 — Vista previa en opciones y contador siempre visible] - 2026-12-13

> Dos reportes del dueño probando fork.82 (2026-12-13). Detalle por commit: tramos de `docs/REGISTRO.md`.

### Added
- **Vista previa en la hoja de opciones del selector manual (PR #151):** en «Elige la coincidencia», la pulsación larga sobre una opción abre la ficha del candidato para inspeccionarla antes de elegir — el mismo par de gestos que la búsqueda manual del modo automático. El toque rápido sigue eligiendo y respetando la elegibilidad (una ficha rota se puede mirar, no elegir). String nueva base/es con la pista del gesto.

### Fixed
- **Contador de actualización intermitente (PR #153, re-aplicación de la #152):** la línea «X de Y títulos · Filtros: …» de la notificación de actualización solo se veía en huecos de la ronda: es el texto corto y el BigTextStyle de títulos en curso lo tapaba siempre que había un título en vuelo. Ahora la línea encabeza el texto expandido, encima de los títulos, y se ve durante toda la pasada.

## [Mihon Fix — Contador de fuentes instaladas] - 2026-12-13

> Encargo del dueño (2026-12-13): saber cuántas fuentes reales hay instaladas. Su cuenta por prefijo de paquete (406, solo tachiyomi) y la hoja de desactivación en lote (1.452) no coinciden, y las fuentes nuevas de keiyoushi quedan fuera de la primera. Nueva pantalla de solo lectura en Ajustes → Biblioteca → «Fuentes instaladas»: total de instaladas, total de activas (idioma habilitado y no desactivada, la misma regla de la lista de fuentes habilitadas) y desglose por idioma. Sin red, sin toggles. Re-aplicación sobre el main con las correcciones fork.80 (la rama original conflictuó en docs). Detalle por commit: tramo de `docs/REGISTRO.md`.

### Added
- **`fork.core.sources.SourceInventory`** (policy pura JVM, ADR-001): instaladas/activas/stubs y desglose por idioma; la fuente local no cuenta como fuente en línea; 5 tests JVM.
- **Ajustes → Biblioteca → «Fuentes instaladas» (nueva pantalla):** totales y desglose por idioma desde `SourceRepository` + `SourcePreferences`; lectura única en segundo plano.
- **i18n:** 6 cadenas nuevas en base y es (paridad de claves).

## [Mihon Fix — Correcciones de la prueba en dispositivo] - 2026-12-13

> Reporte del dueño (2026-12-13, con capturas) tras probar fork.80. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Fixed
- **Opciones con 0 capítulos (selector manual):** el total de capítulos de cada opción sale de la ficha destino ya bajada para calificar (`candidateUpdate.chapters`, el mismo fetch de los gates) — no de la fila local recién creada sin capítulos. Cero pedidos nuevos por opción.
- **Botón «Ver opciones» vertical:** el slot derecho de la fila (weight 0.2f ≈ 30dp) dibujaba el texto letra por letra; pasa a icono (`FormatListBulleted`), el botón con texto queda en el panel central donde cabe horizontal.
- **Duplicados sin ver ficha:** cada copia lleva «Ver ficha» (abre la ficha del título) para decidir antes de quitar; la eliminación sigue detrás de su diálogo de confirmación.
- **«God Of War» confirmado por título:** misma fuente + mismo título ahora exige descripción comparable en todas las copias del grupo; sin ella la señal degrada a «mismo título, verificar» — nunca confirmado. Confirmado solo con descripción idéntica del párrafo entero o misma fuente+mismo título con descripciones comparables.

### Added
- String `library_duplicates_view_sheet` («Ver ficha») en base y es.
- 2 tests JVM nuevos en `LibraryDuplicatesPolicyTest` (caso asimétrico del dueño + degradación con misma fuente); 9 en total.


## [Mihon Fix — Migración masiva con selector manual (interruptor «Selector automático»)] - 2026-12-13

> Encargo del dueño (2026-12-13): no cambiar lo que la app busca ni cómo filtra — cambiar lo que muestra y quién elige. Interruptor «Selector automático» en la hoja de migración masiva, encendido por defecto (comportamiento actual intacto, trazabilidad fork.77 incluida). Apagado: la pasada busca y filtra exactamente igual (P6 + gates + calificación, umbrales intactos) pero NO auto-selecciona — cada título resuelto ofrece «Ver opciones»: las coincidencias ya filtradas con portada, fuente, título y total de capítulos (el ganador automático primero, marcado), y la elección del dueño aterriza como pick manual que respeta toda la trazabilidad (plan origen→destino con capítulos antes/después antes de confirmar). Regla estricta intacta: una coincidencia solo por descripción se ofrece y es elegible A MANO en su fila (elegirla ahí ES la selección explícita que la regla exige); jamás auto-seleccionada en ningún modo. Una ficha destino que no carga se ofrece con «La ficha no carga» y no es pulsable hasta que cargue o se reintente. El total de capítulos por opción sale de la ficha ya bajada para calificar (el mismo getMangaUpdate único del pick): cero pedidos nuevos por opción. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Added
- **`fork.core.migration.ManualSelectionPolicy`** (policy pura JVM, ADR-001): el orden de la oferta (ganador automático primero, exactas antes que fuzzy, luego similitud; dedupe por URL) y las reglas de elección (`isChoosable` — todo elegible salvo una ficha destino rota); 5 tests JVM.
- **Migración masiva, modo manual:** `SmartSourceSearchEngine.regularSearchOptions` expone TODOS los supervivientes P6 de la pasada con `autoPick`; el ViewModel corre por opción los mismos gates y el mismo getMangaUpdate único; `SearchResult.ChooseDestination` en la fila + `MigratingManga.options`.
- **UI:** interruptor «Selector automático» (default ON) en la hoja de migración; «Ver opciones» (botón y menú de fila) abre `MigrationOptionsSheet` con portada, fuente, título y total de capítulos de cada opción; tocar una la elige para aplicar.
- **i18n:** 8 cadenas nuevas en base y es (paridad de claves).
## [Mihon Fix — Detector de géneros de la biblioteca: ajustes de solo lectura] - 2026-12-13

> Encargo del dueño (2026-12-13): una pantalla en Ajustes que lea las fichas de TODOS los títulos guardados en la biblioteca y muestre la lista completa de categorías/géneros distintos presentes, ordenada alfabéticamente, con el total — sin frecuencias, sin red (solo lo ya guardado; un título sin géneros guardados no aporta), sin tocar nada. Nueva fila «Géneros de la biblioteca» en Ajustes → Biblioteca (grupo «Categorías») que abre una pantalla propia: la lectura de todas las fichas corre UNA vez en `Dispatchers.IO` con el indicador estándar de carga (la interfaz nunca se congela, biblioteca del dueño ~2.689 títulos), y muestra el total + la lista alfabética. La deduplicación (policy pura `fork.core.genres.GenreCatalog` en `fork-core`, ADR-001) pliega minúsculas y acentos — «Acción» y «accion» son UNO — mostrando la forma más común (la primera vista desempata), y el orden alfabético corre por la clave plegada («Épsilon» se ordena con las e, no tras la z). Nomenclatura deliberada: «categorías» ya significa las colecciones del usuario en Mihon; la UI usa «géneros», el campo de las fichas de donde salen. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Added
- **Ajustes → Biblioteca → «Géneros de la biblioteca» (nueva pantalla):** total de géneros distintos + lista alfabética de los géneros guardados en las fichas de toda la biblioteca; solo lectura, sin pedidos de red; biblioteca vacía y títulos-sin-géneros con mensaje propio.
- **`fork.core.genres.GenreCatalog`** (policy pura JVM, ADR-001): fold minúsculas/sin acentos para deduplicar, forma más común mostrada (primera vista desempata), orden alfabético por la clave plegada; 6 tests JVM.
- **i18n:** 5 cadenas + 1 plural nuevos en base y es (paridad de claves).

## [Mihon Fix — P6-bis «búsqueda»: el filtro de relevancia llega a la búsqueda global y a la de migración] - 2026-12-10

> Continuación de la fila «Resultados de búsqueda irrelevantes — fuentes que responden a una consulta con su catálogo completo aunque no tenga nada que ver con el título buscado» del `docs/PROBLEMAS.md` (reporte del usuario sobre fork.71: con «Filtrar resultados irrelevantes» ON y con OFF, los mismos 18 resultados irrelevantes en la búsqueda global de Explorar y las mismas 24 coincidencias en la búsqueda de migración). Causa raíz [V]: la búsqueda global y la de migración llaman `source.getSearchManga` DIRECTO (`SearchViewModel.kt:170`; `MigrateSearchViewModel` hereda `search()` sin override) y JAMÁS pasan por `SourceSearchPagingSource.postFilter`, el ÚNICO punto donde el P6 (fork.58, PR #68) había cableado `SearchRelevancePolicy` — el diagnóstico original del P6 («browse y la búsqueda global pasan TODOS por `BaseSourcePagingSource.load`») era FALSO y queda corregido en la entrada del 2026-12-06 de este archivo y en la fila de `docs/PROBLEMAS.md`. Fix en rama `fix/p6-filter-global-migration-r2` (re-aplicación de la PR #115 — serie original `2dd31a525`, base `b8e53f3f6` — re-aplicada sobre main `37b65b044` el 2026-12-11 tras el conflicto de docs de la #115 con el sync #116 y el bump #117; SIN MERGE hasta orden del dueño; sin bump de versionCode): cable único en `SearchViewModel.search()` tras `applyEnabledContentFilters` — MISMA policy y MISMA tolerancia (AL MENOS UN token significativo; query sin tokens significativos jamás filtra), criterio SOLO por TÍTULO (sin fetch de descripciones: una búsqueda global ya abaniza sobre todas las fuentes habilitadas) y el MISMO log INFO «SearchFilter:» por descarte; un solo cable cubre AMBAS pantallas porque ambas heredan `search()`. Los motores de fondo (reparador de enlaces, `SmartSourceSearchEngine`, `RepairLinksViewModel`) siguen llamando `getSearchManga` DIRECTO con su scoring propio (INTOCABLE, R10). Detalle y estado: tramo de `docs/REGISTRO.md`.

### Fixed
- **Búsqueda global (Explorar):** con «Filtrar resultados irrelevantes» ON, la respuesta de catálogo completo de una fuente se reduce a los títulos que comparten al menos un token significativo del query (la fuente sin coincidencias queda vacía, al fondo); con OFF, bit a bit como antes.
- **Búsqueda de migración:** mismo cable heredado de `search()` — las 24 coincidencias irrelevantes dejan de aparecer con el interruptor ON.
- **Tests de cableado de la nueva ruta** (`GlobalSearchRelevanceWireTest`, :app, primer test de ViewModel del módulo): filtro ON filtra el catálogo completo hasta los títulos relevantes · filtro OFF pasa bit a bit (conducta pre-fix) · query sin tokens significativos jamás filtra a través de la ruta.

## [Mihon Fix — Reparador: motivo del fallo clasificado + botón «Reportar error»] - 2026-12-10

> Fila de mejora del `docs/PROBLEMAS.md` (solicitud del usuario 2026-12-09): los ítems de error del reparador mostraban «Fallo»/«Error de búsqueda» a secas. Ahora cada ítem SEARCH_ERROR/FAILED muestra el MOTIVO clasificado por una policy pura en `fork-core` — «Enlace caído» (HTTP 404/410), «Fuente caída» (otros 4xx/5xx), «Sin conexión», «Tiempo de espera agotado» o «Error desconocido» — junto a la(s) fuente(s) culpables y el mensaje técnico exacto debajo; y junto a Reintentar hay un botón «Reportar error» que compone el reporte en texto plano y lo entrega al share sheet del sistema (`Intent.createChooser`) — la app NO envía nada a ningún servidor. Fila SIGUE ABIERTA hasta la validación en dispositivo. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Added
- **`fork.core.repair.RepairFailureReasonPolicy`** (policy pura JVM, regla de policies del ADR-001): clasifica el Throwable capturado de cada pase (exacto / profundo / fuentes cruzadas) y conserva el mensaje técnico; 14 tests.
- **UI del reparador:** motivo + «Fuente(s): …» + mensaje técnico bajo SEARCH_ERROR/FAILED; botón «Reportar error» (icono BugReport) junto a Reintentar; reporte en texto plano con título/manga/estado/motivo/fuentes/mensaje técnico.
- **i18n:** 8 cadenas nuevas en base y es (etiquetas del motivo, fuentes, «Reportar error», título del chooser).

## [Mihon Fix — T-15.5: DomainOverrideStore a fork-core (escalada 3 de 3)] - 2026-12-10

> Infraestructura (ADR-001), cero cambio de conducta: las decisiones del conjunto de reglas del override de dominios (par exacto + gemelo www. de P8-fix2, borrado del par, lookup exacto case-insensitive) viven en `fork-core` (`DomainOverrideRuleStore`) con un puerto de dos funciones (`loadRules`/`saveRules`); el `DomainOverrideStore` de core/common queda como el adaptador de persistencia (preferencia JSON vía PreferenceStore) con la API pública intacta — NetworkHelper y los ViewModels no cambian. Tests: los contratos D1/P8-fix2 en fork-core por un puerto en memoria; el test end-to-end de core/common queda como está (certifica el adaptador). PR SIN MERGE hasta orden del usuario. Con esta, las 3 escaladas del ADR-001 quedan ejecutadas en PRs propias. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Changed
- **`fork.core.network.DomainOverrideRuleStore`:** upsert/delete/twin/lookup mudados verbatim a `fork-core`; el adaptador core/common conecta la preferencia al puerto con una lectura y una escritura, y el test end-to-end con `InMemoryPreferenceStore` sigue pasando sin cambios.

## [Mihon Fix — T-15.5: MigrationGuardPolicy a fork-core (escalada 2 de 3)] - 2026-12-10

> Infraestructura (ADR-001), cero cambio de conducta: los guards puros de la migración (P0-2 target sin capítulos, P0-3 favoriteAt del target, P0-4/T-X2 plan de tracks, R6 replace efectivo, P0-5 maxChapterRead) viven en `fork-core` con el seam genérico en los tracks (`TrackOutcome<T>` — la policy solo los mueve) y `ChapterReadFacts` (los tres hechos que P0-5 lee de un Chapter); `MigrateMangaUseCase` solo cambia un map y dos imports. Tests: aserciones verbatim en fork-core (fixtures por el seam); policy y test salen de app. PR SIN MERGE hasta orden del usuario. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Changed
- **`fork.core.migration.MigrationGuardPolicy`:** las decisiones mudadas verbatim a `fork-core` (Kotlin JVM puro); el use case aplatona su lista de Chapter con UN map al seam y cierra `KeptUnmigrated<Track>` — ningún modelo de upstream entra al módulo.

## [Mihon Fix — T-15.5: LibraryUpdateScope a fork-core (escalada 1 de 3)] - 2026-12-10

> Infraestructura (ADR-001), cero cambio de conducta: las decisiones puras del scope («Actualizar biblioteca según filtros», regla de categorías, transporte del scope T-X7 y arranque manual T-X8) viven en `fork-core` con el seam `FilterTriState` (espejo del TriState/`applyFilter` de upstream, que vive en módulos no puros); el lado app queda como puerto (data class con TriState de upstream + `entries()` del domain), y los 3 call sites (LibraryViewModel, LibraryUpdateWorker, SettingsLibraryScreen) no cambian ni una línea. Tests: los puros en fork-core con aserciones verbatim; el puerto con los de entries + 2 del seam. PR SIN MERGE hasta orden del usuario. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Changed
- **`fork.core.library.LibraryUpdateScope`:** ids/passesCategoryRule/autoScope/activeFilterLabels + `ScopeTransport`/`ManualStart` mudados verbatim a `fork-core` (Kotlin JVM puro); el archivo app queda como adapter con la conversión TriState→FilterTriState en las delegaciones y `entries()` (el aplanado que lee LibraryManga/SManga/isLocal). ManualStartTest y ScopeTransportTest salen de app (viven en fork-core).

## [Mihon Fix — Búsqueda por descripción: manual en Explorar y por fila en migración] - 2026-12-10

> Las descripciones se mantienen entre fuentes mucho más que los títulos (que a veces cambian de idioma). Nueva policy pura `DescriptionSearchPolicy` (fork-core) con 3 modos — TITLE (P6 intacto, default), TITLE_OR_DESCRIPTION (solo rescata) y DESCRIPTION (sustituye el título) — umbral similitud ≥ 0,6 o ≥ 4 anclas. Explorar: ajuste en Ajustes → Explorar junto a «Filtrar resultados irrelevantes» (detalle solo para indecisos, máx. 6 por página). Migración: acción POR FILA «Buscar por descripción» en el menú de la fila, con insignia «Coincide por descripción» (la pasada automática no cambia). REGLA ESTRICTA: un acierto por descripción nunca entra en bulk por el tick «Include non-exact matches», solo por selección explícita de fila. Rama `feature/description-search`, PR SIN MERGE. Fila nueva en `docs/PROBLEMAS.md`, ABIERTA hasta la validación en dispositivo. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Added
- **Búsqueda por descripción en Explorar:** modo TITLE / TITLE_OR_DESCRIPTION / DESCRIPTION en Ajustes → Explorar; el fetcher trae la descripción solo para indecisos (máx. 6 por página, 3 concurrentes, 6 s, caché 300).
- **Búsqueda por descripción por fila en migración:** «Buscar por descripción» en el menú de la fila (solo sin coincidencia preseleccionada) + insignia «Coincide por descripción»; compuerta de metadatos informativa, capítulos se mantiene; nunca entra en bulk por el tick.

## [Mihon Fix — Actualización automática filtrada: el scope respeta las categorías] - 2026-12-10

> Con filtro de biblioteca activo, la automática (camino 2, PR #95) tomaba la rama de mangaIdSet y se saltaba las reglas de categorías incluidas/excluidas. Fix: la regla es una función pura (`LibraryUpdateScope.passesCategoryRule`) que usan el else del pase global y el scope automático — el scope es la intersección (categorías ∩ ids del filtro). La manual explícita y las pasadas por categoría/fuente no cambian; sin filtro activo, pase completo como hoy. Fila nueva en `docs/PROBLEMAS.md`, ABIERTA hasta la validación en dispositivo. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Changed
- **El scope automático filtrado respeta las categorías:** `LibraryUpdateScope.autoScope` aplica `passesCategoryRule` (misma semántica que el else del pase global: incluida vacía o con intersección, excluida jamás); `LibraryUpdateScope.Entry` lleva ahora las categorías (`entries()` las rellena) y el else del worker usa la misma función, así que ambos no pueden divergir. 8 tests nuevos (serie roja primero, 26/26 en harness JVM local con kotest 6.2.6).
## [Mihon Fix — Dual unificado HQ + experimental (TAREA 2)] - 2026-12-10

> Un solo ajuste «Diseño de página» (OFF/ON/AUTO) para STOCK, HQ y EXPERIMENTAL paginado, con migración one-shot de los dos ajustes viejos. Rama `feat/dual-unificado-hq-experimental` (base main `369597104`), SIN PUSH por falta de `GIT_TOKEN`, SIN MERGE; fila A11 de `docs/PROBLEMAS.md` SIGUE ABIERTA hasta la ronda «Doble página» ampliada × 3 visores sobre fork.70. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Changed
- **Ajuste único `dualPageMode`:** OFF = página única, ON = doble página, AUTO = doble solo en apaisado. Una sola fila en los ajustes del lector; la fila «Dual page view» del HQ desaparece (su vista previa sigue el ajuste único). Migración one-shot: cualquier dual legacy → ON; si no, WIDE legacy → AUTO; si no, OFF; nunca sobrescribe una elección guardada.
- **Policy extendida (`DualPageLayoutPolicy`):** `PageKind {NORMAL, WIDE, TALL}` — una tira larga (h > 2w) va SOLA en los tres visores (cierra en código el fallo de la ronda fork.69: dos tiras aplastadas lado a lado en HQ); `shouldPair(mode, w, h)` decide por visor y orientación.
- **Stock:** reporta kinds (no solo ancha) y lee `dualPageMode` + `shouldPair`; sin cambio de conducta salvo que las tiras largas ya no se emparejan.
- **HQ:** empareja por slots de la policy — el progreso reporta la página LÍDER del par, la portada empareja por defecto (salvo shift) y el umbral de spread pasa a 1.0. El toggle de shift re-empareja en vivo.
- **Experimental paginado:** empareja por slots por capítulo; el spread se dibuja con dos `PageDraw` (líder a la derecha en R2L), zoom/pan de la unidad, hi-res solo en la mitad líder (v1). La navegación avanza por slots, también entre capítulos.
- **D9 — ajuste a pantalla forzado en paginado:** el pager stock y las mitades del dual fuerzan FIT_SCREEN; en HQ los overrides de ampliación quedan solo para el continuo. Es lo que pidió el usuario: la página cabe entera en cualquier dispositivo, en horizontal y en vertical.

## [Mihon Fix — Actualización automática respeta los filtros de la biblioteca (camino 2)] - 2026-12-10

> Camino 2 aprobado por el usuario (2026-12-09 23:44 −03): la automática cada 12 h pasa por los 2689 títulos aunque con los filtros aplicados queden 1350 — el worker nunca leía los 6 filtros de vista. PR #95 mergeada con merge-commit `369597104` (2026-12-10); fila nueva «Actualización automática ignora los filtros de vista» en `docs/PROBLEMAS.md`, ABIERTA hasta la validación en dispositivo. Detalle por commit: tramo de `docs/REGISTRO.md`.

### Changed
- **El pase automático recomputa su scope desde los filtros guardados:** `LibraryUpdateWorker.computeAutoScope` + `LibraryUpdateScope.autoScope` (null = sin filtro activo → pase completo como hoy) — los mismos 6 filtros y la misma semántica TriState que la acción manual P4; la manual pasa a construir sus entries por el mismo `entries()` compartido, sin cambio de conducta.
- **Los 4 criterios inteligentes siguen aplicándose SOBRE el scope filtrado:** solo el scope explícito manual corre sin ellos; el automático filtrado es un pase PARCIAL (`isFullPass` false) — su almacén de errores no borra los de los títulos fuera del scope.
- **Indicador visible:** Ajustes → Biblioteca nombra los filtros activos junto al intervalo (o que revisa toda la biblioteca); la notificación de progreso añade «· Filtros: …» al «X de Y títulos»; el worker deja la línea de log con el tamaño del scope. Sin filtros activos el comportamiento es bit a bit el de hoy; la manual global y las de categoría/fuente no cambian.

## [Mihon Fix — EXPERIMENTAL/GLES (CICLO LIVE ciclo 2): la capa live estaba MUERTA para los gigantes en fork.68 — el candidato y la geometría de región leen el MARCO DEL ARCHIVO, no el piso guardado] - 2026-12-09

> Reporte de dispositivo del usuario sobre fork.68 (2026-12-09, hora local São Paulo): «ya probé la build no hay más negro pero la calidad baja aún continúa» — y, tras la búsqueda de amplio espectro del turno: «están los datos pero aún así no se puede arreglar? Por qué no lo intentas?». Se intentó, y la causa raíz era de CABLEADO, no de raza: en fork.68 los gigantes cabalgan el piso blando de 1 tesela (p2 800×49740 → 200×12435, sample 4 — la garantía universal del CICLO LIVE) y la capa live ES la entregadora de la resolución nativa… pero `refreshHiResFloorsOnce` alimentaba `floorNeeded` con las dims de la IMAGEN GUARDADA. La garantía de 1 tesela reduce cada gigante HASTA QUE CABE en una textura — eso es exactamente lo que lo hace 1 tesela — así que las dims guardadas jamás dicen «más alto que una textura»: `frameExceedsOneTexture` SIEMPRE falso para el piso → la capa no se enganchaba para NINGÚN gigante, toggle ON o OFF (el default ON de fork.68 no podía notarse) → el piso blando dibujaba solo, para siempre. Y de haber corrido, su geometría (`visibleFrameRect`/`regionForLive`) cortaba contra el marco del PISO, no el del archivo — región desalineada de todos modos. Doble defecto de MARCO, no de mecanismo: el mecanismo LIVE (needsRefresh, márgenes de lectura, swap atómico, techo de 1 tesela 4096) estaba bien y queda INTACTO, igual que `GlesSurfaceRenderer` (la tesela sigue siendo la única forma de draw probada en el dispositivo). Fix en rama `fix/gles-live-marco-archivo` sobre main `54c31cb46` (fork.68): (1) `pageFrameRefs` (nuevo, `AndroidxWebGpuBaseViewer`) — el decode registra la REFERENCIA del archivo por página (el header del archivo, o el del decoder sin él), espejando el ciclo de vida de `gpuImages` (store en `storeImage` desde los TRES motores de decode, trim en `trimCache`, clear en surfaceCreated/surfaceDestroyed/destroy); (2) `TallPageHiResPolicy.needsOverlay` + `overlayFrame` (nuevas, puras) — el candidato y TODA la geometría corren en el MARCO DEL ARCHIVO: la referencia orientada al espacio del decoder cuando el header crudo trae el cuarto de vuelta EXIF, el marco guardado cuando falta o es inconsistente (jamás peor que fork.68); (3) `TallPageHiResPolicy.placementRect` (nueva, pura) — la tesela nítida aterriza sobre su franja PROPORCIONAL del marco guardado (el espacio que el placement del wrapper mapea; el wrapper sigue page-shaped exacto y el guard del paginado lo compara contra la página); (4) el paginado dispara el pulso DESPUÉS de la instantánea (`renderCurrentPage` → `hiResMotionPulse` en `onPageStored` — la forma at-rest del «solo dibuja cuando muevo la pantalla»); (5) S1DIAG: la línea `hi-res live` trae ahora `marco=WxH (piso WxH)` — la ronda lee QUÉ marco usó la capa. Fila ABIERTA hasta la re-ronda «GLES» sobre la build que incluya este merge (checklist en `docs/VALIDACION_DISPOSITIVO.md`).

### Changed

- `AndroidxWebGpuBaseViewer`: `pageFrameRefs` — la referencia del archivo por página, grabada en el `storeImage` de los tres motores de decode (escalera full-frame con `refWidth/refHeight`, fallback BitmapFactory, ensamblado por regiones con las dims del decoder) y espejada en trim/clear; `refreshHiResFloorsOnce` resuelve el marco con `overlayFrame`, decide con `needsOverlay`, corta la región en el marco del archivo y coloca la tesela con `placementRect` (el decode sigue con su rect de archivo y el wrapper con los dims del piso — el renderer INTACTO). `decodeHiResRegion` recibe (región del archivo, rect de colocación, wrapper del marco guardado). S1DIAG `hi-res live marco=WxH (piso WxH) región …`.
- `TallPageHiResPolicy`: `needsOverlay` (el candidato lee el marco del ARCHIVO — la firma del bug como contrato: el piso 200×12435 CABE en una textura, el archivo 800×49740 NO) + `overlayFrame` (la referencia orientada al EXIF del decoder; el marco guardado si falta o es inconsistente) + `placementRect` (la franja proporcional del marco guardado, ceil incluido y dentro del marco).
- `AndroidxWebGpuViewer` (paginado): `onPageStored` dispara el pulso DESPUÉS de `renderCurrentPage` — el pase en reposo no corre contra una instantánea vieja.

### Added

- `TallPageHiResPolicyTest` serie «ciclo 2» (contrato 6): el candidato lee el marco del ARCHIVO (gigante de piso → capa SÍ; normal → NO; teselada → NO; límite ilegible → suelo spec 8192) · `overlayFrame` (sin referencia → guardado; proporcional → referencia; cuarto de vuelta EXIF → ORIENTADA; inconsistente y degenerados → guardado; 1:1 → su propio marco) · `placementRect` (franja exacta del peldaño x4; franja a mitad de tira; ceil de la última franja DENTRO del marco — 12001/435/12436 verificado en fracciones exactas; degenerado pasa tal cual). 26/26 verdes en harness JVM local (kotlinc 2.1.0 de sesión — CI manda) + verificación Python de la aritmética.

**PR #79 mergeada con merge-commit `5df3d32b3` (commits conservados — fix · contratos · docs de rama; CI doble verde de la rama: Build APK `48201776343` con Spotless & Unit Tests + Build & Test `48201838252`; bump versionCode 68→69 + marcadores build-state en los 4 docs vivos DENTRO del merge-commit, Regla 1, UN push) → build `v0.21.3-fork.69` (versionCode 69, APK `MihonFix-0.21.3-build-5df3d32-20261209-0116-arm64.apk`, sha256 `c267ac6b0deab2b3ce423974452a6bc7d8c2055dfda867bfef1861fcee1fbc55`, certSha256 `DE7889F3…296AD0` ESTABLE — instala ENCIMA de fork.68); doble verde completo de main sobre `5df3d32b3`: Build & Test `48203439841` + Build APK `48203440063`. HQ y STOCK: CERO líneas suyas tocadas (R10). Detalle por commit y resolución del merge: mensaje del merge-commit `5df3d32b3` y entrada de REGISTRO.**

## [Mihon Fix — EXPERIMENTAL/GLES (CICLO LIVE): gigantes negras en los verticales de fork.66 — la capa hi-res pasa de «en reposo» a VIVA y el piso de 1 tesela vuelve a ser universal] - 2026-12-09

> Reporte de dispositivo del usuario sobre fork.66 (2026-12-09, con volcado S1DIAG 2026-12-08 18:32 y capturas): «Páginas negras… cuando activo esa función [«Páginas altas nítidas en reposo»], el visor dibuja — solo que cada que muevo la pantalla deba de hacerlo; sin esa función el visor dibuja las páginas pequeñas… pero las grandes quedan en negro». El volcado es concluyente: en webtoon, las gigantes p2 800×50000 (route=region tiles=13) y p3 800×44615 (tiles=11) planificaron, decodificaron y subieron 24/24 bandas «texture ok» con colocación correcta (aspect=0.016 pageHeight=76250) — y quedaron NEGRAS mientras p1/p4/p5 (full-frame de 1 tesela) dibujaban en la MISMA sesión; con el toggle hi-res en ON la página dibuja (la tesela suelta del overlay) pero el overlay se suelta en cada movimiento y re-aplica solo en reposo. La teoría «el bug multi-tesela vivía en androidx.webgpu» quedó FALSADA: el draw multi-tesela está muerto en los verticales de este dispositivo a través de DOS backends (Fallo I androidx.webgpu fork.52 · fork.66 GLES); la lectura verificada del motor del HQ (ca.mpreg:webgpuviewer, que SÍ dibuja estos gigantes) recorta cada tesela al rect visible EN el vertex shader, jamás dibuja quads gigantes fuera del viewport. Fix en rama `fix/gles-gigantes-negro-live` sobre main `5a240fbd1` (fork.66): (1) `routeKilled`/`singleTileGuaranteed` → TRUE universales — NINGÚN modo entrega al draw una página multi-tesela; los gigantes cabalgan el piso blando de 1 tesela RUTA B (visible, jamás negra — la conducta fork.55–65 con la que el usuario leyó); (2) la capa hi-res pasa de «en reposo» a LIVE — el overlay se MANTIENE en movimiento (sigue alineado a su página: píxeles nativos válidos mientras dure) y se re-decodifica cuando el viewport escapa de la región cubierta (`TallPageHiResPolicy.needsRefresh`/`regionForLive`: ventana visible + márgenes de lectura de 1 viewport por lado, cortadas al techo de 1 tesela 4096 — la MISMA maquinaria de regiones en la única forma probada en el dispositivo), con swap ATÓMICO (la vieja sigue dibujando hasta que la nueva está viva — jamás un hueco); (3) el ajuste pasa a default ON, renombrado «Páginas altas nítidas (lector experimental)» (la capa ES la entregadora de la resolución nativa; OFF restaura el piso blando puro, sin build nueva); (4) el zoom ya no excluye la capa (la región visible a zoom es más pequeña — más barata). S1DIAG nueva línea `hi-res live región WxH@X,Y -> textura ok (visible WxH nítida)`. Fila ABIERTA hasta la re-ronda «GLES» sobre la build que incluya este merge (checklist en `docs/VALIDACION_DISPOSITIVO.md`).

### Changed

- `RegionDecodePolicy`: `routeKilled` → `true` en TODOS los modos y `singleTileGuaranteed` → `true` universal — ningún modo planifica la ruta por regiones para GUARDAR la página ni coloca un frame que no quepa en UNA textura: la página multi-tesela (el draw que quedó negro en el dispositivo a través de dos backends) no existe ya en ningún modo. La maquinaria de regiones queda gateada como referencia (y como motor de la capa live); la línea S1DIAG vuelve a leer `route=full-frame (kill-switch RUTA B)` en todos los modos.
- `TallPageHiResPolicy`: la capa hi-res pasa de «en reposo» a LIVE — `needsRefresh`/`coverageTarget` (el refresh dispara solo cuando el viewport escapa de la región cubierta, con tolerancia de redondeo; el target se corta al techo de 1 tesela para que la cobertura sea siempre satisfacible — jamás un bucle de refresh) + `regionForLive` (la ventana visible expandida con márgenes de lectura de 1 viewport por lado, cortadas primero al margen de atrás — orden de lectura — y al techo de 4096 de una tesela). `settled` se retira (el zoom ya no excluye la capa).
- `AndroidxWebGpuBaseViewer`: el pulso de movimiento ya NO suelta los overlays (seguían alineados a su página — píxeles nativos válidos mientras duran) y abre el bucle de refresh vivo: un job por pulsación que drena un flag pendiente, un pase con mutex, cobertura por página y swap atómico del overlay (la vieja sigue dibujando hasta que la nueva está viva en GPU). La ventana exacta de reposo (350 ms) queda como captura final. Los viewers disparan el refresh también al guardar página (la capa de una gigante aplica al abrir el capítulo, antes del primer scroll).
- `BasePreferences.androidxWebGpuTallPageHiRes`: default ON — la capa live ES la entregadora de la resolución nativa de los gigantes (con el draw multi-tesela retirado); OFF restaura el piso blando puro, sin build nueva (precedente PR #70).
- i18n base/es: el ajuste renombrado «Páginas altas nítidas (lector experimental)» con summary al día (la región que estás leyendo a resolución completa siguiendo el desplazamiento).
- Tests de contrato: `RegionDecodePolicyTest` (routeKilled TRUE en todos los modos; garantía de 1 tesela universal) y `TallPageHiResPolicyTest` (contratos 1–3 reescritos a la conducta CICLO LIVE + 4 tests NUEVOS de coverage/márgenes/no-bucle) — 25/25 verdes en harness JVM local + verificación Python de la aritmética; ktlint 0 violaciones en los 9 ficheros .kt.

**Entrega en DOS pasos: PR #77 mergeada con merge-commit `eb694db7f` (commits conservados — fix · contratos · docs de rama; CI doble verde de la rama: Build APK `48175518066` con Spotless & Unit Tests + Build & Test `48175570400`) → build `v0.21.3-fork.67`; la auditoría del dex del APK liberado descubrió que la policy había quedado SIN CABLE (fork.66/PR #76 había retirado la consulta a `routeKilled` de `decodeAndUpload` — los gigantes seguían guardándose COMO TESELAS) → **fix-up PR #78 mergeada con merge-commit `859cd0c30` (CI doble verde de la rama: Build APK `48181957844` + Build & Test `48181964602`) → build `v0.21.3-fork.68`** (versionCode 68, APK `MihonFix-0.21.3-build-859cd0c-20261208-2313-arm64.apk`, sha256 `82fee241464589e795ca9004e74c57a7b752e30af76d82e559048e96eed32bb0` completo verificado BUILD-INFO == descarga real, firma ESTABLE); verificación del fix contra el dex del APK liberado: las líneas «kill-switch RUTA B» (el cable restaurado) y «hi-res live región» (la capa viva) EXISTEN en el binario, y la rama muerta «decode route=» fue eliminada por R8 (el kill-switch es el único camino vivo). Detalle por commit y resolución de los merges: mensajes de los merge-commits y tramos «MERGE PR #77/#78» de `docs/REGISTRO.md`.**

## [Mihon Fix — EXPERIMENTAL/GLES: CALIDAD TOTAL de páginas altas en TODOS los modos — la ruta por regiones revive en los verticales (RUTA B queda de piso de fallo)] - 2026-12-08

> Reporte del usuario (2026-12-09, hora local São Paulo): «El nuevo visor experimental aún dibuja las páginas altas en baja calidad… en el anterior visor se hizo que el visor bajara la calidad para poder dibujarlas; el nuevo visor heredó esto también o debería poder dibujar las páginas en su calidad completa» — con capturas del repro S1 (p2 800×49740, cap. 373 «Subiendo de Nivel», leída en modo vertical con la página blanda «2/5»). El visor nuevo SÍ había heredado la degradación: la garantía single-tile de RUTA B seguía viva POR MODO en los verticales (`RegionDecodePolicy.routeKilled` — el repro caía a una textura 200×12435, sample 4) y el doble piso hi-res es opt-in default OFF. Ese kill-switch protegía contra el bug multi-tesela de androidx.webgpu (Fallo I: bandas creadas «texture ok» que jamás llegaron al draw call) — runtime RETIRADO en fork.64: con el backend GLES el multi-tile es un multi-quad trivial, así que el seguro ya no tiene motor. Fix en rama `fix/gles-gigantes-calidad-total` sobre main `45a90079f` (fork.65): la ruta por regiones se planifica en TODOS los modos (bandas al techo efectivo HQ 4096 — ENMIENDA v1 intacta; decode región a región, el frame completo jamáa en memoria CPU), RUTA B queda como PISO DE FALLO (abort de región → escalera full-frame → rung de 1 tesela en verticales: visible, jamás negra; `singleTileGuaranteed` intacta) y el doble piso se salta las páginas ya teseladas (`floorNeeded` — solo cubre a las RUTA B de fallo). Techo del diseño documentado: gigantes de más de 16 bandas (>65 536 px a 4096) siguen al piso de fallo (presupuesto ENMIENDA v1). Fila ABIERTA hasta el OK del usuario en la ronda «GLES» con el punto 3 reescrito (verticales NÍTIDAS por defecto — checklist en `docs/VALIDACION_DISPOSITIVO.md`). **PR #76 mergeada con merge-commit `325def08d` (commits conservados) → build `v0.21.3-fork.66` (versionCode 66, APK `MihonFix-0.21.3-build-325def0-20261208-1911-arm64.apk`, sha256 `2b5a32c0…db420` completo `2b5a32c0b43be4467e3ef8765f8f12e49cf9720980150ee325688cf7055db420`, firma ESTABLE); verificación del fix contra el dex del APK liberado: la línea S1DIAG «kill-switch RUTA B» (la rama retirada) ya no existe en el binario. Detalle por commit y resolución del merge: mensaje del merge-commit `325def08d` y tramo «MERGE PR #76» de `docs/REGISTRO.md`.**

### Changed

- `RegionDecodePolicy`: `routeKilled` pasa a `false` — ningún modo mata la ruta por regiones; los verticales (VERTICAL/WEBTOON/CONTINUOS_VERTICAL) planifican sus páginas altas en bandas regionales como el paginador horizontal lo hacía desde P2 (fork.55). El cable de `AndroidxWebGpuBaseViewer.decodeAndUpload` planifica teselas incondicionalmente y la línea S1DIAG pierde la rama «kill-switch RUTA B».
- `GlesSurfaceRenderer.PageImage.isTiled` (nuevo) + `TallPageHiResPolicy.floorNeeded` (nueva, pura): el doble piso hi-res en reposo solo cubre a las páginas RUTA B de FALLO (una textura, frame sobre el límite) — una página guardada COMO TESELAS ya dibuja a resolución completa en cada frame y su piso solo re-decodaría píxeles que la tira ya muestra.
- i18n base/es: el summary del ajuste «Páginas altas nítidas en reposo» al día con la conducta nueva (las páginas altas ya se dibujan a resolución completa por defecto; el interruptor solo re-renderiza en reposo las que cayeron al piso seguro).
- Tests de contrato: `RegionDecodePolicyTest` (la ruta vive en TODOS los modos; la garantía single-tile queda como piso de fallo de los verticales) y `TallPageHiResPolicyTest` (contratos 2/3 reescritos + contrato 5 nuevo de `floorNeeded`) — 33/33 verdes en harness JVM local; `SingleTileFramePolicyTest` sin cambios (regresión de la escalera).

## [Mihon Fix — EXPERIMENTAL/GLES (ciclo R9): el vertex shader no compilaba en el driver real — coma final ilegal en el constructor de array de GLSL ES 3.00] - 2026-12-08

> Primer contacto del backend GLES con hardware real (ronda «GLES» del usuario sobre fork.64): al abrir un capítulo con el EXPERIMENTAL la app mostraba «El visor experimental no puede dibujar en esta sesión; usando HQ» y la sesión degradaba — el vertex shader NUNCA compiló en un teléfono. El constructor `vec2[6](…)` del `QUAD` terminaba su lista de argumentos con una coma antes del paréntesis de cierre, y la gramática de GLSL ES 3.00 no tiene producción para una coma final en listas de argumentos (ANGLE, Mali, PowerVR y Adreno la rechazan con error de sintaxis) → `glCompileShader` fallaba → `buildProgram` lanzaba → `surfaceCreated` tomaba `requestFallback()` (degradación de sesión EXPERIMENTAL→HQ). La CI jamás lo vio: `testDebugUnitTest` corre sin GL real. Rama `fix/gles-shader-coma` sobre main `e7ea968` (fork.64); además el string embebía un `\n` inicial antes de `#version` (verificado contra el dex del APK fork.64 liberado — legal por spec, blanco antes de la directiva, pero enderezado igual para inmunidad total). **PR #75 mergeada con merge-commit `bf2ee27f2` (commits conservados) → build `v0.21.3-fork.65` (versionCode 65, APK `MihonFix-0.21.3-build-bf2ee27-20261208-1729-arm64.apk`, sha256 `55234613…c50a3` completo `55234613036a82b9f8bfce2115ca042e4ada3ec59f3b1befeb94e432371c50a3`, firma ESTABLE); verificación del fix contra el dex del APK liberado: ambos shaders empiezan en `#version` byte cero y el constructor `QUAD` ya no lleva coma final. Fila ABIERTA hasta el OK del usuario en la ronda «GLES» REINICIADA (checklist en `docs/VALIDACION_DISPOSITIVO.md`). Detalle por commit y resolución del merge: mensaje del merge-commit `bf2ee27f2` y tramo «MERGE PR #75» de `docs/REGISTRO.md`.**

### Fixed

- `GlesSurfaceRenderer`: la coma final retirada del constructor de array `QUAD` del vertex shader — los drivers reales ya compilan el pipeline; ambos sources pasan de `const` a `val` con `.trim()` para que `#version 300 es` sea la primera línea byte cero.
- `GlesShaders` (nuevo, objeto puro — T-15.5) + `GlesShadersTest` (nuevo, contrato JVM): las dos fuentes GLSL mudadas del renderer al objeto puro y atadas por test a las reglas de gramática que los drivers de Android imponen de verdad — `#version` primera línea, ninguna lista de argumentos con coma final (el patrón `,\s*\)` prohibido: la forma exacta del fallo), ASCII puro y paréntesis balanceados. La guardia que una CI sin GL no podía dar. HQ y STOCK: cero líneas suyas tocadas (R10).

## [Mihon Fix — EXPERIMENTAL: backend GLES nativo en sustitución de androidx.webgpu (la alternativa a WebGPU, con la misma o mayor calidad)] - 2026-12-08

> Encargo directo del usuario (2026-12-08): «aplica las correcciones que sugieres en cuanto al experimental; busca una alternativa a webgpu y métela en ese visor — debe entregar la misma o mayor calidad que web GPU». Tras cinco ciclos de fallos sosteniendo la librería alfa androidx.webgpu/Dawn (Fallo H — fuga de dispositivos GPU por el close() omitido del helper, upstream b/428866400; S1 c1–c5 — techos de textura y negro multi-tesela de RUTA B), la alternativa elegida es **OpenGL ES 3.0 nativo vía EGL** — garantía CDD desde API 21 con el suelo del fork en 26: sin runtime que caer, sin pool de dispositivos que filtrar, sin los ~16 MB de nativos Dawn por APK. PR #74 mergeada con merge-commit `b48cd2719` (commits conservados) → build `v0.21.3-fork.64` (versionCode 64, APK `MihonFix-0.21.3-build-b48cd27-20261208-1553-arm64.apk`, sha256 `3503e07a…130433` completo `3503e07abc8859774086a03b82fb26e3d4319596a17e20fe112ef8a275130433`, firma ESTABLE); fila ABIERTA hasta el OK del usuario en la ronda «GLES» (checklist en `docs/VALIDACION_DISPOSITIVO.md`). Detalle por commit y resolución del merge: mensaje del merge-commit `b48cd2719` y tramo «MERGE PR #74» de `docs/REGISTRO.md`; serie roja `evidence/gles-backend-red` (run 48002558698, «Unit tests» FAILURE por aserción) NUNCA se mergea.

### Added

- `ExperimentalRendererPolicy` + `GlesTextureQualityPolicy` + `GlesUploadPolicy` (puras, 18 tests del contrato): el EXPERIMENTAL renderiza vía GLES (androidx.webgpu retirado de la ruta, probe armado); calidad en DOS tramos — PARIDAD bit a bit con el sampler bilineal de la era WebGPU en 1x y zoom (magnificación siempre LINEAR, sin mipmaps), SUPERIORIDAD en minificado real (>1,25 texeles/px: cadena de mipmaps + filtrado trilineal, y anisotropía con `GL_EXT_texture_filter_anisotropic` cuando el dispositivo la expone); upload ESTRIDADO por pixel-store (el driver recorre las filas del frame — cero bytes de staging, sin el repack a 256 bytes de Dawn).
- `GlesSurfaceRenderer` (sucesor drop-in de `AndroidxWebGpuSurfaceRenderer`): la MISMA superficie pública (PageImage/PageTile/PageDraw, todos los setters, el ciclo de vida, `uploadRegionTile`/`createPageFromTiles`) para que los TRES visores experimentales (los CUATRO modos) trabajen bit a bit sobre él; MISMO bucle de frames con pacing por Choreographer; MISMO presupuesto de 16 quads; las MISMAS colocaciones puras (`PagedPagePlacement`/`GpuTilePlanPolicy`/`ContinuousTileSelectionPolicy`); shader GLSL ES 3.00 porte exacto del WGSL; mipmaps generados PEREZOSAMENTE y solo en las teselas realmente dibujadas minificadas.
- `GlesContextPool` + `GlesProbe` (nuevos): la disciplina del Fallo H portada a EGL — UN contexto GL para toda la sesión en un hilo daemon propio, una surface de ventana por entorno (parking en pbuffer al cerrar), pérdida de contexto → rebuild controlado contado por el `GpuDeviceObservatory` con la red de seguridad §1.3 (>3 abiertos → degradación a HQ por sesión); el probe corre en el MISMO gate del retirado — un driver roto cae al fallback EXPERIMENTAL→HQ, jamás superficie negra.

### Changed

- Los visores experimentales (`AndroidxWebGpuBaseViewer`/`AndroidxWebGpuViewer`/`AndroidxWebGpuContinuousViewer`) instancian `GlesSurfaceRenderer` con las mismas llamadas; el selector de renderizador dice «Experimental (GLES)» con resumen al día (i18n base/es); KDocs de contexto actualizados citando la orden.

### Removed

- La ruta androidx.webgpu del EXPERIMENTAL: `AndroidxWebGpuSurfaceRenderer` (1373 líneas), `AndroidxWebGpuDevicePool`, `AndroidxWebGpuProbe`, `AndroidxWebGpuBufferOps` y sus 3 tests (`AndroidxWebGpuProbeTest`/`AndroidxWebGpuBufferOpsTest`/`AndroidxWebGpuDeviceDescriptorTest`); el `testImplementation(libs.webgpu)` queda sin consumidor y se retira. `implementation(libs.webgpu)` SE QUEDA — el motor ca.mpreg del HQ lo necesita en runtime (HQ y STOCK: cero líneas suyas tocadas).
## [Mihon Fix — A11: visor experimental de DOBLE PÁGINA para el paginado horizontal (era-Tachiyomi que mihon abandonó, vivo en J2K; portado como policies puras)] - 2026-12-08

> Encargo directo del usuario (2026-12-08) con investigación en otros repos: el menú §3 de `docs/INFORME_EXPLORACION_FORKS.md` ya catalogaba el A11 («Doble página + modo automático», J2K `PageLayout.kt:13-14`; SY `ReaderPreferences.kt:276-280`) y esta entrega aterriza la parte de doble página como VISOR EXPERIMENTAL del paginado horizontal STOCK — la semántica J2K (`PagerConfig.kt`/`PagerViewerAdapter.setJoinedItems` @ b83defe42b2, Apache-2.0 como el fork) reexpresada como decisión pura, no un port literal. PR #73 mergeada con merge-commit `2ce45a5496` (commits conservados) → build `v0.21.3-fork.63` (versionCode 63, APK `MihonFix-0.21.3-build-2ce45a5-20261208-0538-arm64.apk`, sha256 `9b7e00d9…1c6f0`, firma ESTABLE); fila ABIERTA hasta el OK del usuario en la ronda «Doble página» (checklist en `docs/VALIDACION_DISPOSITIVO.md`). Detalle por commit y resolución del merge: mensaje del merge-commit `2ce45a5496` y tramo «MERGE PR #73» de `docs/REGISTRO.md`.

### Added

- `DualPageLayoutPolicy` (pura, `fork-core`): el emparejado — dos páginas del mismo capítulo por pantalla, la página ANCHA (spread) a pantalla completa realineando la paridad, el shift de apertura y la cola impar sola; 15 tests JVM con invariantes fuzz (cada página aparece exactamente una vez y en orden; una ancha jamás viaja como segunda).
- `DualPagePagerViewer` (paquete nuevo `viewer/pager/dual`): el visor de doble página para L2R/R2L del backend STOCK — `DualPagerItems` (un límite de capítulo jamás empareja; reversión R2L como el pager stock), `DualPageViewerAdapter` (cada slot es una pantalla), `DualPageHolder` (dos vistas de imagen 50/50 — la página líder en el lado de lectura, izquierda en L2R / derecha en R2L; la que va sola ocupa la pantalla entera; cada mitad con su propia carga, error con Retry y recuperación del Fallo D), `DualPageTransitionHolder` (transición de capítulo a pantalla completa) y el viewer (re-empareja EN VIVO cuando decodifica una página ancha conservando la página leída — el mecanismo «fullPage» de J2K; reporta la página líder; preload del capítulo a ≤5 páginas del final).
- Preferencia **«Diseño de página»** (Ajustes del lector → Visor paginado; default **Página única** = bit a bit el comportamiento de hoy; solo se ofrece en modos horizontales) + **«Desplazar el emparejado de la doble página»** (re-empareja sin recrear el visor); i18n base/es.
- `ReadingModePolicy.dualPagerApplies` (+5 tests): el doble página SOLO entra en los pagers horizontales del backend STOCK — HQ/EXPERIMENTAL y verticales/webtoon quedan en página única (degradación documentada; nada de R10 se toca), y cambiar el diseño a mitad de lectura recrea el visor re-empujando los capítulos (el mismo re-push de la degradación T5).

## [Mihon Fix — Fallo J: «reparar enlaces» ya no se cae con un 404 de una fuente candidata (aislamiento por fuente en los getSearchManga directos)] - 2026-12-08

> ORDEN FALLO J del 2026-12-07 (Prioridad ALTA — tumba la app; sucesora de la ORDEN CONSOLIDADA, base fork.61). [V anclas] `RepairLinksViewModel.crossSourceSearch` llamaba `source.getSearchManga` DIRECTO (`RepairLinksViewModel.kt:314-315`) dentro de `async` + `coroutineScope` plano SIN try/catch — un `HttpException 404` de UNA fuente candidata cancelaba los hermanos y alcanzaba la corrutina padre sin handler → crash (3 logs del 7-dic 19:26/19:43/19:52 −03:00; repro: 3 títulos en 404 + «reparar enlaces» → crash a los 3–5 s, con y sin auto-update). `MetadataUpdateWorker$updateMetadata` en la traza es solo el coroutine builder del stack; el paso exacto `:496` y el deep `SmartSourceSearchEngine.kt:164` ya tenían guard. Latente preexistente (P6 declaró el reparador INTOCABLE), sin bisect. PR #72 mergeada con merge-commit `50bfb2caf` (commits conservados); fila ABIERTA hasta el OK del usuario en V18 (protocolo en `docs/VALIDACION_DISPOSITIVO.md`). Serie roja `evidence/fallo-j-red` (nunca se mergea): roja VÁLIDA run `47946075763` (Spotless verde, 526 tests, 4 FAILED por aserción del contrato) tras 2 fix-ups honestos documentados (run `47945231976` POR COMPILACIÓN — la policy nació en fork-core, que es Kotlin JVM puro sin kotlinx-coroutines, y se mudó a `:app`; run `47945713465` POR FORMATO — imports alfabéticos). Detalle por commit y resolución del merge: mensaje del merge-commit `50bfb2caf` y tramo «MERGE PR #72» de `docs/REGISTRO.md`.

### Added

- `SourceSearchIsolationPolicy` (pura, `eu.kanade.tachiyomi.data.search`): el guard por fuente de los `getSearchManga` DIRECTOS del reparador — un fallo de UNA fuente (404/5xx/parse) = «ESA fuente no aporta candidatos» (`SourceFailed`), se registra y el lote sigue con las demás; NUNCA propaga a la corrutina padre; `CancellationException` SIEMPRE se relanza (cancelar el lote es decisión del caller; el timeout por fuente sigue siendo trabajo de `withTimeoutOrNull` → null → fuente no disponible, como antes).
- Contrato del aislamiento en tests JVM (`SourceSearchIsolationTest`, 6 tests): 404 de una fuente confinado mientras las demás entregan candidatos · crash-repro documental de la forma fork.61 (el 404 ESCAPA del lote sin guard — contraejemplo del porqué) · timeout por fuente intacto · cancelación sagrada · todas las fuentes en 404 → el ítem pliega `SEARCH_ERROR` reintentable (el fold `RepairOutcomePolicy` ya existente), JAMÁS crash y JAMÁS «sin coincidencias» silencioso · el fallo confinado pliega IGUAL que el timeout.

### Changed

- `RepairLinksViewModel.crossSourceSearch`: cada búsqueda directa bajo el guard + log WARN `CrossSourceResolver: source X (nombre) unavailable …` + `hadError` para el veredicto del ítem; `supervisorScope` en los DOS lotes (`startSimulation` y `crossSourceSearch` — un fallo aislado no cancela hermanos) + guard per-ítem en la simulación y en `retrySearch` (un fallo inesperado deja el ítem en `SEARCH_ERROR` y la pasada sigue).
- Intactos por orden (§2): filtro P6, pacing anti-ráfaga, RUTA B, doble piso, HQ/STOCK, colocación, `withTimeoutOrNull` por fuente.
- Bump `versionCode` 61→62 + marcadores `build-state` + claims `versionCode` + fila Fallo J NUEVA en `docs/PROBLEMAS.md` en el mismo commit del merge (Regla 1; fix-up `a2dcd595b` del marcador `open-issues` 22→23). Release `v0.21.3-fork.62` — doble verde en main (Build & Test `47950608178` · Build APK dispatch `47952934507` con Determinism success) y TRIPLE verificada (BUILD-INFO == digest == descarga real, sha256 `2cd86970…281aa0`). Se instala ENCIMA de fork.61 (firma ESTABLE). **V18 (sobre esta release):** repro de 3 pasos de la orden §4 — con auto-update · sin auto-update · con logs (`CrossSourceResolver:`) — NINGÚN crash y el reparador reporta fuentes no disponibles y sigue.

## [Mihon Fix — S1 doble piso: la calidad total de páginas altas vuelve a los modos verticales del EXPERIMENTAL (sin pantalla negra; el piso seguro de 1 tesela queda intacto)] - 2026-12-06

> DOCUMENTO INSTRUCTIVO del usuario 2026-12-06, método PR #70: la cláusula de verificación §2 aplicada ANTES de tocar código. [V] Paso 1 sobre main `22b47f082`: la degradación «demasiado alto ⇒ degradar» es la garantía single-tile de RUTA B (repro p2 800×49740 → ×2 → 200×12435, «VISIBILITY, not parity»); el «descuido» fork.53 (uniforme) EXISTIÓ — «el kill-switch uniforme degradó el horizontal sin querer» (cita del usuario, REGISTRO `bf977d86e`) — y YA fue revertido POR MODO por el P2 fork.55 (PR #65, merge-commit `494814cb2`): hoy la degradación vive SOLO en los verticales y el horizontal dibuja NÍTIDO (PR #70 no tocó decode). La premisa de la opción 1 del instructivo no existe en main; la brecha real = gigantes blandos POR DEFECTO en verticales → opción 2 del instructivo: DOBLE PISO. PR #71 mergeada con merge-commit (commits conservados); fila ABIERTA hasta el OK del usuario en V16 (checklist en `docs/VALIDACION_DISPOSITIVO.md`). Serie roja `evidence/calidad-alta-red` (nunca se mergea): la roja VÁLIDA run `47669527846` («Unit tests» FAILURE por aserción del contrato 4, Spotless verde) tras 2 fix-ups honestos documentados (run `47667570472` POR FORMATO; `47668734467` POR COMPILACIÓN — dos puntos en un nombre de test). Detalle por commit y resolución del merge: mensaje del merge-commit `0676e0e14` y tramo «S1 doble piso …» de `docs/REGISTRO.md`. Informe de la verificación: `docs/INFORME_CALIDAD_ALTA_DOBLE_PISO.md`.

### Added

- `TallPageHiResPolicy` (pura, JVM-testable): `enabled(flag, garantía)` — SOLO los modos verticales con la garantía de 1 tesela (el horizontal ya dibuja NÍTIDO desde el P2 fork.55); `settled` — ventana de reposo 350 ms + solo a fit; `visibleFrameRect` — la región visible del frame desde la MISMA colocación NDC que ya dibuja (Fit del paginado / PageDraw del continuo); `regionFor` — recorta al marco y corta a UNA tesela en el techo efectivo HQ (`regionBandCeiling`, ENMIENDA v1): jamás multi-tile, jamás negro.
- Doble piso de presentación en el EXPERIMENTAL: en movimiento → piso seguro actual (1 tesela, visibles, jamás negras); EN REPOSO → re-render de la región visible a RESOLUCIÓN COMPLETA (tesela SUELTA vía `uploadRegionTile` con la confianza por banda de la ruta por regiones — el piso se queda SIEMPRE debajo y sus texturas quedan intactas); si el piso hi-res falla → se queda el piso seguro (degradar AL FALLAR, no por defecto). Overlay del paginado en la MISMA transform (`setPagedOverlay`, orden pintor, presupuesto compartido de 16 quads sin desalojos — lección R1) + overlay del continuo tras su página en `drawVisible`; pulsos en cada scroll tick / pinch / doble toque / cambio de página / capítulo; ciclo de vida cerrado (trimCache / storeImage / surfaceDestroyed / destroy — el pool del Fallo H mantiene el device vivo, toda fuga sería memoria GPU real).

### Changed

- Opción **«Páginas altas nítidas en reposo (lector experimental)»** default OFF (Ajustes → Avanzado → Lector + i18n base/es; §5 Paso 3.3 del instructivo — toca modos que hoy funcionan; precedente PR #70: apagar restaura el estado sin build nueva).
- S1DIAG: línea nueva `hi-res región WxH@x,y -> textura ok (doble piso)` / `-> falló (…) — el piso se queda`, con `mode=` coherente por modo.
- Bump `versionCode` 60→61 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.61` — 1 push = 1 release, doble verde en main + Determinism success. Se instala ENCIMA de fork.60 (firma ESTABLE). **V16 (checklist doble piso, sobre esta release):** nitidez en reposo en los verticales con el piso seguro siempre debajo · OFF = bit a bit hoy · jamás negro en ningún caso · V9 intacto (gigantes NÍTIDAS en L2R/R2L) · circuit breaker intacto.

## [Mihon Fix — Fallo A «fase zoom»: pinch + doble toque + pan en el EXPERIMENTAL continuo — los 4 modos con zoom] - 2026-12-06

> DOCUMENTO INSTRUCTIVO del usuario «Zoom en el visor EXPERIMENTAL (todos los modos)» (2026-12-06) — la «fase futura» de la fila Fallo A de `docs/PROBLEMAS.md`. [V anclas] el visor continuo experimental es androidx.webgpu propio y NO monta composables de `ca.mpreg:webgpuviewer` (solo su decoder) → Método A descartado por lectura de código; la semántica es la capa T4 (`ViewerGesturePolicy`: 4×, doble toque 2,5×, anclaje por centroide). PR #70 mergeada con merge-commit (commits conservados); fila ABIERTA hasta el OK del usuario en V15 (checklist zoom de `docs/VALIDACION_DISPOSITIVO.md`). Serie roja por comportamiento: `evidence/zoom-continuo-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge y runs: tramo «MERGE PR #70» de `docs/REGISTRO.md`.

### Added
- **Zoom (pinch + doble toque + pan) en el EXPERIMENTAL continuo (§4 Método B):** `ContinuousZoomPolicy` pura — el punto de documento bajo el centroide queda bajo el centroide MOVIDO (el contenido sigue a los dedos), doble toque fit↔2,5× anclado al punto tocado (la MISMA semántica de la capa T4, con el clamp compartido `ViewerGesturePolicy`), pan horizontal acotado (jamás márgenes vacíos) y viewport EFECTIVO (superficie/zoom) sobre el que P1+P2 (`ContinuousPageReportPolicy`) evalúan el reporte.
- **Detector propio de pinch, coexistiendo con el scrollable (§4 Método B):** 1 dedo → scroll/fling INALTERADO (a fit bit a bit; con zoom, el contenido sigue al dedo — el swipe diagonal tras un zoom es un scroll normal, lección Tachimanga); 2 dedos → zoom+pan consumiendo el gesto (el scrollable cancela su drag: jamás scroll+zoom a la vez); el dedo que queda tras un pinch sigue paneando hasta levantarse. La guía oficial de multitouch (`detectTransformGestures`/`transformable`) consume el arrastre de 1 dedo y no sirve para coexistir — verificado antes de implementar.
- **Opción «Zoom en el lector continuo experimental» default OFF (§4 Método B):** `BasePreferences.androidxWebGpuContinuousZoom` + switch en Ajustes → Avanzado → Lector + i18n base/es (precedente Komikku `reader-webtoon: option to enable/disable pinch to zoom`); apagarla a mitad de lectura restaura el fit sin build nueva. La nitidez del zoom es la PROPIA textura nativa completa que el continuo ya guarda — la ruta por regiones SIGUE muerta en verticales (kill-switch P2) y nada se re-decodifica.
- Bump `versionCode` 59→60 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.60` — 1 push = 1 release, doble verde en main + Determinism success. Se instala ENCIMA de fork.59 (firma ESTABLE). **V15 (checklist zoom, sobre la última release del bloque):** los 4 modos con zoom · scroll sin gestos robados · marca de leído y restore sin drift · circuit breaker intacto.

## [Mihon Fix — P7 «HQ»: el plan inicial del capítulo no se bloquea en la primera página (portada = pág. 1)] - 2026-12-06

> Prioridad 7 de la ORDEN CONSOLIDADA ÚNICA (ORDEN COMPLEMENTARIA §1, ejecución continua). [V ancla] `HttpPageLoader.getPages` arrancaba el capítulo con chunks de UNA página EN SERIE (`loadByRollingChunked(0, 1, 1)`, `HttpPageLoader.kt:56`; `joinAll` por chunk `:201-206`) → cuando la pág. 1 ES la portada del manhua (pesada, o con resolución propia de imageUrl) el resto del capítulo esperaba detrás de ella, y la re-planificación del visor (rolling 3→5, `loadPage` `:82`) llegaba DESPUÉS de presentar la página — la ventana de apertura quedaba parada en la 1 («el HQ se queda cargando la 1 mientras la 2 ya cargó»). PR #69 mergeada con merge-commit (commits conservados); fila ABIERTA hasta el OK del usuario en V13 (checklist unificado §2). Serie roja por comportamiento: `evidence/p7-first-page-red` (nunca se mergea como referencia). Detalle por commit y resolución del merge: mensaje del merge-commit `748c2fc98` y tramo «P7 … EN RAMA» de `docs/REGISTRO.md`. Entrega tardía: la sesión que mergeó P7 cerró por límite de contexto antes de su commit de entrega — este commit salda la deuda de la Regla 5 sin tocar entradas pasadas (append-only).

### Changed
- **El plan inicial monta el MISMO rolling del visor (§2):** `ChapterInitialLoadPolicy` pura (start 3, end 5 — el que el visor re-planifica en cada cambio de página) + cable ÚNICO en `HttpPageLoader.getPages` — una manhua cuya portada ES la pág. 1 ya no detiene el capítulo detrás de un chunk de UNA página; calidad, cover cache y colocación SIN tocar; paralelismo inicial ≤3 = el mismo que el visor ya produce en cada cambio de página (R12: techo nuevo CERO); STOCK y EXPERIMENTAL comparten loader y se benefician igual.
- Bump `versionCode` 58→59 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.59` — 1 push = 1 release, doble verde en main. Se instala ENCIMA de fork.58 (firma ESTABLE). **V13 (checklist unificado §2, sobre la última release del bloque):** la pág. 1 carga al ritmo de las demás; un capítulo normal sin tropezones nuevos; STOCK/EXPERIMENTAL sin regresión.

## [Mihon Fix — P6 «búsqueda»: filtro de relevancia contra catálogos completos — opción default ON, descartes auditables en log] - 2026-12-06

> Prioridad 6 de la ORDEN CONSOLIDADA ÚNICA (ORDEN COMPLEMENTARIA §1, ejecución continua). [V ancla] — CORREGIDO el 2026-12-10 UTC (rama `fix/p6-filter-global-migration-r2`, entrada «P6-bis» de este archivo): el ancla original de esta entrada afirmaba que «los resultados de búsqueda remota de browse y de la búsqueda global pasan TODOS por `BaseSourcePagingSource.load`» y era FALSO — SOLO la búsqueda DENTRO de una fuente pasa por ahí; la búsqueda global y la de migración llaman `source.getSearchManga` DIRECTO (`SearchViewModel.kt:170`) y el cable de esta entrada JAMÁS las alcanzó (por eso el interruptor no cambiaba nada en esas dos pantallas). El reparador de enlaces y los motores de migración llaman `source.getSearchManga` DIRECTO (RepairLinksViewModel.kt:374/598, SmartSourceSearchEngine.kt:258) y JAMÁS pasan por el filtro (INTOCABLE, R10). PR #68 mergeada con merge-commit (commits conservados); fila ABIERTA hasta el OK del usuario en V12 (checklist unificado §2). Serie roja por comportamiento: `evidence/p6-search-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #68 → release v0.21.3-fork.58» de `docs/REGISTRO.md`.

### Added
- **Filtro de relevancia (§1):** `SearchRelevancePolicy` pura en fork-core — tokens significativos del query (stopwords <3 chars JAMÁS deciden · acentos, caja y punto de miles normalizados · tolerancia «AL MENOS UN token» contra falsos negativos en fuentes sanas, V12 · query sin tokens significativos JAMÁS filtra).
- **Cable único + log auditable (§1):** `postFilter` en la base del paging source (popular/latest BIT A BIT — solo search filtra) + línea INFO «SearchFilter:» con fuente y título por cada descarte.
- **Opción «Filtrar resultados irrelevantes» default ON (§1):** switch en Ajustes → Buscar → Fuentes (`SourcePreferences` + i18n base/es; data lee la MISMA clave con `PreferenceStore`).
- Bump `versionCode` 57→58 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.58` — 1 push = 1 release, doble verde en main + Determinism success. Se instala ENCIMA de fork.57 (firma ESTABLE). **V12 (checklist unificado §2, sobre la última release del bloque):** la fuente problemática lista SOLO resultados relevantes · tres fuentes sanas sin NI UN resultado perdido.

## [Mihon Fix — P5 «miniaturas»: techo de concurrencia de covers acotado por núcleos (R12) — dispatcher dedicado, cola global intacta] - 2026-12-06

> Prioridad 5 de la ORDEN CONSOLIDADA ÚNICA (ORDEN COMPLEMENTARIA §1, ejecución continua). [V ancla] el client OkHttp global jamás configura Dispatcher (NetworkHelper.kt:39-81) → default INCIDENTAL de 5 peticiones POR HOST: una biblioteca de una sola fuente baja sus 50 covers de 5 en 5 (los placeholders del protocolo V11 aún pendientes a los ~5 s); el resto de la cadena está sana (dedupe por clave + 3 niveles de caché, sampling al target, memory cache estándar). PR #67 mergeada con merge-commit (commits conservados); fila ABIERTA hasta el OK del usuario en V11 (checklist unificado §2). Serie roja por comportamiento: `evidence/miniaturas-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #67 → release v0.21.3-fork.57» de `docs/REGISTRO.md`.

### Changed
- **Techo de concurrencia de covers acotado por núcleos (§2 «concurrencia acotada de descargas de miniaturas (techo R12)»):** `ThumbnailConcurrencyPolicy` pura — `cores.coerceIn(8, 12)`: el F6 (8 núcleos) pasa de 5 a 8 descargas simultáneas por host (+60%); jamás bajo el default 5, jamás sobre 12.
- **Dispatcher DEDICADO de covers, cola global INTACTA (R10):** cable único en `MangaCoverFetcher.executeNetworkRequest` — client derivado por CLASE de fuente vía `newBuilder` (conserva TODOS los interceptores: Cloudflare/referer intactos) con UN dispatcher compartido de covers; el dispatcher del client global (downloader, pacing de biblioteca) jamás se toca.
- Bump `versionCode` 56→57 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.57` — 1 push = 1 release, doble verde en main + Determinism success. Se instala ENCIMA de fork.56 (firma ESTABLE). **V11 (checklist unificado §2, sobre la última release del bloque):** menos placeholders a los ~5 s con el MISMO set de 50 títulos · scroll/portadas/descargas sin regresión.

## [Mihon Fix — P4 «Actualizar según filtros» funcional por cada filtro + contador «X de Y» completo hasta el último ítem] - 2026-12-05

> Prioridad 4 de la ORDEN COMPLEMENTARIA §1 (ejecución continua P2→P8). [V ancla] las restricciones de auto-actualización default a TODAS activas y se aplicaban también a la cola explícita de «Actualizar según filtros» — «Completados» y «No leídos» producían cola VACÍA y el «X de Y» contaba una cola más pequeña que el scope elegido; además el contador compartido congelaba el label en «Y de Y» mientras la segunda pasada en calma seguía trabajando. PR #66 mergeada con merge-commit (commits conservados); fila ABIERTA hasta el OK del usuario en V10 (checklist unificado §2). Serie roja por comportamiento: `evidence/p4-filtros-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #66 → release v0.21.3-fork.56» de `docs/REGISTRO.md`.

### Changed
- **El scope explícito corre SIN restricciones de auto-actualización (§1):** `ManualScopeRestrictions` pura + cableo en `addMangaToQueue` — el scope de «Actualizar según filtros» es la elección DEL USUARIO: cada filtro funcional y el «X de Y» cubre el scope COMPLETO; las pasadas global (auto+manual), categoría y fuente conservan las restricciones BIT A BIT.
- **La calma cuenta su propia cola (§2):** `LibraryUpdateProgressPolicy.calmPhaseCount` pura + contadores-campo del worker + cable único en `withUpdateNotification` — con reintentos en cola la notificación muestra «X de C» (C = reintentos) en vez del «Y de Y» congelado; sin reintentos el par principal queda exactamente como hoy. Pacing de ambas pasadas INTACTO.
- Bump `versionCode` 55→56 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.56` — 1 push = 1 release, doble verde en main + Determinism success. Se instala ENCIMA de fork.55 (firma ESTABLE). **V10 (checklist unificado §2, sobre la última release del bloque):** cada filtro funcional · contador completo hasta el último ítem · pacing intacto · global sin cambios.

## [Mihon Fix — P2 kill-switch por modo: los gigantes vuelven NÍTIDOS como el HQ en L2R/R2L; la tira vertical mantiene RUTA B (visible, jamás negra)] - 2026-12-05

> Prioridad 2 de la ORDEN COMPLEMENTARIA §1 (anexa a la ORDEN CONSOLIDADA ÚNICA, tras el OK V8 del usuario que cerró Fallo H). [V usuario B2] el negro de fork.52 vivía SOLO en los modos verticales (continuo + paginación de tira); el horizontal dibujaba PERFECTO con la ruta por regiones nativa, y el kill-switch UNIFORME de RUTA B (fork.53) lo degradó sin querer (gigantes suaves a ≈200 px). PR #65 mergeada con merge-commit (commits conservados); filas S1 y Fallo I ABIERTAS hasta el OK del usuario en V9 (checklist unificado §2). Serie roja por comportamiento: `evidence/p2-modo-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #65 → release v0.21.3-fork.55» de `docs/REGISTRO.md`.

### Changed
- **Kill-switch POR MODO (§1):** `RegionDecodePolicy.routeKilled(mode)`/`singleTileGuaranteed(mode)` — la constante uniforme muere; el cable único de la bifurcación de `decodeAndUpload` lee ahora el MODO, que viaja CON el visor desde el `toViewer` (inmutable por vida del visor — cada cambio de modo recrea el visor). En L2R/R2L la ruta por regiones revive (bandas al techo efectivo del HQ: gigantes NÍTIDAS nativas); en los verticales RUTA B sigue intacta (garantía de EXACTAMENTE 1 tesela: visibles y suaves a ≈200 px, jamás negras).
- **Fallback del horizontal por presupuesto de píxeles (§2):** el BitmapFactory fallback del horizontal arranca en el peldaño del presupuesto (conducta fork.52 nativa) y el bitmap entregado se coloca tal cual; los verticales quedan EXACTAMENTE como RUTA B firmó (nunca por debajo del peldaño de 1 tesela).
- **S1DIAG con el modo (§1):** la línea de ruta trae `mode=l2r/r2l/vertical/webtoon/continuous` — el volcado se lee coherente por modo.
- Bump `versionCode` 54→55 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.55` — 1 push = 1 release, doble verde en main + Determinism success. Se instala ENCIMA de fork.54 (firma ESTABLE). **V9 (checklist unificado §2, sobre la última release del bloque):** OK = gigantes NÍTIDAS nativas en L2R/R2L como el HQ + tira vertical visible jamás negra + volcado mode/route/tiles coherente por modo + regresión V1–V8.

## [Mihon Fix — Fallo H: la fuga de dispositivos GPU por cambio de modo se cierra — reuso de UN device a nivel de app + observatorio H-fuga + red de seguridad] - 2026-12-05

> Prioridad 1 de la ORDEN CONSOLIDADA ÚNICA del usuario (firmada 2026-12-05 UTC, tras V7 COMPLETA). [V prueba del usuario] cambiar el modo de lectura en EXPERIMENTAL trababa los gestos de salida, forzaba el cierre de la app y reiniciaba SystemUI (NO en HQ); anclas leídas en el sources.jar exacto de androidx.webgpu 1.0.0-alpha06: `WebGpu.close()` salta `device.close()` («TODO(b/428866400)») y cada `start()` levantaba un `createWebGpu()` nuevo → UN device GPU vivo por cambio de modo. PR #64 mergeada con merge-commit (commits conservados); fila Fallo H ABIERTA hasta el OK del usuario en V8 (doble dispositivo F6 + Pad X1). Serie roja por comportamiento: `evidence/h-fuga-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #64 → release v0.21.3-fork.54» de `docs/REGISTRO.md`.

### Changed
- **Reuso de UN dispositivo GPU a nivel de app (§1.2):** `AndroidxWebGpuDevicePool` — la alternativa SEGURA al close directo (upstream dejó `device.close()` comentado incluso en la posición correcta de teardown, b/428866400): UN dispatcher+instance+adapter+device por sesión; por entorno SOLO se crea/cierra la GPUSurface (APIs públicas); invalidación controlada (device-lost → `destroy()` JAMÁS `close()` → rebuild del mismo adapter); el retry 16384→adapter-defaults vive en el pool. `start()` pide el entorno al pool; `stop()` queda en close-de-superficie — **la fuga por cambio de modo desaparece (1 device por sesión).**
- **Observatorio H-fuga (§1.1):** `GpuDeviceObservatory` — deviceCount/created/closed/lost/openDevices con líneas «H-fuga: …» por S1DIAG SOLO con la preferencia de diagnóstico ON (con OFF, cero líneas nuevas y páginas normales bit a bit; el conteo siempre corre para la red).
- **Red de seguridad (§1.3):** `GpuDeviceLeakPolicy` — más de 3 devices abiertos sin cierre en la sesión → WARN logcat + línea S1DIAG + degradación EXPERIMENTAL→HQ por el camino propio del lector (session-scoped, jamás escribe preferencias); atrapa al fix fallando en algún driver.
- Bump `versionCode` 53→54 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.54` — 1 push = 1 release, doble verde en main + Determinism IDENTICAL. Se instala ENCIMA de fork.53 (firma ESTABLE). **V8 (doble dispositivo POCO F6 + Poco Pad X1, decide el cierre de Fallo H):** OK = 10+ cambios de modo consecutivos en EXPERIMENTAL sin traba de gestos, sin cierre forzoso, sin reinicio de SystemUI y sin pérdida de caché de otras apps (deviceCount estable con S1DIAG ON); NO OK = PARADA + investigación de driver con la evidencia del observatorio.

## [Mihon Fix — S1 RUTA B: kill-switch de la ruta por regiones + garantía de EXACTAMENTE 1 tesela (V6 = NO OK con ancla)] - 2026-12-05

> Orden del usuario 2026-12-05 «S1 RUTA B» (encrucijada §4.3 predefinida del ciclo 5; V6 = NO OK con ancla: los volcados S1DIAG del 2026-12-04 22:26/22:55 sobre fork.52 muestran 25/25 bandas subidas «texture ok» con cero errores y NEGRO persistente — la hipótesis del ciclo 5 falsada; solo lo full-frame de 1 tesela dibuja en ese dispositivo). PR #63 mergeada con merge-commit (commits conservados); filas S1 y Fallo I ABIERTAS hasta el OK del usuario en V7. Serie roja por comportamiento: `evidence/s1-ruta-b-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #63 → release v0.21.3-fork.53» de `docs/REGISTRO.md`.

### Changed
- **Kill-switch de la ruta por regiones (§1.1):** `RegionDecodePolicy.ROUTE_KILLED_RUTA_B` — la ruta por regiones (S1 ciclo 3) NO se planifica JAMÁS: el único cable está en la bifurcación de `decodeAndUpload`; el código de la ruta (tilesFor, regionBandCeiling, uploadRegionTile) NO se borra — queda gateado y como referencia.
- **Garantía de EXACTAMENTE 1 tesela (§1.2):** `SingleTileFramePolicy` pura + guardas en TODOS los almacenes de la escalera full-frame de fork.49 — una frame (aun confiada) que excede UNA textura en cualquier dimensión salta al primer peldaño proporcional que quepa (límite REAL del dispositivo, suelo spec 8192): **p2 800×49740 → x4 → 200×12435 · p3 800×48309 → x4 → 200×12078**; el BitmapFactory proporcional arranca en un peldaño que cabe y su bitmap entregado también se guarda; escalera agotada → estado Error con Retry (conducta de hoy), **JAMÁS multi-tesela** — el fallo probado del dispositivo vive en el tramo de DIBUJO multi-tesela ([I] §0: ni la banda 1/13 se dibujaba). Aspecto intacto (peldaño proporcional; guarda 1.25× vigente). **COSTO FIRMADO por el usuario: las gigantes quedan visibles pero suaves a ≈200 px de ancho efectivo — RUTA B garantiza VISIBILIDAD, no paridad.** PARAMS_SLOTS 16 y contratos loud-fail intactos (la ENMIENDA v1 no se revierte).
- **S1DIAG (§1.3):** línea de ruta `route=full-frame (kill-switch RUTA B) tiles=1 … deviceLimit=N` + línea de decisión `frame WxH > 1 texture → sample=N → W'xH' (RUTA B single-tile)` — solo con S1DIAG ON; con OFF, cero líneas nuevas y páginas normales bit a bit.
- Bump `versionCode` 52→53 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.53` — 1 push = 1 release, doble verde en main + Determinism IDENTICAL. Se instala ENCIMA de fork.52 (firma ESTABLE). **V7 (una sesión sobre esta build, decide el cierre):** OK = págs. 2 y 3 del cap. 373 VISIBLES CON PÍXELES en AMBOS modos, JAMÁS negras (suavidad ≈200 px firmada) · páginas normales bit a bit · V1–V5 sin regresión · HQ/STOCK paridad. Al OK se cierran S1 y Fallo I; aparte queda la decisión §6 del usuario sobre la RETIRADA del EXPERIMENTAL (opt-in con aviso / default a HQ / retirar del selector).

## [Mihon Fix — S1 ciclo 5: el techo efectivo de banda del EXPERIMENTAL = default del HQ (4096); presupuesto de quads del frame 12→16 (ENMIENDA v1)] - 2026-12-05

> Orden del usuario 2026-12-05 «S1 CICLO 5: TCHO EFECTIVO DE BANDA = DEFAULT DEL HQ (4096) + ENCRUCIJADA» + ENMIENDA v1 del mismo día (acepta la parada §5.2 como correcta — el techo 4096 literal produce 13 bandas para la repro p2, una más que el presupuesto de 12 quads del frame — y autoriza `PARAMS_SLOTS` 12→16 con sus fixtures en el mismo commit; resto SIN cambios). PR #62 mergeada con merge-commit (commits conservados; filas S1 y Fallo I ABIERTAS hasta el OK del usuario — la encrucijada predefinida la decide el teléfono). Serie roja por comportamiento: `evidence/s1-ciclo5-red` (nunca se mergea como referencia). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #62 → release v0.21.3-fork.52» de `docs/REGISTRO.md`.

### Fixed
- **Fallo I / S1 ciclo 5 — las bandas de la ruta por regiones se planificaban al límite REAL del dispositivo (16384 en el teléfono del usuario) y esas texturas se creaban «texture ok» sin dibujarse jamás** (S1DIAG fork.51 2026-12-04: todas «texture ok», decode y colocación correctos, cero errores — creadas, nunca renderizadas); el HQ dibuja ESTAS mismas páginas troceando a su default EFECTIVO 4096 (WebGpuRenderer de ca.mpreg:webgpuviewer:58). Ahora: `DeviceTextureLimitPolicy.HQ_EFFECTIVE_BAND_CEILING = 4096` (constante nombrada que cita el origen) + `regionBandCeiling(deviceLimit) = min(límite REAL, 4096)` — el único cable es el `tilesFor()` de `decodeAndUpload`: nunca techo por encima del default del HQ; el límite REAL queda como REFERENCIA (línea S1DIAG, guarda por banda y ruta full-frame sin cap — bit a bit ciclo 4). Split exacto: p2 = 13 bandas (12×4096+588), p3 = 12 (11×4096+3253).
- **ENMIENDA v1 — presupuesto de quads del frame 12→16 (`PARAMS_SLOTS`):** el techo 4096 planifica p2 en 13 bandas, una más que el presupuesto viejo — el require en voz alta habría rechazado exactamente la página que el fix existe para resolver (la parada §5.2 previa fue correcta y el usuario la firmó como tal). El presupuesto de 12 ya causó las barras negras de R1; 16 da margen a una pila de bandas de ~65k px. Contratos loud-fail INTACTOS: los planes de 17+ teselas siguen fallando en voz alta en las dos policies y en los requires de subida; páginas normales bit a bit (1 tesela, sin cambio).
- **Corrección causal [I] (orden §1.1):** el piso de aspecto 0.05 que comprimía era CÓDIGO ORIGINAL (`cac5014ff`, 2026-11-01), ANTERIOR a R1/R2 y R2b; el síntoma NEGRO nació con el merge del ciclo 3 (fork.50: quitar el piso → altura real → entra la ruta por regiones); el modo PAGINADO —que nunca recibió esos arreglos— también se ve negro: R1/R2/R2b NO causaron; cada fix del pipeline propio destapó la capa siguiente.
- **S1DIAG:** la línea de ruta añade `bandCeiling=N` (el techo usado) junto al `deviceLimit` real — un volcado con S1DIAG ON muestra `deviceLimit=16384 bandCeiling=4096 tiles=13` en la repro.
- Bump `versionCode` 51→52 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.52` (siguiente libre) — 1 push = 1 release. Doble verde en main + Determinism IDENTICAL. Se instala ENCIMA de fork.51 (firma ESTABLE). Ronda de validación (una sola sesión sobre esta build): **V6/6b/6c** — cap. 373, págs. 2 y 3 CON PÍXELES REALES en AMBOS modos del EXPERIMENTAL, igual que en HQ (OK = como HQ; NO OK = negro/comprimido/artefactos); páginas normales bit a bit; **V5+5b (R2b)** sin regresión — **y decide la ENCRUCIJADA predefinida: RUTA A (OK) cierra las filas S1 y Fallo I + regla de inversión acotada del EXPERIMENTAL; RUTA B (NO OK) el kill-switch deja la página como fork.49 y el EXPERIMENTAL pasa a condición de RETIRADA a decisión del usuario.**

## [Mihon Fix — S1 ciclo 4: las páginas gigantes se ven con píxeles reales en el EXPERIMENTAL (port del mecanismo del HQ: techo de teselas = límite REAL del dispositivo + kill-switch)] - 2026-12-05

> Orden del usuario 2026-12-05 «S1 CICLO 4: PORT DEL MECANISMO DEL VISOR HQ AL EXPERIMENTAL (páginas gigantes → píxeles reales)». PR #61 mergeada con merge-commit (commits conservados); fila Fallo I ABIERTA hasta el OK del usuario, fila S1 sigue ABIERTA (V6/6b/6c). Serie roja por comportamiento: `evidence/s1-ciclo4-red` (nunca se mergea). Detalle por commit, resolución del merge, runs, determinism y bloque 📲: tramo «MERGE PR #61 → release v0.21.3-fork.51» de `docs/REGISTRO.md`.

### Fixed
- **Fallo I / S1 ciclo 4 — páginas gigantes EN NEGRO en el EXPERIMENTAL tras fork.50 (solo la ruta por regiones):** los TRES sitios de troceado leían la RECLAMACIÓN del adaptador (`adapter.getLimits()` — 16384 en el dispositivo del usuario) y ninguno el límite REAL del dispositivo; el HQ lee `device.getLimits()` (su propia librería, la misma androidx.webgpu alpha06) y trocea a ese límite real, más bajo — por eso el HQ las pintaba y el EXPERIMENTAL las dejaba negras (texturas creadas sin error pero jamás renderizadas). Port: `DeviceTextureLimitPolicy` (pura) + wiring en `maxTextureDimension()`/`createFromImage()`/`uploadRegionTile()`.
- **Kill-switch de la fase GPU de la ruta por regiones:** cualquier aborto (subida de una banda, ensamblado) entrega la página a la ruta full-frame de fork.49 (su escalera + fallback BitmapFactory) — nunca el overlay de error, nunca una página visible en negro.
- **S1DIAG por banda:** la línea de ruta registra el `deviceLimit` real del dispositivo y cada banda su «texture ok/failed, device limit N» (preferencia OFF por defecto; páginas normales bit a bit).

## [Mihon Fix — S1 ciclo 3: la tira continua ya no aplasta las páginas altas; las páginas gigantes se decodifican por franjas] - 2026-12-05

> Orden del usuario 2026-12-05 «MERGE PR #60 + RELEASE v0.21.3-fork.50» (integración del ciclo 3 — colocación + regiones + S1DIAG), tras la orden de lectura verificada y la revisión del histórico del repo + verificación externa de la PR #60. PR #60 mergeada con merge-commit (13 commits conservados; auto-merge limpio, 0 conflictos). Serie roja por comportamiento: `evidence/s1-ciclo3-red` (nunca se mergea). Detalle por commit, runs, determinism y bloque 📲: tramo «MERGE PR #60 → release v0.21.3-fork.50» de `docs/REGISTRO.md`.

### Fixed
- **S1 ciclo 3 — la colocación de tira continua aplastaba las páginas altas (piso de aspecto 0.05, causa de los re-reportes de los ciclos 1+2)**: el piso de aspecto `coerceAtLeast(0.05f)` de la COLOCACIÓN continua (`AndroidxWebGpuContinuousViewer.kt:463/665`, presente desde `cac5014ff`, jamás tocado por #58/#59 — ambos solo decodificación) limitaba la altura de documento a 20× el ancho de tira y aplastaba 3.11× la repro 800×49740 (67149 px reales, 21600 colocados), viniera el frame completo o el fallback del ciclo 2. Ahora: colocación fit-ancho para CUALQUIER aspecto (`ContinuousPageHeightPolicy`, el mismo contrato del stock WebtoonStripImageView y del SCALE_TYPE_FIT_WIDTH de upstream; overlay medible clampeado a MAX_OVERLAY_PX — solo capa Compose, documento GPU y scroll con altura real) + **decodificación por REGIONES** para páginas que no caben en una textura (cada banda de tesela decodifica sola con `decode(region, sampleSize)` del decoder vendoreado ca.mpreg:imagedecoder:18 — 26-52 MB en CPU en vez del frame completo de 159 MB; banda infiel u OOM → cede al bucle full-frame de fork.49, jamás peor) + **observatorio S1DIAG en la app** (preferencia del lector de tira DESACTIVADA por defecto; «Compartir diagnóstico S1» comparte el archivo que responde la causa sin PC). Páginas normales bit a bit; REGLA DURA intacta (F, V1, V2, V3/V4, R2b). La fila S1 sigue ABIERTA hasta la ronda de uso diario (V6/6b/6c sobre fork.50); la fila nueva **Fallo H** (cambio de modo ↔ SystemUI) queda registrada SIN fix, fuera de alcance.
- Bump `versionCode` 49→50 + marcadores `build-state` en el mismo commit del merge (Regla 1). Release `v0.21.3-fork.50` (siguiente libre) — 1 push = 1 release (§6.5a). Doble verde en main + Determinism IDENTICAL. Se instala ENCIMA de fork.49 (firma ESTABLE). Ronda de validación (una sola sesión sobre esta build): **V6/6b/6c** (S1: cap. 373 de «Subiendo de Nivel 10.000 años en el futuro», pág. 2 = 800×49740 legible SIN comprimir en AMBOS modos del EXPERIMENTAL — anotar SUAVE (degradación diseñada: fallback entró) vs NÍTIDA como HQ; páginas normales bit a bit; opcional: ajustes del lector en tira → «Diagnóstico S1» → «Compartir diagnóstico S1») + **V5+5b** (R2b: salir del capítulo a mitad → volver → primer desliz sin salto; la posición no se pierde) — el OK del usuario cierra las filas S1 y R2b.

## [Mihon Fix — S1 ciclo 2: una página achatada en el EXPERIMENTAL queda estructuralmente imposible (confianza contra la cabecera REAL del archivo + guarda de proporcionalidad + fallback BitmapFactory proporcional)] - 2026-12-04

> Orden del usuario 2026-12-04 «busca y aplica soluciones + toma en cuenta el trabajo del repo base de mihon» + orden «merge PR #59 + release» (con la corrección de atribución de la revisión del usuario: el PR upstream mihon #3190 se CERRÓ SIN MERGE — la lección aplicada es del PR, no de la base). PR #59 mergeada con merge-commit `66a84894a` (commits conservados, sin conflictos — main no se movió desde la base de la rama; el bump 48→49 + marcadores VAN dentro del commit de integración). Serie roja por comportamiento: `evidence/s1-ciclo2-red` (run `47213956872`: 426 tests, 7 fallan contra las policies baseline; nunca se mergea). Detalle por commit, corrección de atribución, runs, determinism y bloque 📲: tramo «MERGE PR #59 → release v0.21.3-fork.49» de `docs/REGISTRO.md`.

### Fixed
- **S1 ciclo 2 — la garantía estructural**: la auditoría del wiring de fork.48 halló dos escapatorias — el bucle de confianza medía el frame contra la cabecera del PROPIO decoder (uno que capa su cabecera entrega un frame que «casa» con ella) y el techo de muestreo aceptaba CUALQUIER frame. Ahora: la referencia es la cabecera REAL del archivo (parse independiente, giro EXIF permitido; sin parse → la del decoder, como antes) + guarda de proporcionalidad en el techo (`acceptsDeliveredFrame`, tolerancia 1.25×: un frame que NO conservó el aspecto JAMÁS se coloca) + fallback BitmapFactory con `inSampleSize` proporcional (presupuesto 128MiB ARGB como el STOCK; el OOM al techo también cae al fallback antes de rendirse; fallo del fallback → conducta de hoy, jamás peor). Con la cabecera del decoder probada sana en el dispositivo (el STOCK la usa), TODOS los caminos terminan proporcionales — una página achatada queda estructuralmente imposible. La lección (peek de dimensiones reales + ruta BitmapFactory/SSIV) es del PR upstream mihon #3190, CERRADO SIN MERGE (AntsyLich, 16-ago-2026 — NO está en la base v0.21.3): al STOCK del fork lo protege su propio decoder de strips, ya en la base. Páginas normales bit a bit; REGLA DURA intacta (F, V1, V2, V3/V4, R2b). La fila S1 sigue ABIERTA hasta la ronda V6.
- Bump `versionCode` 48→49 + marcadores `build-state` en el MISMO commit de integración (Regla 1). Release `v0.21.3-fork.49` (siguiente libre) — 1 push = 1 release (§6.5a). Doble verde en main (Build & Test `47225661559` · Build APK `47225661597`) + Determinism IDENTICAL. Se instala ENCIMA de fork.48 (firma ESTABLE). Ronda de validación (una sola sesión sobre esta build): **V6/6b** (S1 ciclo 2: cap. 373 legible sin comprimir en AMBOS modos — anotar si se ve más SUAVE (degradación diseñada: el fallback BitmapFactory entró) o NÍTIDA como HQ (el decoder entregó bien el frame completo)) + **V5+5b** (R2b: primer desliz tras volver a la app sin salto; la posición no se pierde) — el OK del usuario cierra las filas S1 y R2b.

## [Mihon Fix — S1: las páginas largas legibles sin comprimir en el EXPERIMENTAL (observatorio de dimensiones + re-decode proporcional)] - 2026-12-04

> Orden del usuario 2026-12-04 «S1: páginas largas SIGUEN comprimiéndose en el visor EXPERIMENTAL» + enmienda v3 + repro (JPEG 800×49740). PR #58 mergeada con merge-commit (commits conservados; los conflictos de docs se resolvieron conservando TODAS las entradas de ambos lados). Serie roja por comportamiento: `evidence/s1-red` (nunca se mergea). Detalle por commit, resolución de conflictos, runs, determinism y bloque 📲: tramo «MERGE PR #58 → release v0.21.3-fork.48» de `docs/REGISTRO.md`.

### Fixed
- **S1 — páginas largas comprimidas en el EXPERIMENTAL (familia Fallo F, caso no cubierto)**: el diagnóstico probó que HQ y EXPERIMENTAL usan el mismo decoder full-frame y que la colocación no tiene ningún tramo fit-ventana — el caso no cubierto era la divergencia entre lo que el archivo dice y lo que el decode entrega (invisible para los tests JVM con decoders falsos). Ahora: parse de cabecera independiente (JPEG/PNG/WebP/GIF, probado con bytes reales de la clase de la repro, fixtures commiteados) + cada frame se contrasta con la cabecera del decoder; divergencia u `OutOfMemoryException` → re-decode con el submuestreo nativo PROPORCIONAL del propio decoder (el contrato del HQ: legible a menor resolución, jamás un aspecto comprimido) + **los 3 valores en logcat** (reales del archivo vs informadas por el decoder vs usadas por la colocación). Páginas normales bit a bit; REGLA DURA intacta (F, V1, V2, V3/V4, R2b). La fila F pasa a Corregido (ronda V3/fork.44; no se reabre) y vive la fila S1.
- Bump `versionCode` 47→48 + marcadores `build-state` en el mismo commit del push único (Regla 1). Release `v0.21.3-fork.48` (siguiente libre) — 1 push = 1 release (§6.5a). Doble verde en main + Determinism IDENTICAL. Se instala ENCIMA de fork.47 (firma ESTABLE). Ronda de validación (una sola sesión sobre esta build): **V5+5b** (R2b: primer desliz tras volver a la app sin salto; la posición no se pierde) + **V6/6b** (S1: cap. 373 legible sin comprimir en AMBOS modos; páginas normales sin cambios) — el OK del usuario cierra las filas R2b y S1.

## [Mihon Fix — R2b: el primer desliz tras volver a la app ya no salta a las primeras páginas (ancla de carga + prioridad de carga down-first)] - 2026-12-04

> Orden del usuario 2026-12-02 «R2b (variante de R2, disparador app-reentry): fix + build» + enmienda v2, mergeada por la orden «merge PR #57» del 2026-12-04. PR #57 (merge-commit `b82d3b747`, commits conservados, sin conflictos — main no se movió desde la base de la rama) en una push única con el bump. Diagnóstico con anclas: `docs/INFORME_REGRESION_VISOR_R2B.md`. Serie roja por comportamiento: `evidence/r2b-red` (run `47150885834`: 399 tests, 4 fallan contra las policies baseline; nunca se mergea). Detalle por commit, runs y bloque 📲: tramo «MERGE PR #57 → release v0.21.3-fork.47» de `docs/REGISTRO.md`.

### Fixed
- **R2b — salto a las primeras páginas al PRIMER DESLIZ tras volver a la app** (familia R2, solo el modo continuo): el gesto cancela el ancla de restauración (`ScrollableState`) y, con las páginas de ARRIBA aún en placeholder (0.7 → aspecto real 60+ de una tira), cada `onPageStored` crecía la tira bajo un `scrollPos` huérfano — el viewport caía a las primeras páginas y `updateChapterProgress` GUARDABA la posición mala. Ahora (enmienda v2, dos frentes): `ContinuousLoadingAnchorPolicy` (pura + 6 tests) — mientras quede CUALQUIER placeholder, cada relayout mantiene la página bajo el CENTRO del viewport con su fracción intra-página (el punto leído no se mueve); `ContinuousLoadOrderPolicy` (pura + 5 tests) — la cola de descarga baja primero (`[ref, ref+1…última, ref−1…0]`, el contrato del visor antiguo). REGLA DURA intacta: F (fit-ancho+ventana), gap (V1), R2 de entrada (V2), hardening R1 (V3/V4) — con sus tests.
- Bump `versionCode` 46→47 + marcadores `build-state` en el mismo commit del push único (Regla 1). Release `v0.21.3-fork.47` (siguiente libre) — 1 push = 1 release (§6.5a). Doble verde en main + Determinism: IDENTICAL. Se instala ENCIMA de fork.46 (firma ESTABLE). Ronda de validación: punto **V5** (dejar a mitad → salir de la app → volver → primer desliz sin salto) + 5b (la posición no se pierde) — V1–V4 vigentes; el OK del usuario cierra la fila R2b. S1 (páginas largas, PR #58) queda en espera de merge: el usuario confirma si persiste en ESTA build.

## [Mihon Fix — TABLERO 2026-12-02: Fallo D degradación limpia + T-15.5 policies a fork-core + checker Regla 2 endurecido + Fallo G verificado + casa pre-corrective borrada] - 2026-12-02

> Orden del usuario 2026-12-02 «tablero completo (inventario 1→5) + cierre por uso diario». Cuatro PRs mergeadas con merge-commit (commits conservados) en un ÚNICO push con bump; las filas se cierran por USO DIARIO del usuario. Detalle por merge, resolución de conflictos, fix-ups de compilación, runs y bloque 📲: tramos «TABLERO §2/§4/§5» de `docs/REGISTRO.md`.

- **Fallo D — DecodeException Truncated WebP en STOCK/HQ** (PR #52): el bug está en la frontera del caller — un archivo a medias queda en el caché y cada reapertura falla igual; ahora el visor descarta el caché y re-descarga UNA vez (TruncatedImageRecoveryPolicy, pura + 5 tests) y si persiste, degradación limpia al Error normal con Retry, sin crash.
- **T-15.5 fase 2 — policies a `fork-core`** (PR #53): 3 policies JVM-puras migradas con tests verbatim (LongStripFitPolicy, LibraryUpdateProgressPolicy, RetryErrorsPolicy; los tests de consumo quedan en app); regla de policies recogida en AGENTS.md §2. Escaladas con alcance propuesto (LibraryUpdateScope, MigrationGuardPolicy, DomainOverrideStore: puerto de tipos del domain / PreferenceStore) para orden aparte.
- **Checker Regla 2 endurecido** (PR #56): CLAIM_RE pegado y corto (`versionCode\W{0,10}?(?:(?:hoy|actual)\W{0,4})?(\d{1,3})(?!\w)`) — sha256/run ids/fechas ya no se leen como claims — con fixture rojo→verde (10 tests en `scripts/tests/`). Fila CERRADA.
- **Fallo G — «Editar dominio»** (PR #55): verificado ÍNTEGRO en main con anclas (G1 en los detalles de la extensión + G2 en la pestaña Fuentes + D6 long-press); nada que restaurar; fila abierta a uso diario. Fila del dispatch de determinismo CERRADA por decisión de auditoría (el job corre en cada push con código a main).
- **Casa** (PR #55): borrado con registro del pack pre-corrective (espejo kayb28/mihonfix-backup-precorrective por API, GET 404 confirmado · tag pre-corrective-20261130 remoto+local · bundle local de 79,8 MB) + checklist de rotación del token (la rotación la hace el usuario). Nota Manga Crab: `SourceUpdateStat.failures` cuenta títulos fallidos, no intentos.
- Bump `versionCode` 45→46 + marcadores `build-state` en el mismo commit del push único (Regla 1). Release `v0.21.3-fork.46` (siguiente libre: la fork.45 la publicó el tramo 1) — 1 push = 1 release (§6.5a). Determinism en main: IDENTICAL. Se instala ENCIMA de fork.45 (firma ESTABLE). El marcador pasa a 11 (Regla 2 y dispatch cerradas; D, G, T-15.5 restante y compañía quedan a uso diario).

## [Mihon Fix — TRASPASO tramo 1: A1 atajos de launcher · A3 refresco de trackers por lotes · A4 barra del lector configurable (+ docs de exploración)] - 2026-12-02

> Orden del usuario 2026-12-02 «merge integrado traspaso tramo 1 (#47 + #49 + #50 + #51) + release», sobre la orden «traspaso de funciones, tramo 1» (menú §3 de `INFORME_EXPLORACION_FORKS`). Cuatro PRs mergeadas SECUENCIALMENTE con merge-commit (commits conservados), en un ÚNICO push con el bump. Detalle por merge-commit, resolución de conflictos de append, runs y bloque 📲: tramos «MERGE PR #47/#49/#50/#51» de `docs/REGISTRO.md`.

- **A1 — Atajos de launcher** (PR #49, portado de J2K `MangaShortcutManager.kt:32/40`, Apache-2.0): «Seguir leyendo» (detalles del último manga leído) y «Última fuente» (catálogo de la fuente usada más recientemente) como atajos dinámicos del icono; la selección es una política pura testeada que respeta el presupuesto del launcher (los 4 atajos estáticos del manifest consumen hueco).
- **A3 — Refresco de trackers por lotes** (PR #50, portado de Yokai `LibraryUpdateJob.kt:317/335/631-638` `Target.TRACKING`, Apache-2.0): «Refrescar trackers» en el menú de la biblioteca sincroniza MAL/AniList/Kitsu de toda la biblioteca con pacing (lotes de 10, pausa de 1 s entre lotes del mismo tracker) y backoff anti-ráfaga (2 s·2ⁿ por fallo; agotado el presupuesto de 2 reintentos, el tracker se salta) — job nuevo del fork, `LibraryUpdateWorker` intacto.
- **A4 — Barra inferior del lector configurable** (PR #51, adaptado de J2K `ReaderBottomButton.kt:10-24`, Apache-2.0): elegir qué botones aparecen (default = barra actual: cero cambios si no se toca); catálogo acotado a las acciones del lector del fork (modo de lectura, rotación, crop, ajustes + WebView y capítulos anterior/siguiente), común a los 3 visores sin tocar el EXPERIMENTAL.
- **Docs de exploración** (PR #47): `INFORME_EXPLORACION_FORKS.md` publicado en el repo (catálogo comparativo J2K/Yokai/SY y menú de adopción §3 — la base de este traspaso).
- Bump `versionCode` 44→45 + marcadores `build-state` en el mismo commit del push único (Regla 1). Release `v0.21.3-fork.45` (siguiente libre: la fork.44 la publicó el merge #48) por push a main — 1 push = 1 release (§6.5a). Determinism en main: IDENTICAL. Se instala ENCIMA de fork.44 (firma ESTABLE). Las filas de A1/A3/A4 quedan ABIERTAS para las rondas del usuario («Atajos de launcher» · «Refresco de trackers» · «Barra del lector»); su OK las cierra.

## [Mihon Fix — Visor EXPERIMENTAL: sin líneas entre capítulos con Gap=0 (FIX 0) + viewport-culling (hardening R1) + restore fijo (R2)] - 2026-12-02

> Orden del usuario 2026-12-02 «merge PR #48», sobre la orden «regresiones visor R1/R2» y su enmienda v2 (re-chequeo del usuario: las líneas son ENTRE CAPÍTULOS, dos títulos comprobados). PR #48 (10 commits, rama `fix/regresiones-visor-r1r2`, CI verde en rama y en main): el visor continuo respeta el ajuste «Gap» del usuario (default 0 desde `92a71bd0e` — reaparición de las «barras negras», TRASPASO §23) en lugar de la banda fija del 10 % que lo ignoraba; la selección de teselas se recorta al viewport con fallo alto (hardening — no explica las rayas finas); el ancla del restore no se libera hasta que el aspecto REAL de su página llegó. Serie roja por comportamiento en `evidence/r1r2-red` (5 tests: 2 del gap + 3 de R1/R2; nunca se mergea). Diagnóstico y condición de visibilidad con anclas: `docs/INFORME_REGRESIONES_VISOR_R1R2.md` (nota fechada de la enmienda v2). Detalle por commit, runs y bloque 📲: tramo «MERGE PR #48 → release v0.21.3-fork.44» de `docs/REGISTRO.md`.

### Fixed
- **Líneas negras ENTRE CAPÍTULOS en el EXPERIMENTAL continuo (FIX 0 — el síntoma)**: `relayout()` pintaba un 10 % del ancho de superficie FIJO en cada frontera de capítulo, ignorando el ajuste «Gap» (0..100, default 0). Ahora el gap sigue el ajuste (`ContinuousGapPolicy`, la misma lectura que el HQ: `continuousGap / 100f`) — con el default 0 no pinta nada — y cambiar el ajuste re-layouta y redibuja en vivo. Condición de visibilidad (por qué solo algunas fronteras): solo las transiciones ENTRE capítulos llevan gap; ancho único de tira (descarta anchos/escalados de vecinas); la franja solo existe si ambos capítulos tienen páginas y se ensancha transitoriamente mientras la vecina no tiene textura.
- **Restore que caía a la primera página (R2)**: el ancla del restore no se libera hasta que el aspecto REAL de su página llegó (`ContinuousRestorePolicy`); la cola queda pegada a su página mientras la tira crece.
- **Tira larga sin regresión (REGLA DURA)**: la colocación fit-ancho+ventana (`LongStripFitPolicy`/`PagedPagePlacement`) y sus tests quedan intactos — el fix del Fallo F se conserva.

### Build 📲
- Bump `versionCode` 43→44 + marcadores `build-state` en el MISMO commit de integración (Regla 1). Release `v0.21.3-fork.44` (siguiente libre: la fork.43 la publicó el merge #46) por push a main — 1 push = 1 release (§6.5a). Determinism en main: IDENTICAL. Se instala ENCIMA de fork.43 (firma ESTABLE). R1 queda declarada como HARDENING asociado (su firma — bandas grandes — no coincide con las rayas finas reportadas); las filas del gap (síntoma), R1 y R2 se cierran con el OK del usuario tras la ronda del visor a 4 puntos.

## [Mihon Fix — Portadas: respetar «Actualizar automáticamente los metadatos» al aplicarlas (fix portadas A′)] - 2026-12-01

> Orden del usuario 2026-12-02 «merge #46», sobre el diagnóstico del informe de investigación de portadas. PR #46 (5 commits, rama `fix/portadas-refresco`, CI verde en rama y en main): restaurado el contrato de la era Tachiyomi que J2K y Yokai conservan — la portada solo cambia si se piden detalles (la opción) o si el usuario refresca el título a mano. Serie roja por comportamiento en `evidence/portadas-red` (3 tests; nunca se mergea). Detalle por commit, runs y bloque 📲: tramo «MERGE PR #46: fix portadas A′ → release v0.21.3-fork.43» de `docs/REGISTRO.md`.

### Fixed
- **Portadas re-descargadas con la opción desactivada** (rojo→verde por comportamiento): `UpdateMangaFromRemote` aplicaba cualquier `thumbnail_url` distinta que una fuente devolviera en la ruta de capítulos — con un CDN que rota URLs, cada actualización de biblioteca borraba el caché y re-descargaba la misma imagen. Ahora decide `CoverRefreshPolicy` (política pura nueva): sin `fetchDetails` ni `manualFetch` un cambio de URL NO se aplica —cosmético (rota el query) o real (otra ruta u host) por igual—; ni URL nueva, ni borrado del caché, ni `coverLastModified`. Con la opción activa o refresco manual, el comportamiento previo se conserva rama a rama (fuente local; portada personalizada nunca se borra). Riesgo aceptado: una portada nueva de verdad no se aplica sin la opción o refresco manual.
- **Diagnóstico en paralelo**: cada cambio descartado deja un log INFO con prefijo `CoverRefreshPolicy:` (manga, fuente, host y COSMETIC/REAL) — visible con `adb logcat` también en release; sin toasts ni UI. Checklist «PORTADAS» (P1/P2/P3) en `docs/VALIDACION_DISPOSITIVO.md`.
- **String de la opción** (`es` + `base`): el resumen dice las dos rutas — con la opción activada al actualizar la biblioteca; desactivada, solo al refrescar el título manualmente.

### Build 📲
- Bump `versionCode` 42→43 + marcadores `build-state` en el MISMO commit de integración (Regla 1). Release `v0.21.3-fork.43` (siguiente libre: la fork.42 la publicó el ciclo 2 del Fallo F) por push a main — 1 push = 1 release (§6.5a). Determinism en main: IDENTICAL. Se instala ENCIMA de fork.42 (firma ESTABLE).

## [Mihon Fix — Fallo F ciclo 2: ruta real del paginado testeada + techo seguro de spec + degradación visible] - 2026-12-01

> Orden del usuario 2026-12-02 (§1: fallo F persistente en fork.41 → fix + build). PR #45 (9 commits, rama `fix/fallo-f-ciclo2`, CI verde; diagnóstico completo en `docs/INFORME_FALLO_F_CICLO2.md`): el wiring del PR #21 llegó íntegro a la build y la ruta paginada quedó probada correcta por test REAL (`PagedPagePlacement` + `PagedPagePlacementTest`).

### Fixed
- **Presupuesto de cuads falla ALTO** (rojo→verde): un plan de teselas que excede lo dibujable en un frame truncaba EN SILENCIO la parte inferior de la página; ahora `IllegalArgumentException` accionable + el mismo chequeo al subir (overlay de error con Retry).
- **Techo seguro de spec** si `getLimits()` excepciona: 8192 (suelo garantizado por spec), no el 16384 pedido — cierra la cadena createTexture→breaker(3 fallos)→degradación silenciosa al pager HQ.
- **Hardening**: `setPage` limpia `placedPages` (la ruta que empuja último posee el frame).

### Added
- **La degradación de sesión del visor se AVISA** (toast): EXPERIMENTAL→HQ→STOCK era invisible y su ajuste-entero de una tira es indistinguible del bug de colocación — el aviso hace decisiva la ronda de dispositivo (checklist §4 del informe).

### Build 📲
- Bump `versionCode` 41→42 + marcadores `build-state` en el mismo commit (Regla 1). Release `v0.21.3-fork.42` por push a main (§6.5a: tren = 1 push = 1 release). Se instala ENCIMA de fork.41 (firma estable).
## [Mihon Fix — CONSOLIDACIÓN 2026-11-29/30 (PROMPT 16-C): los 13 merges a main + release v0.21.3-fork.40] - 2026-11-30

> Encargo PROMPT 16-C (cierre de la consolidación). Los 13 PRs fusionados a `main` en orden con verde verificado por API tras cada push: #24, #27, #28, #30, #29 (fix Regla 2 `20ddc64e5`), #40, #31, #36, #32, #35, #37, #38, #39 — run ids citados en `docs/REGISTRO.md` (entrada «CONSOLIDACIÓN 2026-11-29/30»).

### Other
- **Build consolidada 📲 (merge #39 `df543f903`, run 46338078873):** `MihonFix-0.21.3-build-df543f9-20261130-0159-arm64.apk` — sha256 `512f4f6615c126750ffa7c546139d71b44074dadfe3f6be8ff530e241a659835`, cert ESTABLE. Determinism check de la misma run: IDENTICAL.
- **Release `v0.21.3-fork.40`** (creada por el job Publish del merge #36): APK + BUILD-INFO de convención, triple sha256 `2eebce05…` verificado; merges posteriores: Publish se salta (guard idempotente, versionCode congelado).
- **Fila «INSTALAR-\* pre-#31» CERRADA:** con #31 en main, los pushes solo-docs no generan artefactos (demostrado por el merge #37: solo Build & Test).
- **PRs #20–#26 intactos (INTOCABLES):** 9 bugs pendientes del encargo de bugfix; colisión futura #22 ↔ #39 (DomainOverride ahora en fork-core) anotada en REGISTRO.

## [Mihon Fix — T-15.2: coherencia docs ↔ Gradle verificada automáticamente] - 2026-11-29

> Rama `infra/t15-2-docs-consistency`, PR abierto SIN MERGE. Encargo PROMPT 15 (infraestructura del proceso). Sin build instalable nueva: scripts + docs + CI.

### Added
- **`scripts/check_docs_consistency.py` (stdlib puro, < 5 s, sin red ni SDK):** compara los documentos vivos (`AGENTS.md`, `docs/HISTORIA.md`, `docs/ESTADO.md`, `README.md`) contra `app/build.gradle.kts`. Tres reglas: (1) marcador `<!-- build-state: versionCode=40 versionName=0.21.3 applicationId=app.mihonfix -->` en cada doc vivo; (2) afirmaciones de `versionCode` actual («versionCode (hoy N)», «versionCode actual N», «versionCode N») deben coincidir con el Gradle — los históricos (`REGISTRO`, `CHANGELOG`, `TRASPASO`, `INFORME_*`), vallas de código y contextos «de 39 a 40» quedan fuera; (3) shas citados en líneas de `main`/`punta`/`tip` verificados con `git cat-file -e` (en repos superficiales — checkout depth=1 de la CI — son AVISO, no fallo; decisión documentada). Modos: `--warn` (default, local) / `--check` (CI).
- **Marcador `build-state` en los 4 documentos vivos** + corrección de las afirmaciones caducadas («versionCode (hoy 39)» en `AGENTS.md` §7.3 y «versionCode 39» en `docs/HISTORIA.md` — misma redacción que el PR #27 para fusión limpia).
- **Paso «Docs consistency check» en ambos workflows:** job «Spotless & Unit Tests» de `build_apk.yml` (hereda su condición `skip_tests`) y job «Build & Test App» de `build.yml`, siempre en modo `--check`.
- **`AGENTS.md` §8 «Estado vivo de la documentación»** y nota del fork en `CONTRIBUTING.md`: formato del marcador, reglas, cómo actualizarlo en el mismo commit que cambie el Gradle.

### Fixed
- La incoherencia detectable por máquina ya no depende de que alguien la vea: la CI falla sola (rojo demostrado sobre `main` actual: `AGENTS.md:152` y `HISTORIA.md:9` afirmaban 39 contra el 40 real del Gradle).

## [Mihon Fix — T-15.1: la CI verifica el APK (job «Verify Build Output»)] - 2026-11-29

> Rama `infra/t15-1-verify-build-output`, PR abierto SIN MERGE. Encargo PROMPT 15 (infraestructura del proceso). Sin build instalable nueva: es infraestructura de CI.

### Added
- **Job «Verify Build Output» (`.github/workflows/build_apk.yml`, `needs: Build Release APK`):** la misma CI que compila verifica que la build es entregable: certificado ESTABLE (`scripts/verify_apk_signature.py`), `applicationId` exacto, `versionCode` ≥, `versionName` = (todo contra `app/build.gradle.kts`), sha256/tamaño del APK arm64, y que el log del run NO contenga «No custom keystore found in secrets. Falling back to debug signing.» — más la comprobación dura del secreto `KEYSTORE_BASE64`. Descarga SOLO el artefacto `INSTALAR-<sha>` (nunca el unminified de 211 MB).
- **`scripts/verify_build_output.py` (stdlib puro):** el mismo verificador ejecutable en local (`python3 scripts/verify_build_output.py <apk>`); reutiliza `scripts/verify_apk_signature.py`, busca `aapt2` (SDK del runner, caché de Gradle o `--aapt2`) y falla con mensaje claro si no lo encuentra.
- **Artefacto `BUILD-INFO-<sha>` + job summary:** `package`, `versionCode`, `versionName`, `sha256`, `size`, `certSha256` — el bloque 📲 «BUILD PARA INSTALAR» se copia del job summary, sin descargar nada.

### Changed
- `AGENTS.md` §7: la verificación pasa de «manual, antes de entregar» a «automática en CI».

## [Mihon Fix — T-15.3: la CI no compila APKs en pushes solo-documentación] - 2026-11-29

> Rama `infra/t15-3-no-apk-docs`, PR abierto SIN MERGE. Encargo PROMPT 15 (infraestructura del proceso). Sin build instalable nueva: es CI.

### Changed
- **`build_apk.yml` — trigger `push` con `paths-ignore: ['**.md', 'docs/**']`:** un push que solo toca documentación no dispara el workflow — antes generaba ~342 MB de artefactos (131 MB instalable + 211 MB unminified) que nadie instala. Un push mixto (código + docs) SÍ construye, con los mismos artefactos que hoy; `workflow_dispatch` SÍ construye siempre (los filtros de rutas no afectan al disparo manual).
- **Decisión documentada — «Spotless & Unit Tests» también se filtra en pushes solo-docs** (AGENTS.md §2): un push que solo toca `.md` no puede ensuciar código; cualquier cambio de `.kt/.kts/.py/.yml` sí dispara el workflow completo; es la misma política que «Build & Test» aplica a los PRs desde upstream (`paths: '!**.md'`); y queda el escape de `workflow_dispatch`. La recomendación del encargo era mantenerlo siempre, pero mantenerlo exigiría un job de detección de rutas secuencial previo (la alternativa por-job retrasaría el check en cada push) para un caso que no puede romper código.
- **Job «Build Unminified APK (No R8)» acotado a `main` o a `workflow_dispatch` con el input nuevo `upload_unminified`:** su artefacto `NO-INSTALAR-` es ayuda de depuración con la mitad del coste de almacenamiento por push y en ramas de PR casi nadie lo descarga. Conserva `always()`: si la build release falla en `main`, la unminified sigue compilándose como ayuda de diagnóstico.
- **Ajuste D (CHAT_EQUIPO.md / PROMPT 14-A):** «Build Release APK» y «Build Unminified APK» ahora dependen de «Spotless & Unit Tests» (`needs: checks` + `if: checks.result == 'success' || 'skipped'`) — una run con tests rojos no compila APKs ni publica `INSTALAR-<sha>` (antes existían artefactos instalables de commits rojos: la basura que reportó el usuario). El escape de `workflow_dispatch` con `skip_tests` sigue construyendo. Los jobs de extensiones quedan fuera por la restricción del encargo («no tocar los jobs de extensiones ni su detección»).

## [Mihon Fix — T-15.7: release por merge (GitHub Release con APK + BUILD-INFO)] - 2026-11-29

> Rama `infra/t15-7-release-per-merge` (integra por merge la rama de T-15.1: el job
> necesita a «Verify Build Output» y su BUILD-INFO), PR abierto SIN MERGE. Encargo
> PROMPT 15. `release.yml` de upstream REVISADO y descartado (guard de repositorio
> `mihonapp/mihon` en cada job, secretos inexistentes, doble build) — decisión en
> `docs/REGISTRO.md`. La release NO sustituye al bloque 📲.

### Added
- **Job «Publish GitHub Release» (`build_apk.yml`, `needs: [Build Release APK, Verify Build Output]`):** en cada push a `main` (y en el canal de pruebas `release/test`) publica una GitHub Release permanente con el APK arm64 firmado y el `BUILD-INFO.txt` de T-15.1, sin segunda compilación — reutiliza los artefactos de la MISMA run, y el cuerpo de la release se arma DESDE BUILD-INFO (package, versionName, versionCode, sha256, size, certSha256): el sha256 del cuerpo es por construcción el que la CI ya verificó. `permissions: contents: write` solo a nivel de job (el workflow sigue en `contents: read`).
- **Etiquetado `v0.21.3-fork.<versionCode>`** (hoy `v0.21.3-fork.40`): el versionCode es la identidad monotónica del entregable (AGENTS.md §7.3), autodocumentada frente al bloque 📲 y sin colisión con el histórico `v0.21.3-fork.1`. En `release/test` el tag lleva sufijo `-test` y la release se marca prerelease (canal de pruebas permanente: «TEST»).
- **Efecto colarial conocido:** `update_website.yml` se dispara al publicar/editar/borrar una release y falla en el fork (sin `MIHON_BOT_TOKEN`) — ya documentado el 2026-11-19, sin impacto en el APK.

## [Mihon Fix — T-15.4: higiene de ramas (inventario + herramienta)] - 2026-11-29

> Rama `infra/t15-4-branch-hygiene`, PR abierto SIN MERGE. Encargo PROMPT 15. Sin build: herramienta + docs. Nada aplicado — el inventario requiere aprobación del usuario.

### Added
- **`scripts/archive_branch.py` (stdlib):** clasifica las ramas por ancestro real (`git merge-base --is-ancestor`) — no por nombre ni memoria. `--dry-run` por defecto; `--apply` solo con `--push-url` y solo sobre ramas mergeadas; `evidence/*` solo con `--include-evidence` y tras documentar su rojo en REGISTRO. Protegidas por Ajuste C del CHAT_EQUIPO: `evidence/t-c-red` y `evidence/t-d-red`.
- **Convención de higiene en `AGENTS.md` §3:** rama de PR mergeada → borrar; líneas históricas → `archive/<nombre>`; `evidence/*` → borrar solo con rojo documentado y encargo cerrado; `main`/no-mergeadas/`kayb28-patch-1` → nunca sin orden.
- **Inventario de las 39 ramas en `docs/REGISTRO.md`** (categoría, tip, acción propuesta y motivo por rama) — pendiente de aprobación del usuario antes de aplicar nada.

## [Mihon Fix — T-15.6: builds deterministas (SOURCE_DATE_EPOCH del commit)] - 2026-11-29

> Rama `infra/t15-6-deterministic-builds`, PR abierto SIN MERGE. Encargo PROMPT 15.
> Sin build instalable nueva: cambio de CI + build script — el APK resultante es el mismo
> binario, con nombre derivado del commit.

### Added
- **`SOURCE_DATE_EPOCH` = timestamp del commit (T-15.6):** el job «Build Release APK» exporta el timestamp del commit (`git log -1 --pretty=%ct`) — nunca el reloj del runner — y el nombre del APK instalable pasa a derivarse de él: `MihonFix-0.21.3-build-<sha>-<yyyymmdd-hhmm>-arm64.apk` con `<yyyymmdd-hhmm>` = fecha UTC del commit. Mismo commit → mismo nombre, siempre.
- **Job «APK Determinism Check» (`build_apk.yml`):** compila el MISMO commit dos veces (la segunda con `:app:clean --rerun-tasks --no-build-cache` para forzar recompilación real) y compara el sha256 del APK arm64 de ambas; escribe los dos hashes y el veredicto al job summary y FALLA si difieren. Corre en `main`, en ramas `infra/*` y bajo `workflow_dispatch` con el input nuevo `check_determinism`.
- **ZIPs de Gradle reproducibles (defensivo):** `build.gradle.kts` raíz fija `preserveFileTimestamps=false` + `reproducibleFileOrder=true` para toda tarea `AbstractArchiveTask` de todos los proyectos — el repo no tiene tareas Zip propias hoy (el APK lo empaqueta AGP/zipflinger; los artefactos de CI los comprime `upload-artifact`), pero cualquier ZIP futuro nace reproducible.

### Investigado y documentado (sin sobreventa)
- El empaquetado interno del APK (orden/timestamps de las entradas del zip) lo controla AGP, no Gradle: el determinism check es el que MIDE la realidad por commit — verde = determinista con ese toolchain.
- La firma v2/v3 del APK podría llevar metadatos del firmante dependientes del reloj: si el job saliera rojo con el mismo input, esa es la causa documentada (no se promete más de lo cumplible — AGENTS.md §2).
## [Mihon Fix — T-15.8: política de merges preautorizados (PROPUESTA, no aplicada)] - 2026-11-29

> Rama `docs/t15-8-politica-merges`, PR abierto SIN MERGE. BORRADOR: no modifica AGENTS.md
> ni el proceso; la decisión es del usuario.

### Added
- **`docs/POLITICA_MERGES.md`:** propuesta con dos categorías (PREAUTORIZADO — CI doble verde, sin comentarios pendientes, REGISTRO al día, sin superficies sensibles, sin tocar otras ramas, puertas propias cerradas / REQUIERE ORDEN EXPLÍCITA — firma, applicationId, versionCode, workflows, migraciones, extensiones, fork-core, cambios estructurales), procedimiento y la lista de los 15 PRs abiertos con su categoría al corte 2026-11-29.

## [Mihon Fix — T-15.9: sección DIAGNÓSTICO en «Acerca de»] - 2026-11-29

> Rama `feat/t15-9-diagnostics-screen`, PR abierto SIN MERGE. Encargo PROMPT 15 (fase 4).
> Pendiente de validación en dispositivo (checklist en esta entrada).

### Added
- **Sección «Diagnóstico» plegable en Ajustes → Acerca de (T-15.9):** cinco datos, todos leídos del dispositivo en runtime — nada hardcodeado: `applicationId` entregado, versión (nombre · código) del paquete instalado, **SHA de la build** (`BuildConfig.COMMIT_SHA`, inyectado por `mihon.gradle.getLatestCommitSha()` = `git rev-parse --short HEAD` — el mismo sha corto que nombra el artefacto de CI `MihonFix-0.21.3-build-<sha>-…-arm64.apk`), **huella del certificado de firma** (SHA-256 del bloque de firma del APK instalado — el cert estable del fork es `DE7889F3…D1296AD0`) y **sha256 del APK instalado** — solo bajo botón explícito «Calcular sha256 de esta build» con barra de progreso (streaming en trozos de 1 MiB; nunca al arrancar). Botón «Copiar línea de diagnóstico» con la línea accionable: `MihonFix 0.21.3 (40) · app.mihonfix · build <sha> · <fecha> · cert DE7889F3… · apk sha256 <hash>` (pura, testeada). Cadenas base + es; sección colapsada por defecto.
- **Tests:** `AboutDiagnosticsLineTest` (3) — el formato de la línea queda fijado: formato completo, prefijo de 8 hex del cert con elipsis, y degradación visible de los null («cert —», «apk sha256 no calculado»).

## [Mihon Fix — T-15.10: aislamiento del fork — ADR-001 + piloto fork-core (DomainOverride)] - 2026-11-29

> Rama `infra/t15-10-fork-core-pilot`, PR abierto SIN MERGE (colisión conocida con el PR
> #22 sobre DomainOverride.kt — es parte de lo que el ADR mide; orden Enmienda A).
> Encargo PROMPT 15 (fase 5): PLAN + PILOTO, no migración completa. La migración completa
> es T-15.5 y sigue bloqueada por la Enmienda A.

### Added
- **`docs/ADR-001-aislamiento-fork-core.md`:** decisión (módulo `fork-core` JVM puro + cableado mínimo), las 4 alternativas con razonamiento, los datos medidos contra upstream (merge-base `e588e0435`: 382 commits / 175 ficheros / 13 ficheros y 2012 líneas en core/common / 67 líneas en ficheros upstream-modificados), el mapa de colisiones policies↔PRs-abiertos (prueba a nivel de fichero de la Enmienda A) y el plan por fases con coste de conflicto medido.
- **PILOTO `fork-core/` (módulo Kotlin JVM puro):** `DomainOverrideRule` (validación D4) y `DomainOverrideHelper` (reescritura D2–D7) movidos SIN cambio de semántica — única adaptación la exigida por el encargo: el helper toma la búsqueda de reglas como función (`(String) -> String?`) y el `DomainOverrideStore` queda en core/common conectado con una línea (`DomainOverrideHelper(domainOverrideStore::targetFor)` en NetworkHelper). `settings.gradle.kts` (+1 línea = cableado en fichero de upstream), `core/common/build.gradle.kts` (`api(projects.forkCore)`).
- **Tests repartidos (aserciones sin cambios):** 9 de los 12 de `DomainOverrideTest` movidos VERBATIM a `fork-core/src/test/` (D2–D7, construcción adaptada al puerto con un map); los 2 de store (D1) quedan en core/common.
## [Mihon Fix — PROMPT 12 T-D: actualizar biblioteca según filtros + recuento en la notificación] - 2026-11-28

> Rama `feat/t-d-actualizar-segun-filtros`, PR #26 abierto SIN MERGE. Ciclo red→green:
> rojo por comportamiento en `evidence/t-d-red` (`efdcb095`, run 46165724412, 8+ FAILED;
> NUNCA se mergea) → verde final `087df1c95` (doble verde CI, runs 46164147578 /
> 46164142492).

### Added
- **Acción «Actualizar biblioteca según filtros»** en el menú de la biblioteca: actualiza
  SOLO los títulos que cumplen los filtros aplicados (downloaded / sin leer / empezados /
  con marcadores / completados / con error de actualización, semántica TriState idéntica a
  la pantalla) — sin depender de categorías (muchos títulos no las tienen).
  Si el filtro no coge ningún título: aviso claro y NO se programa ninguna pasada vacía.
- **Recuento en la notificación de progreso:** «X de Y títulos» además del porcentaje,
  para poder validar el alcance de la pasada.

### Other
- `LibraryUpdateWorker.startNow(mangaIds)`: nueva sobrecarga con lote explícito
  (`KEY_MANGA_IDS`); pasada parcial (`isFullPass = false`). Las rutas por categoría,
  fuente y biblioteca completa quedan intactas (contrato respetado).
- `LibraryUpdateScope` y `LibraryUpdateProgressPolicy`: policies puras con tests JVM.

## [Mihon Fix — P10: correctivo de auditoría P0/P1] - 2026-11-27

### Fixed
- Migración (P0): el destino sin capítulos aborta ANTES del paso destructivo (P0-2);
  `favoriteAt` del target ya en biblioteca ya no se pisa con `now()` cuando
  `replace = false` (P0-3); portada y borrado de descargas contenidos con
  `runCatching` (P0-1); un track que `migrateTrack` no puede migrar se conserva con
  aviso en el log, sin borrado silencioso (P0-4); `maxChapterRead` solo con números
  de capítulo reconocidos (P0-5).
- Fallback WebView (P1): la sonda de conectividad solo corre en fallos reales, ya no
  por cada respuesta 200 (P1-1); un engine reutilizado ya no retiene el `WebViewClient`
  con la sesión anterior (P1-2); el temporizador `postDelayed(NAV_MAX_WAIT)` se cancela
  (P1-3); los abortos del desafío por la ruta legacy exigen la clave de sesión — un
  iframe ya no puede abortar el fallback (P1-4); `FALLBACK_CODES` reducido a códigos
  deterministas 403/405/406/409/425/429 + 5xx (P1-5); mapas por host con tope LRU de
  128 entradas (P1-6).
- Visor (P1): REUPLOAD de DECODE/STORAGE con tope de 2 intentos — una imagen corrupta
  ya no entra en bucle (P1-8); el Retry manual arranca con presupuesto de intentos
  nuevo (`resetAttempts`) (P1-9).

### Other
- Verificación previa V1–V5 con veredictos documentados (`docs/INFORME_VERIFICACION_P0P1.md`):
  P1-11 NO-CONFIRMADO (las descargas no son children del job del lector), T-10.15 PARCIAL
  sin parche (AAR binario, no demostrable; validación en dispositivo), P1-7 CONFIRMADO
  app-level → solo KDoc.
- AGENTS.md §7.3: `versionCode` corregido a 40 (doc).


All notable changes to this project will be documented in this file.

The format is a modified version of [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
- `Added` - for new features.
- `Changed ` - for changes in existing functionality.
- `Improved` - for enhancement or optimization in existing functionality.
- `Removed` - for now removed features.
- `Fixed` - for any bug fixes.
- `Other` - for technical stuff.

## [Mihon Fix — PROMPT 12 T-C: reintento sin efecto — alcance = lista visible + resumen con recuento] - 2026-11-28

> Rama `fix/t-c-reintento-sin-efecto`, PR #25 abierto SIN MERGE. Bug de campo del usuario en
> build 2f4e0b8dc: el botón «Reintentar títulos con error» no producía efecto visible. Ciclo
> red→green: rojo por comportamiento en `evidence/t-c-red` (`c76e8a63`, run 46165687939,
> 3 FAILED: tc_2 ×2 + tc_3; NUNCA se mergea) → verde final `8c09c6b26` (doble verde CI,
> runs 46162628408 / 46162623501).

### Fixed
- **Alcance del lote = la lista en pantalla (`passScope` = store ∩ visible):** el snapshot
  crudo de `getErrorMangaIds()` incluía títulos que ya no están en la lista (no favoritos o
  borrados de la biblioteca); reintentarlos no produce cambio visible y la pulsación parecía
  inerte. Ahora se reintenta exactamente el conjunto mostrado.
- **Aviso con recuento al terminar el lote:** snackbar «N reintentados: M bien, K siguen
  fallando» (`update_errors_retry_summary`, base + es) — antes no existía ningún resultado.
- Los éxitos siguen saliendo de la lista al instante (auto-limpieza del store intacta) y la
  doble pulsación sigue sin lanzar un segundo lote (T-B 5.4, test tc_5).

### Other
- `RepairLinksScreen` auditada por el diagnóstico: su menú está cableado; sin acciones de
  recarga sueltas. No se tocó.

## [Mihon Fix — P7: motor web secundario, gatillo «todos los fallos» (W1–W5)] - 2026-11-27

> Rama `feat/p7-webview-fallback-all-failures`, PR abierto SIN MERGE (puerta: validación en
> dispositivo del usuario). Ciclo red-green por comportamiento: rojo `682889285`
> (run 45918320778, 9 FAILED legítimos) → verde final `dcba12e2b`
> (run 45929735205, 18/18 WebViewFallbackPolicyTest PASSED, APK firma ESTABLE).

### Added
- **W1 gatillo ampliado (`408e7dc9a`):** cualquier código HTTP de error (400–599) dispara el
  intento WebView; los que ya disparaban (403/503) siguen igual. Decisión del usuario: modelo
  de tres capas (OkHttp → WebView automático → triaje manual); «mejor» = más capaz, no más
  rápido; el coste lo acotan las guardas.
- **W2 rama de excepción (`689a5375c`):** IOException/SocketTimeout/etc. del primer intento
  OkHttp también reciben el segundo intento WebView (hooks protegidos en `WebViewInterceptor`).
  Si el WebView no produce respuesta, la excepción ORIGINAL se propaga — nunca se tragan errores.
- **W3 exención técnica, vetable (`9c2713a55`):** sin conectividad total (modo avión / sin red)
  no se dispara el WebView (no puede funcionar; ahorra batería). Vetable por el usuario hasta
  la puerta de merge.
- **W4 cooldown configurable (`792149002`):** preferencia
  `webview_fallback_cooldown_minutes` (default conservador 10 min = baseline auditada).
  Guardas intactas: 1 reintento WebView por petición, cerradura por host, piscina caliente 2 min.
  Test de no-amplificación: N peticiones fallidas a un host caído → ≤1 WebView por petición.
- **W5 informe por host (`b0ca58414`):** registro por host de «fallback usado / resultado»
  (intentos/éxitos/fallos, último código o tipo de error) vía
  `WebViewFallbackPolicy.usageReport()` + línea de log por intento, alimentando los informes
  de fuentes problemáticas.

### Changed
- **Extracción `WebViewFallbackPolicy` (rojo `682889285`):** las reglas de disparo y el
  cooldown por host salen del interceptor a una capa pura (JVM-testeable), verbatim del estado
  auditado; el interceptor solo cablea. Principio «motor pequeño propio»: el motor OkHttp solo
  se envuelve.

### Other
- Docs del ciclo: `docs/ESTADO.md` (diagnóstico PROMPT-D, `a2765b7b2`),
  `docs/INFORME_MOTOR_WEB_REFORZADO.md` y esta sección. Runs: roja 45918320778; verde final
  45929735205 (Spotless + 18 tests + APK ESTABLE). PR abierto, sin merge.

## [Mihon Fix — T6: máquina de estados de página cableada + fix del drift del visor continuo (P1+P2)] - 2026-11-26

> Rama `feat/t6-page-state-machine-wiring` (cableado T6a + ciclo correctivo R1–R4), merge a `main` por commit de merge. Validación: Ronda 2 en dispositivo del usuario (build `…ce3db2d`) y puerta de merge de zoom aprobada el 2026-11-26 — modos paginados L2R/R2L/vertical × pellizco + doble toque en EXPERIMENTAL: 6/6 OK (evidencia = dispositivo del usuario).

### Added
- **Cableado T6a (`f0dcab3`, verde en `d986bc5` → `f0dcab3`; CI run 45647679860):** `AndroidxWebGpuBaseViewer` dirige el ciclo de vida de sus páginas con la máquina `ViewerPageStateMachine` vía el nuevo `ViewerPagePresentationController`: fallos clasificados (HTTP/NETWORK/DECODE/STORAGE/CANCELLED/UNKNOWN), transitorios re-recargan del loader mientras quede presupuesto, DECODE/STORAGE re-suben desde el stream ya descargado, CANCELLED no se reintenta solo y el Retry manual funciona siempre. STOCK/HQ intactos (usan holders propios — este cableado no los toca).

### Fixed
- **Fallo B — drift +1 al reabrir un capítulo (regla P1+P2, `e3ade9c`):** la restauración del visor continuo EXPERIMENTAL reporta ahora la página que contiene el TOPE del viewport (el ancla del restore) — P1: un restore reporta exactamente la página restaurada para cualquier alto de página (2×, 1×, ½, ¼ y tiras mixtas), cerrando las dos derivas que la regla anterior (fin visible) dejaba abiertas; P2: única excepción — si el final del capítulo ya entra en pantalla al abrir, converge a la última página en un paso y se mantiene. Ciclo red-green por comportamiento: rojo `d75b6e4` (run 45695265725, 3/205) → verde `e3ade9c` (run 45696649989, 205 tests). Validado en dispositivo por el usuario (Ronda 2, 26/11): cerrada.
- **Fallo A — zoom en EXPERIMENTAL (continuo):** cerrado como preexistente — feature ausente, no regresión: el visor experimental CONTINUO nunca tuvo zoom (declarado fase futura en su KDoc); el PAGINADO sí zoomea (capa T4). El zoom continuo queda listado como fase futura. Validado en Ronda 2 (26/11): zoom del paginado 6/6 en dispositivo del usuario.

### Other
- CI de la serie T6 en la rama: verde `c2de25f` (run 45647679860, 197 tests), R1 verde `083edad` (run 45672474212, 202 tests), verde final `e3ade9c` (run 45696649989, 205 tests), build probada por el usuario `ce3db2d` (run 45698019408, firma ESTABLE). F4, Fallo C y Fallo D siguen abiertos en `docs/PROBLEMAS.md` (fuera de alcance de T6).

## [Mihon Fix — bloque reparador: coherencia documental y tests B1–B4] - 2026-11-26

> Dos merges a `main` con instrucción explícita del usuario, ramas intactas. PR #8 (`b5a1323`) y PR #9 (`00f465d`); CI de `main` en `00f465d` doble verde: «Build & Test» [45726397373](https://github.com/kayb28/mihon/actions/runs/45726397373) y «Build APK» [45726397560](https://github.com/kayb28/mihon/actions/runs/45726397560).

### Other
- **PR #8 (`b5a1323`) — coherencia post-auditoría del bloque reparador (F1/F2/F3):** AGENTS.md actualizado a la realidad verificada del 26/11 (PR #1 mergeado el 17/11 con el fix `2222d6ca`; CI real de ambos workflows; tabla de ramas; advertencias de reconciliación retiradas — `4f4b79c46` es ancestro de `main`); hueco del índice de builds 18–25/11 de `docs/REGISTRO.md` reconstruido desde git + API de Actions con nota de reconstrucción; NOTE de `TitleMatcherTest.kt` corregido. Un único commit `509c1c6`, run [45710521222](https://github.com/kayb28/mihon/actions/runs/45710521222) verde. Solo docs y comentarios.
- **PR #9 (`00f465d`) — tests B1–B4 del reparador de enlaces (F5):** 35 tests nuevos (240 en total): caracterización del almacén `UpdateErrorStore` y de la clasificación de enlace roto (B1+B2, `f4f30bc`/`9b8be0d`, run [45715318646](https://github.com/kayb28/mihon/actions/runs/45715318646)); árbol de decisión del resolvedor extraído verbatim a `RepairOutcomePolicy` (B4, `fb47012`, run [45717118756](https://github.com/kayb28/mihon/actions/runs/45717118756)) y decisiones de la pasada en calma a `CalmPassPolicy` (B3, `8898fd5`/`03fe724`, run [45721723015](https://github.com/kayb28/mihon/actions/runs/45721723015)). Sin cambio de comportamiento: los 4 comportamientos ya existían (caracterización); el desfase «racha pegajosa» (B1) se reportó y el usuario decidió MANTENERLO el 2026-11-26 (fila cerrada en `docs/PROBLEMAS.md`). Pendiente de validación en dispositivo (F4).

## [Mihon Fix — corrección de guards de migración M1–M4] - 2026-11-25

> Rama `fix/migration-guard-fixes`, merge a `main`. Cada tarea cerró con ciclo red-green por comportamiento en la CI real (rojo: solo tests fallando contra el código viejo; verde: implementación). Hallazgos medios/bajos de la auditoría quedan abiertos.

### Fixed
- **M1 (`b9ea139`) — remake con título exacto sin metadatos ya no se auto-preselecciona:** un candidato con el mismo título cuya fuente no entrega metadatos va a revisión manual en vez de auto-migrarse en el lote (hallazgo Alto 1 de la auditoría).
- **M2 (`e734e1c`) — semántica estricta de autor:** la contención por apellido ya no casa («Park» vs «Park Joo» cerrado); la igualdad de nombre completo de-spaced conserva «Kim Jae-Hwan» = «Kim Jae Hwan» (hallazgo Alto 2).
- **M3 (`e106b71`) — veto por autor en el camino de alto impacto:** si ambos lados tienen autor y no coinciden tras M2, la obra no se identifica para auto-aceptar ni pre-selección de lote, ni con título exacto; en revisión manual el autor sigue siendo señal, no veto, y la candidata se ofrece marcada (G3).
- **M4 (`8cbe04c`) — autores romanizados:** «김도» y «Kim Do» ahora casan (romanización antes de comparar, igual que los títulos); «Kim Doe» sigue sin casar por diseño (G4 / A-M1).

### Antes / después (decisión del sistema)

| Caso | Antes | Después |
|---|---|---|
| Remake con el mismo título exacto, candidata sin metadatos | Auto-migrado en el lote, sin avisar | En lista para revisión manual — no se pre-selecciona (M1) |
| Remake con el mismo título exacto, autores en conflicto | Identificado vía estado+géneros | Veto: no se identifica en auto-aceptar ni lote; en manual se ofrece marcado (M3) |
| Autor compartido real (mismo autor ambas fuentes) | Aceptado | Aceptado — intacto (regresión M1/M2) |
| Autor coreano «김도» vs latino «Kim Do» | Nunca casaban (falso negativo) | Casan tras romanizar ambos lados (M4) |
| «김도» vs «Kim Doe» (variante ortográfica) | No casaba | Sigue sin casar — fuera de alcance por diseño (M4) |
| Exacta cross-source con autor verificado | Auto-aceptada | Auto-aceptada — intacta (M1) |
| Nombres con guion «Kim Jae-Hwan» vs «Kim Jae Hwan» | Casaba | Casa — igualdad de-spaced intacta (M2) |
| Apellido corto «Park» vs «Park Joo» | Casaba por contención | No casa — secuencia completa exigida (M2) |

## [Mihon Fix 0.21.3 — versión final consolidada, versionCode 40] - 2026-11-17

> **Publicado como GitHub Release `v0.21.3-fork.1` (2026-11-19)** — APK arm64 adjunto con firma estable verificada: github.com/kayb28/mihon/releases/tag/v0.21.3-fork.1

> **Consolidación de las 7 ramas de trabajo en una sola línea `main`.** Encargo del usuario: revisar las builds en orden desde la primera, actualizar el registro y crear la versión final consolidada. versionCode 39 → **40** (se instala encima de la `3ea8819`: misma firma estable, mismo `app.mihonfix`). Todo el trabajo verificado del fork vive ahora en `main`; el detalle de la reconstrucción completa (171 runs de CI, índice cronológico por día) está en `docs/REGISTRO.md`.

### Added
- **Selector único de visor** STOCK/HQ/EXPERIMENTAL (antes dos flags independientes): una sola preferencia en Ajustes → Avanzado, con migración automática desde las claves antiguas; swipe para pasar página en el experimental solo con zoom=1; destroy de texturas no bloqueante en coroutine (PR #7 / viewer-modes).
- **Guards de migración (fases 1–3, validados 12/12 en dispositivo, 0 falsos positivos)**: validación de metadatos 2-de-4 (autor/estado/descripción/géneros, veredicto visible «Coincide: Autor, Estado»), criterio de capítulos (ratio ≥ 0.5; retrasos grandes marcados o rechazados como destino), veto por autor, romanizador hangul/kana para títulos y autores, identidad vs viabilidad con una sola petición por candidato, anclas distintivas y viabilidad dura (PR #6/#7).
- **Validación de metadatos en búsqueda de migración** (`MetadataMatcher`, 21 tests JVM): el título solo ya no decide — portadas de otra obra con título idéntico quedan fuera (PR #4).
- **Fallback WebView endurecido** (PR #1): puente en mundo de página, POST binario, protocolo de sesión con clave única anti-inyección, tope de respuesta en Kotlin (AtomicLong) y secuencia estricta de mensajes; fix de compilación `UNSAFE_CALL` (2222d6ca0).
- **Guía `AGENTS.md`** para agentes del repo + regla crítica de actualización sin desinstalar (firma estable, applicationId fijo, versionCode nunca baja) y verificador `scripts/verify_apk_signature.py` (PR #2/#5).

### Fixed
- Compilación del PR #1: `FetchSession.body()` (nullable) tratado como fallo controlado en el interceptor — respuesta original + cooldown en vez de crash (2222d6ca0, run rojo desde el 15/11).

### Other
- **Índice cronológico completo de builds** en `docs/REGISTRO.md`: las 171 runs de la CI «Build APK» desde la primera (29/10) — 123 exitosas, 24 fallidas, 23 canceladas, 15 días de desarrollo.
- Fase 6 en `docs/HISTORIA.md`; banner del README actualizado a la versión consolidada; ramas fusionadas archivadas como `archive/consolidacion-v4`.

## [Mihon Fix 0.21.3 — fork kayb28, build `3ea8819`] - 2026-11-15

> versionCode 39 (sin cambios) · commit de código: `3ea881954`. Se instala encima de la build `519c7b43` sin desinstalar (misma firma estable). CI: Build APK 43669204603.

### Fixed
- Migración masiva — **los fallos ya no se disfrazan de éxitos**: tras una corrida con fallos, solo las entradas que realmente migraron desaparecen de la lista; las que fallaron quedan como error con reintento (antes se borraban igual que las migradas y el diálogo de fallos hablaba de «X de N entradas» contando también las que nunca se intentaron). La migración de una sola entrada hace lo mismo: fila conservada en error + aviso, en lugar de desaparecer como si hubiera migrado (3ea881954).
- Migración masiva — **la calidad del match manda sobre la novedad del capítulo**: con «priorizar por capítulos» un match exacto o de mayor similitud ya no pierde contra un candidato difuso que solo tiene un capítulo más reciente (secuelas y spin-offs suelen tenerlo); en modo secuencial, un match exacto en una fuente posterior gana al primer difuso de una fuente anterior (3ea881954).
- Migración masiva — **coincidencias exactas entre fuentes distintas**: un título idéntico (normalizado) en otra fuente ahora llega como coincidencia exacta preseleccionada; antes la pasada exacta solo corría en la propia fuente del manga, empujando al usuario al checkbox de no exactas incluso para coincidencias perfectas (3ea881954).
- Migración masiva — **conteos sincronizados y corrida a prueba de doble toque**: las filas que vuelven a estar buscándose (reintento o elección manual) invalidan el estado de «búsqueda completa» para que el diálogo de confirmación no cuente algo distinto de lo que migrará; un doble toque en Confirmar ya no lanza dos corridas solapadas; la barra de progreso llega al 100 % (3ea881954).
- Migración masiva — **higiene de corrutinas**: los scopes por ítem son hijos del ciclo de vida del ViewModel, la eliminación de filas usa el estado atómico (sin carreras entre ocultar/saltar), y las cancelaciones ya no se tragan en la selección manual (3ea881954).
- Migración masiva — **nota del opt-in más honesta**: el aviso del checkbox de no exactas ahora dice que incluye resultados únicos sin verificar (antes solo hablaba de «similitud del título», falso para el caso único-resultado, cuyo 100 % significa «único resultado», no «mismo título») (3ea881954).

## [Mihon Fix 0.21.3 — fork kayb28, build `519c7b43`] - 2026-11-12

> versionCode 39 (sin cambios) · commit de código: `519c7b433`. Se instala encima de la build `f6eb34c8` sin desinstalar (misma firma estable). CI verde: Build APK 43158371764 (main) y 43158371836 (feature) + Build & Test 43158371652.

### Added
- Migración masiva — **opt-in de coincidencias no exactas**: el botón Migrar/Copiar en masa solo procesaba candidatos preseleccionados (título exacto o elección manual); todo lo aproximado (similitud por debajo de 100 %) y los de resultado único había que migrarlos uno por uno, aunque el usuario los hubiera revisado y confirmado por su cuenta. El diálogo de confirmación ahora muestra un checkbox «Migrar también las coincidencias no exactas (N)» — con nota recordatoria de revisar portadas y capítulos en la lista antes de continuar — que suma esos candidatos a la corrida masiva; el contador del título y el texto de «se omitirán» se recalculan al marcarlo, y la limpieza posterior de una corrida con fallos usa el mismo criterio para dejar de repetir lo ya migrado. Sin el opt-in el comportamiento es idéntico al anterior; el motor de búsqueda y el umbral de similitud no cambian (519c7b433).

## [Mihon Fix 0.21.3 — fork kayb28, build `f6eb34c8`] - 2026-11-12

> versionCode 39 (sin cambios) · commit de código: `3ba9da5cc` (+ fix de formato `f6eb34c89`, sin comportamiento; la punta añade docs). Se instala encima de la build `d650a1ad3` sin desinstalar (misma firma estable). CI verde: Build APK 43145620761 y Build & Test 43145623729.

### Fixed
- Actualización de biblioteca — **no más errores de ráfaga en la pasada masiva**: el problema reportado de que la actualización masiva marcaba cientos de errores (502/522/526 en ráfaga, 429, timeouts) que en la actualización individual se resolvían sin problemas. Ahora la pasada principal reintenta los fallos transitorios (3 intentos, espera de 8 s si es límite de peticiones) con un ritmo suave entre títulos en colas grandes, corta la cola si detecta el origen caído (3 fallos 5xx seguidos) y hace una **segunda pasada en calma** con ritmo de actualización individual (secuencial por fuente, pausa entre títulos, 2 intentos, presupuesto por fuente). Solo lo que falla en **ambas** pasadas acaba en el log de errores; lo recuperado no genera ni notificación de errores (0cfd8b194, d650a1ad3, b0c6c351f).
- Actualización de biblioteca — **enlaces rotos solo si se confirman**: un 404/410 ya no marca el título como enlace roto al primer fallo; entra como error temporal y solo pasa a «enlace roto» tras 3 fallos 404/410 consecutivos (se conserva la racha entre corridas). El reparador deja de llenarse de falsos rotos (d650a1ad3, 8a9d518c4).
- Reparador de enlaces — **sincronizado en vivo con el almacén de errores**: los títulos que sanan (actualización con éxito, masiva o manual) desaparecen del reparador por sí solos, sin esperar a reabrir la pantalla; migrar desde el propio reparador limpia el error del título (d650a1ad3).
- Reparador y errores — **los títulos ya migrados dejan de aparecer**: migrar por fuera del reparador (búsqueda global, lista de migración) no limpiaba el error del manga viejo, así que el título seguía listado hasta la siguiente pasada completa de biblioteca. Ahora la migración limpia el error del manga reemplazado y tanto el reparador como la pantalla de errores solo listan títulos que siguen en la biblioteca (3ba9da5cc).
- Reparador — **errores de búsqueda/migración visibles**: los fallos de búsqueda o migración ya no se tragan en silencio; el ítem queda en revisión con el detalle del fallo, y la cancelación de la app no deja filas de error espurias ni borra errores ajenos (888a63116, 13d6ba998).

### Other
- Ramas reconciliadas: `main` pasó por fast-forward a la punta de la línea WebGPU (`d324ddbf6`); la advertencia de no instalar builds de `main` queda sin efecto — ambas ramas son idénticas. La CI lleva acciones pineadas por digests, triggers acotados y secretos por paso (eae7fe6a2, 5d95ba550).

## [Mihon Fix 0.21.3 — fork kayb28, build `85ffc0d0`] - 2026-11-11

> versionCode 39 (sin cambios) · commit de código: `85ffc0d0a` (fallback de motor web). Se instala encima de la build `e3ef56c` sin desinstalar (misma firma estable).

### Added
- Red — **motor web de respaldo (niveles 1+2)**: cuando una petición de una fuente termina en 403/503 — incluido el caso Cloudflare donde el reto se resolvió pero la clearance se rechaza otra vez porque la huella TLS de OkHttp no es la de un navegador — el `WebViewFetchFallbackInterceptor` reintenta **esa misma petición** con el motor Chromium del WebView: carga la URL en un WebView invisible con el User-Agent original (el reto JS se auto-resuelve si procede), re-emite la petición con `fetch()` desde dentro del navegador y devuelve la respuesta troceada por el puente de mensajes, reconstruida como respuesta OkHttp normal para la extensión. Si un host necesita el respaldo varias veces en 10 minutos, su WebView queda caliente en un pequeño pool (TTL 2 min) y las siguientes peticiones saltan la carga de página. Los fallos no rompen nada: se devuelve la respuesta original y el host entra en cooldown de 10 min. Interruptor en **Ajustes → Avanzado → Red → «Motor web de respaldo»** (activado por defecto). No arregla extensiones con el HTML/API cambiado: eso sigue necesitando actualización de la extensión (85ffc0d0a).

## [Mihon Fix 0.21.3 — fork kayb28, build `e3ef56c`] - 2026-11-11

> versionCode 39 (sin cambios) · commit de código: `e3ef56c95` (resolvedor secundario del reparador). Se instala encima de la build `a9bbaa7` sin desinstalar (misma firma estable).

### Added
- Reparador de enlaces — **resolvedor secundario**: cuando la fuente del título ya no da rastro de él (búsquedas exacta y difusa vacías, fuente caída o extensión desinstalada), el reparador busca el título **exacto** en las demás fuentes instaladas — con las mismas reglas que la búsqueda global: idiomas habilitados, fuentes no ocultas y fijadas primero. El hallazgo se muestra como «Coincidencia exacta en <fuente>» (+N fuentes más si hubo otros) y se confirma **una por una** con su botón «Reparar»; nunca entra en «Reparar todos», porque migrar a otra fuente cambia la disponibilidad de capítulos (e3ef56c95).

## [Mihon Fix 0.21.3 — fork kayb28, build `a9bbaa7`] - 2026-11-11

> versionCode 39 (sin cambios) · commit de código: `a9bbaa7ad` (errores de actualización). Se instala encima de la build `92a71bd` sin desinstalar (misma firma estable).

### Fixed
- Actualización de biblioteca: la lista de errores se **acumulaba entre corridas** — el filtro «títulos con problemas de actualización» y el reparador de enlaces arrastraban errores viejos de títulos que ya actualizan bien (100 fallos + luego 50 fallos mostraba ~150). Ahora la lista refleja exactamente la última actualización: en pasadas completas se reemplaza entera; en pasadas por categoría o fuente solo se sustituye lo procesado. Los títulos que se recuperan desaparecen de la lista y del reparador (a9bbaa7ad).

## [Mihon Fix 0.21.3 — fork kayb28, build `92a71bd`] - 2026-11-06

> versionCode 39 (sin cambios) · commit de código: `92a71bd0e` (Gap del modo tira vertical). Se instala encima de la build `a523759` sin desinstalar (misma firma estable). **Tras instalar: ajustes del lector → «Separación entre páginas» → 0** (el valor ya guardado en el teléfono no lo cambia el nuevo default).

### Fixed
- Visor HQ — modo tira vertical: las «barras negras» entre página y página eran el ajuste **Gap** (separación) del propio modo, con un default de fábrica del 10 % de la altura de la pantalla y un slider que no permitía bajar de 1 %. Ahora las páginas van pegadas por defecto (como en el modo continuo), el slider llega a 0 y el ajuste se llama «Separación entre páginas» en español (92a71bd0e). Este era el origen de todas las barras negras reportadas en el HQ — no era un problema de render.

## [Mihon Fix 0.21.3 — fork kayb28, build `a523759`] - 2026-11-06

> versionCode 39 (sin cambios) · commits de código: `36b990462` (bump del visor HQ) y `a5237598b` (reanudación en el continuo experimental); el resto es documentación. Se instala encima de la build `ef0ece3` sin desinstalar (misma firma estable).

### Changed
- Visor HQ (alta calidad): librería de render `ca.mpreg:webgpuviewer` **54 → 58** (36b990462). Upstream trae pacing de tiles temporizado contra la tasa de refresco del panel, reúso de pipelines y de tiles, samplers para el reescalado, rework del cutout (barras negras al inicio), recorte para cualquier imagen/página, fix de última fila en bitmaps de tamaño impar y varios fixes de gestos (tap cancelado, fling tras pinch, zoom rápido). Empaquetado: `androidx.webgpu` vuelve a dependencia real de la app porque la librería dejó de incrustarlo (alpha06, la misma versión con la que la 58 fue compilada).

### Fixed
- Visor experimental continuo (webtoon): reabrir un capítulo a mitad de lectura caía en la **primera página** en vez de la guardada — el salto de restauración se calculaba contra un layout construido antes de que la superficie reportara su tamaño real, y el seguimiento podía llegar a guardar la página 1 sobre el progreso real. Ahora la restauración queda pegada a la página objetivo hasta que aterriza en el centro del viewport, y cualquier gesto del usuario la cancela (a5237598b).

## [Mihon Fix 0.21.3 — fork kayb28, build `ef0ece3`] - 2026-11-06

> versionCode 39 (sin cambios) · commits de código: `5485a46` (intervalo de 6 h) y `ef0ece3` (firma estable); el resto es documentación. **Esta build exige una última desinstalación** (ver abajo); todas las siguientes se instalan encima.

### Added
- Biblioteca: intervalo de actualización automática de **6 horas** (antes el mínimo era 12) en Ajustes → Biblioteca → Actualización global → Actualizaciones automáticas (5485a46).

### Fixed
- Instalación de builds: la CI ahora firma TODOS los APK (app y extensiones) con un keystore estable guardado en los secrets del repo. Antes cada runner generaba su keystore debug aleatorio → cada APK salía con firma distinta → Android obligaba a desinstalar la app/extensiones antes de instalar la build nueva. Migración: desinstalar la app y las extensiones una última vez, instalar esta build, y a partir de ahí cada build nueva se instala como actualización normal (ef0ece3).

### Other
- Extensiones MHScans 1.6.73 y Emperor Scan 1.6.78 re-firmadas con la clave estable (bump de versionCode para que Mihon las ofrezca como actualización).

## [Mihon Fix 0.21.3 — fork kayb28, build `0800479`] - 2026-11-04

> versionCode 39 (sin cambios) · los commits de código de esta entrada son `e370cb0`, `0800479` y `9758ddc`; el resto del ciclo es documentación (CHANGELOG/TRASPASO). La build instalable se identifica por el hash que muestra «Acerca de».

### Fixed
- Migración: una coincidencia auto-aceptada porque la fuente devolvió un único resultado ya no se muestra como «100 %» (nunca se comparó el título); ahora muestra «ÚNICO RESULTADO» en ámbar para que se verifique la portada antes de migrar (e370cb0). Detectado en la prueba real del 2026-11-03: «Las conspiraciones del mercenario» apareció en Kagane como «Return of the Heavenly Monarch» con un 100 % engañoso.
- Migración masiva: si una entrada falla al migrar, al final se muestra un diálogo con el resumen («X de Y entradas no se pudieron migrar») y la lista queda con las falladas listas para reintentar con «Migrar»; antes la pantalla simplemente se cerraba como si todo hubiera salido bien (0800479, textos corregidos en 9758ddc).

### Other
- Prueba del usuario (2026-11-03/04, build `41a3c74` instalada desde el chat): cambio de capítulo al deslizar y marcaje de capítulo leído confirmados como resueltos en el teléfono; la búsqueda de migración encontró candidato para 12/12 mangas (prueba abortada a propósito antes de confirmar, para medir solo la búsqueda).

## [Mihon Fix 0.21.3 — fork kayb28, build `aa86a43`] - 2026-11-03

> Rama `feature/webgpu-clean` · applicationId `app.mihonfix` (nombre visible: "Mihon Fix") · versionCode 39 · CI run 41488023525 (verde).
> Primera entrada del fork en este changelog: resume todo lo acumulado hasta esta build. Las secciones de abajo ([Unreleased]) corresponden a Mihon original, no al fork.

### Added
- Lector con render GPU/WebGPU: familia ca.mpreg (`WebGpuViewer` pagado y `WebGpuViewerContinuous` para tiras/webtoon, sobre `ca.mpreg:webgpuviewer` v54), activada con «Use high quality renderer» (Ajustes → Avanzados); y familia experimental androidx.webgpu con fallback automático al lector clásico cuando no puede dibujar.
- Extensiones embebidas en el repo y compiladas por CI: MHScans (reconstruida desde su sitio, con filtros Type/Status) y Emperor Scan (v1.6.76, source id preservado para no perder entradas de biblioteca).
- Reparador de enlaces de migración: pantalla de errores de actualización, emparejamiento híbrido (exacto + difuso con umbral ajustable) y botón de confianza masiva para fuentes pendientes.
- Gestión de fuentes: clasificación y salud de fuentes, filtro de contenido y agrupación de la biblioteca por fuente.
- Workflow de CI `build_apk.yml`: en cada push publica artefactos con el APK de la app (release y sin ofuscar) y el de las dos extensiones.

### Changed
- applicationId `app.mihon` → `app.mihonfix` (se instala como app independiente junto a Mihon original); telemetría/Firebase desactivados y actualizador de la app desactivado.
- Sondas de diagnóstico del lector (Toasts ①②③④) activas temporalmente para validar el menú central; se retirarán en cuanto se confirme su funcionamiento.

### Fixed
- Taps del lector WebGPU: eje X reescalado de buffer a pantalla (f842080) y zonas de tap normalizadas al viewport real, con el scroll de la tira (`documentY`) reservado solo al render (bd84e7e + aa86a43) — pendiente de validar en dispositivo.
- Crash `NoClassDefFoundError` al abrir extensiones y crash de `MonotonicFrameClock` en el lector WebGPU.
- Crash de Constraints de Compose con tiras muy largas (altura 268919 px) abordado: la tira vive dentro del renderer y ya no se mide como Column de Compose.
- `createTexture` fallaba con páginas webtoon muy altas → `maxTextureDimension2D=16384`.
- Parser de Emperor Scan (nombres de campos del DTO).

### Other
- Sin cambios de esquema de base de datos: actualizar no afecta a biblioteca, historial ni copias de seguridad.
- versionCode se mantiene fijo en 39; las builds se identifican por el hash de commit que muestra "Acerca de".

## [Unreleased]
### Added
- Add experimental high quality reader renderer (Settings → Advanced → Use high quality renderer) with better image scaling, page transition animations, dual page view and display cutout handling ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3388](https://github.com/mihonapp/mihon/pull/3388))
  - Match background and transition page colors to the old reader ([@AntsyLich](https://github.com/AntsyLich)) ([#3765](https://github.com/mihonapp/mihon/pull/3765))
  - Support the Fit width, Fit height and Original size scale types and the zoom start position ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3801](https://github.com/mihonapp/mihon/pull/3801))
  - Fix preloading and navigation across chapters, and right-to-left navigation ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3823](https://github.com/mihonapp/mihon/pull/3823))
  - Add a "None" page transition and fix the background color of animated images ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3843](https://github.com/mihonapp/mihon/pull/3843))
  - Improve transition and error pages, dual page animations and border cropping ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3852](https://github.com/mihonapp/mihon/pull/3852))
  - Fix navigation directions and long strip bounds, and fade in loaded pages ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3870](https://github.com/mihonapp/mihon/pull/3870))
  - Add a "Page flip" transition, a long strip minimum width setting and separate dual page settings, and show wide pages on their own in dual page view ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3886](https://github.com/mihonapp/mihon/pull/3886))
  - Fix freezes and running out of memory when jumping between pages with the slider ([@Danidukiyu](https://github.com/Danidukiyu)) ([#3872](https://github.com/mihonapp/mihon/pull/3872))
  - Add HDR, ICC color profile and EXIF orientation support ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3933](https://github.com/mihonapp/mihon/pull/3933))
  - Add a page gap setting for long strip with gaps and a "Disable zoom out" setting for long strip modes ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3933](https://github.com/mihonapp/mihon/pull/3933))
  - Fix a crash on Android 15 and long strip progress and background color ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3949](https://github.com/mihonapp/mihon/pull/3949))
  - Keep the reader menu open while moving through pages with the slider ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3956](https://github.com/mihonapp/mihon/pull/3956))
  - Show pages progressively while they download ([@wwww-wwww](https://github.com/wwww-wwww)) ([#4023](https://github.com/mihonapp/mihon/pull/4023))
  - Lower memory use for animated images and support cropping borders in long strip ([@wwww-wwww](https://github.com/wwww-wwww)) ([#4029](https://github.com/mihonapp/mihon/pull/4029))
  - Pair more wide pages in dual page view by comparing them with neighbouring pages ([@wwww-wwww](https://github.com/wwww-wwww)) ([#4051](https://github.com/mihonapp/mihon/pull/4051))

### Changed
- Use a new decoder for images Android can't decode itself, like AVIF, JPEG XL and HEIF, and support JPEG 2000 images ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3786](https://github.com/mihonapp/mihon/pull/3786))
- Keep online chapters cached for a day instead of up to a size limit ([@AntsyLich](https://github.com/AntsyLich))
- Apply the reader's grayscale and inverted colors to pages only, not to transition, loading and error pages ([@AntsyLich](https://github.com/AntsyLich))

### Removed
- Remove "Custom hardware bitmap threshold" and "Custom display profile" advanced settings ([@wwww-wwww](https://github.com/wwww-wwww)) ([#3786](https://github.com/mihonapp/mihon/pull/3786))

### Fixed
- Fix extension settings showing duplicate entries after the app is restored from the background ([@AntsyLich](https://github.com/AntsyLich))

## [v0.21.3] - 2026-10-26
### Added
- Add a Time Format setting to customize how times are displayed ([@MajorTanya](https://github.com/MajorTanya)) ([#4118](https://github.com/mihonapp/mihon/pull/4118))

### Changed
- Update the sources with the most entries first during library updates ([@AntsyLich](https://github.com/AntsyLich)) ([`b8070cd`](https://github.com/mihonapp/mihon/commit/b8070cd))

### Improved
- Create and restore backups faster and with less memory ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken), [@AntsyLich](https://github.com/AntsyLich)) ([`771ba33`](https://github.com/mihonapp/mihon/commit/771ba33))
  - Read backups faster before restoring, and decode each entry only once while restoring ([@AntsyLich](https://github.com/AntsyLich)) ([`3ed83a8`](https://github.com/mihonapp/mihon/commit/3ed83a8))

### Removed
- Remove the "Split tall images" download setting ([@AntsyLich](https://github.com/AntsyLich)) ([`8b9faa3`](https://github.com/mihonapp/mihon/commit/8b9faa3))

### Fixed
- Fixed WebView crashing for sources that set an Origin header ([@AntsyLich](https://github.com/AntsyLich)) ([`5f63c98`](https://github.com/mihonapp/mihon/commit/5f63c98))
- Fixed WebView sending source headers to other sites ([@AntsyLich](https://github.com/AntsyLich)) ([`a01867d`](https://github.com/mihonapp/mihon/commit/a01867d))
- Fixed downloads not showing for entries of a source sharing its name with another source ([@AntsyLich](https://github.com/AntsyLich)) ([`deeb9b2`](https://github.com/mihonapp/mihon/commit/deeb9b2))
- Fixed covers reloading when removing an entry from the library ([@AntsyLich](https://github.com/AntsyLich)) ([`a424282`](https://github.com/mihonapp/mihon/commit/a424282))
- Fixed the More tab icon pausing and then bouncing back when leaving the tab ([@AntsyLich](https://github.com/AntsyLich)) ([`2ca6961`](https://github.com/mihonapp/mihon/commit/2ca6961))
- Fixed Shizuku extension installer being unavailable with Sui ([@AntsyLich](https://github.com/AntsyLich)) ([`bd2ada2`](https://github.com/mihonapp/mihon/commit/bd2ada2))

## [v0.21.2] - 2026-10-13
### Fixed
- Fix long floating point numbers showing up in Comick progress ([@MajorTanya](https://github.com/MajorTanya)) ([#4090](https://github.com/mihonapp/mihon/pull/4090))
- Fixed updating from v0.20.x failing when the database had duplicate history or tracking entries, or damaged indexes ([@AntsyLich](https://github.com/AntsyLich)) ([`ea2b73a`](https://github.com/mihonapp/mihon/commit/ea2b73a))
- Fixed a crash when a back gesture was still in progress as the reader or a dialog closed ([@AntsyLich](https://github.com/AntsyLich)) ([`43de88c`](https://github.com/mihonapp/mihon/commit/43de88c))
- Fixed Kitsu login and other requests that send data failing with "Failed to bypass Cloudflare" ([@AntsyLich](https://github.com/AntsyLich)) ([`7ae858e`](https://github.com/mihonapp/mihon/commit/7ae858e))
- Fixed tracker start date being off by a day when adding tracking to an entry with read history in some timezones ([@hazptr](https://github.com/hazptr)) ([#4049](https://github.com/mihonapp/mihon/pull/4049))
- Fixed the paged reader crashing when moving to another chapter after a wide page of a neighbouring chapter was split ([@AntsyLich](https://github.com/AntsyLich)) ([`3156b4a`](https://github.com/mihonapp/mihon/commit/3156b4a))
- Fixed a crash when opening the filters of a source with an invalid filter ([@AntsyLich](https://github.com/AntsyLich)) ([`c9e1b6e`](https://github.com/mihonapp/mihon/commit/c9e1b6e))
- Fixed a crash when installing an extension on a device where the system installer can't ask for confirmation ([@AntsyLich](https://github.com/AntsyLich)) ([`2df48e1`](https://github.com/mihonapp/mihon/commit/2df48e1))
- Fixed a crash when tapping in the long strip reader as it closed ([@AntsyLich](https://github.com/AntsyLich)) ([`c371d63`](https://github.com/mihonapp/mihon/commit/c371d63))
- Fixed chapters downloaded before v0.21.0 showing as not downloaded when their name started with a space or dot, was long, or had a non-ASCII scanlator ([@AntsyLich](https://github.com/AntsyLich)) ([`f0f1e4d`](https://github.com/mihonapp/mihon/commit/f0f1e4d))
- Fixed slowdowns and running out of memory when many requests to a site hit a Cloudflare challenge at once ([@tigeryu8900](https://github.com/tigeryu8900), [@AntsyLich](https://github.com/AntsyLich)) ([`5a5ff22`](https://github.com/mihonapp/mihon/commit/5a5ff22))

## [v0.21.1] - 2026-10-12
### Fixed
- Fixed refreshing chapters failing with the app language set to Arabic or another language with its own digits ([@AntsyLich](https://github.com/AntsyLich)) ([`8457fb9`](https://github.com/mihonapp/mihon/commit/8457fb9))
- Fixed a crash on launch on some Samsung devices running Android 9 to 11 ([@AntsyLich](https://github.com/AntsyLich)) ([`abb126a`](https://github.com/mihonapp/mihon/commit/abb126a))
- Fixed the start and resume button going under the taskbar on tablets ([@AntsyLich](https://github.com/AntsyLich)) ([`c279291`](https://github.com/mihonapp/mihon/commit/c279291))
- Fixed a crash when updating an extension while others were installing ([@AntsyLich](https://github.com/AntsyLich)) ([`07b9fb6`](https://github.com/mihonapp/mihon/commit/07b9fb6))
- Fixed library entries without a date added getting their last update time as date added when updating from v0.20.x ([@AntsyLich](https://github.com/AntsyLich)) ([`6dffca1`](https://github.com/mihonapp/mihon/commit/6dffca1))
- Fixed the app closing when WebView's page process crashed ([@AntsyLich](https://github.com/AntsyLich)) ([`649fc83`](https://github.com/mihonapp/mihon/commit/649fc83))
- Fixed installing or updating an extension sometimes cancelling the install of another one ([@AntsyLich](https://github.com/AntsyLich)) ([`ae749bb`](https://github.com/mihonapp/mihon/commit/ae749bb))
- Fixed updating from v0.20.x taking up to hours on libraries with many duplicate entries ([@AntsyLich](https://github.com/AntsyLich)) ([`a999e49`](https://github.com/mihonapp/mihon/commit/a999e49))
- Fixed the app staying on the updating screen for good when updating its data failed, it now shows what went wrong, and updating failing on leftover data of deleted entries ([@AntsyLich](https://github.com/AntsyLich)) ([`9dbb714`](https://github.com/mihonapp/mihon/commit/9dbb714))
- Fixed library updates ignoring the smart update restrictions for entries whose details were never fetched ([@AntsyLich](https://github.com/AntsyLich)) ([`010ac71`](https://github.com/mihonapp/mihon/commit/010ac71))
- Fixed resuming a chapter sometimes opening the next chapter partway through, and saving progress to it, in the right to left reader ([@AntsyLich](https://github.com/AntsyLich)) ([`51b61a3`](https://github.com/mihonapp/mihon/commit/51b61a3))

## [v0.21.0] - 2026-10-12
### Added
- Add `id:` prefix search to remaining trackers (AniList, Bangumi, Kitsu, MangaUpdates, Shikimori, and Hikka) ([@MajorTanya](https://github.com/MajorTanya), [@BrutuZ](https://github.com/BrutuZ)) ([#3776](https://github.com/mihonapp/mihon/pull/3776))
  - Allow `id:` to search for slugs on Kitsu ([@MajorTanya](https://github.com/MajorTanya)) ([#3792](https://github.com/mihonapp/mihon/pull/3792))
- Add support for using the user's chosen rating system for Kitsu ([@MajorTanya](https://github.com/MajorTanya)) ([#3818](https://github.com/mihonapp/mihon/pull/3818))
  - Fix a crash after logging in to Kitsu caused by the rating system's letter case ([@Secozzi](https://github.com/Secozzi)) ([#3887](https://github.com/mihonapp/mihon/pull/3887))
- Add option to keep loading installed extensions regardless of the allowed content warnings ([@AntsyLich](https://github.com/AntsyLich)) ([#3952](https://github.com/mihonapp/mihon/pull/3952))
- Read chapter dates from the Year, Month, and Day fields of ComicInfo.xml in local source, and write them when downloading chapters ([@MajorTanya](https://github.com/MajorTanya)) ([#3967](https://github.com/mihonapp/mihon/pull/3967))
  - Fix wrongly padded years and months above 12 in local source dates ([@MajorTanya](https://github.com/MajorTanya)) ([#3970](https://github.com/mihonapp/mihon/pull/3970))
- Add refresh buttons to trackers in Settings to update displayed usernames & rating systems (where supported) ([@MajorTanya](https://github.com/MajorTanya)) ([#3828](https://github.com/mihonapp/mihon/pull/3828))
- Add option to turn off the hash suffix in downloaded chapter folder names (Settings → Advanced). It stays on for existing installs ([@choppeh](https://github.com/choppeh), [@AntsyLich](https://github.com/AntsyLich)) ([#3966](https://github.com/mihonapp/mihon/pull/3966))
  - Fixed downloads not being found when the scanlator name contains a "/" ([@AntsyLich](https://github.com/AntsyLich)) ([`a5d584e`](https://github.com/mihonapp/mihon/commit/a5d584e))
- Show a screen while the app migrates its data after an update ([@AntsyLich](https://github.com/AntsyLich)) ([`fd4f73c`](https://github.com/mihonapp/mihon/commit/fd4f73c))
  - Keep the screen up for at least a second so it doesn't just flash by ([@AntsyLich](https://github.com/AntsyLich)) ([`b454c1b`](https://github.com/mihonapp/mihon/commit/b454c1b))
- Add option to skip an app update version ([@AntsyLich](https://github.com/AntsyLich)) ([`fc20410`](https://github.com/mihonapp/mihon/commit/fc20410))
- Add support for [Comick](https://comick.dev) tracker ([@MajorTanya](https://github.com/MajorTanya)) ([#4056](https://github.com/mihonapp/mihon/pull/4056))

### Changed
- Download app updates from the update screen instead of a background job, and remove the "App updates" notification channel ([@AntsyLich](https://github.com/AntsyLich)) ([#3707](https://github.com/mihonapp/mihon/pull/3707))
- Switch app icons to Material Symbols ([@AntsyLich](https://github.com/AntsyLich)) ([#3873](https://github.com/mihonapp/mihon/pull/3873))
  - Use the filled icon for the library continue reading button ([@AntsyLich](https://github.com/AntsyLich)) ([`34a33ed`](https://github.com/mihonapp/mihon/commit/34a33ed))
  - Move notification, launcher shortcut, bottom navigation and reading mode icons to Material Symbols, bring back filled icons where the switch dropped them, and show a compact grid icon for the compact display modes ([@AntsyLich](https://github.com/AntsyLich)) ([#4057](https://github.com/mihonapp/mihon/pull/4057))
- Replace the NSFW sources toggle with allowed content warnings (Safe, Mixed, 18+) for extensions ([@AntsyLich](https://github.com/AntsyLich)) ([#3951](https://github.com/mihonapp/mihon/pull/3951))
- Restoring a backup over an existing library now keeps existing entry details, the furthest read progress and the earliest date added ([@AntsyLich](https://github.com/AntsyLich)) ([`c67a33f`](https://github.com/mihonapp/mihon/commit/c67a33f))
- Install and update extensions only from a repo whose signing key matches the extension, and reject downloaded extensions not signed with their repo's key ([@AntsyLich](https://github.com/AntsyLich)) ([`0938411`](https://github.com/mihonapp/mihon/commit/0938411))
  - Keep the repo shown for an installed extension current when repos are renamed or removed ([@AntsyLich](https://github.com/AntsyLich)) ([`09edf7d`](https://github.com/mihonapp/mihon/commit/09edf7d))
- Show the repo name in extension details, opening the repo's website, instead of the "Open source repo" button ([@AntsyLich](https://github.com/AntsyLich)) ([#3955](https://github.com/mihonapp/mihon/pull/3955))
- Rework the database schema, merging duplicate entries and chapters left by older versions. The merge can't be undone, so create a backup before updating ([@AntsyLich](https://github.com/AntsyLich)) ([#3805](https://github.com/mihonapp/mihon/pull/3805))
  - Fixed restoring a backup failing on entries that list a category or excluded scanlator twice ([@AntsyLich](https://github.com/AntsyLich)) ([#4022](https://github.com/mihonapp/mihon/pull/4022))
- List MangaBaka first among trackers ([@AntsyLich](https://github.com/AntsyLich)) ([`dd46413`](https://github.com/mihonapp/mihon/commit/dd46413))
- Show a wavy progress ring while a chapter downloads ([@AntsyLich](https://github.com/AntsyLich)) ([`e562a9b`](https://github.com/mihonapp/mihon/commit/e562a9b))
- Show a confirmation dialog when unfavoriting manga from the manga screen ([@WizaHX](https://github.com/WizaHX)) ([#4073](https://github.com/mihonapp/mihon/pull/4073))

### Improved
- Show the updates and upcoming filter icon as active when filtering by category, or by hidden excluded scanlators in updates ([@Secozzi](https://github.com/Secozzi)) ([#3772](https://github.com/mihonapp/mihon/pull/3772))
- Load extensions in the background to speed up app startup ([@AntsyLich](https://github.com/AntsyLich)) ([#3788](https://github.com/mihonapp/mihon/pull/3788))
  - Wait for extensions to load before listing sources, so lists and global search aren't empty right after launch ([@AntsyLich](https://github.com/AntsyLich)) ([#3841](https://github.com/mihonapp/mihon/pull/3841))
- Show scores in MangaUpdates search results (and authors for `id:` prefix searches) ([@MajorTanya](https://github.com/MajorTanya)) ([#3795](https://github.com/mihonapp/mihon/pull/3795))
- Remove whitespace from MAL and MB `id:` prefix search inputs before searching ([@MajorTanya](https://github.com/MajorTanya)) ([#3793](https://github.com/mihonapp/mihon/pull/3793))
- Detect Cloudflare challenges with Cloudflare's `cf-mitigated` header, and fail sooner when a challenge needs user interaction instead of waiting for the timeout ([@tigeryu8900](https://github.com/tigeryu8900)) ([#3842](https://github.com/mihonapp/mihon/pull/3842))
- Show a helpful error message for expired AniList credentials ([@MajorTanya](https://github.com/MajorTanya)) ([#3888](https://github.com/mihonapp/mihon/pull/3888))
- Show installed extensions that couldn't be loaded, with the reason and a copyable stack trace ([@AntsyLich](https://github.com/AntsyLich)) ([#3953](https://github.com/mihonapp/mihon/pull/3953))
- Apply extension trust, repo and content warning changes without restarting the app ([@AntsyLich](https://github.com/AntsyLich)) ([#3954](https://github.com/mihonapp/mihon/pull/3954))
- Use the system document picker when selecting a backup to restore ([@MajorTanya](https://github.com/MajorTanya)) ([#3948](https://github.com/mihonapp/mihon/pull/3948))
- Offer updates for installed extensions that aren't loaded ([@AntsyLich](https://github.com/AntsyLich)) ([`2d86a70`](https://github.com/mihonapp/mihon/commit/2d86a70))
- Show available extension updates on the Browse badge and in the Extensions tab right after launch ([@AntsyLich](https://github.com/AntsyLich)) ([`4f33486`](https://github.com/mihonapp/mihon/commit/4f33486))
- Show which repo an extension comes from in the extensions list, and list an extension once for each repo signing key offering it ([@AntsyLich](https://github.com/AntsyLich)) ([#3955](https://github.com/mihonapp/mihon/pull/3955))
- Speed up loading the library on large libraries ([@AntsyLich](https://github.com/AntsyLich)) ([#3805](https://github.com/mihonapp/mihon/pull/3805))
- Speed up history, updates, the updates widget and browse on large libraries ([@AntsyLich](https://github.com/AntsyLich)) ([#4022](https://github.com/mihonapp/mihon/pull/4022))
- Reduce lag when dragging sliders in settings ([@AntsyLich](https://github.com/AntsyLich)) ([`9409740`](https://github.com/mihonapp/mihon/commit/9409740))
- Speed up refreshing the library when returning to it ([@AntsyLich](https://github.com/AntsyLich)) ([`f027de8`](https://github.com/mihonapp/mihon/commit/f027de8))
- Download a source's chapters faster by starting the next one while the current one finishes ([@AntsyLich](https://github.com/AntsyLich)) ([`730e43f`](https://github.com/mihonapp/mihon/commit/730e43f))
- Load an entry's cover once when several updates show it ([@AntsyLich](https://github.com/AntsyLich)) ([`1f85a5a`](https://github.com/mihonapp/mihon/commit/1f85a5a))
- Speed up the entry details chapter list on entries with many chapters, and the updates list when many chapters are queued for download ([@AntsyLich](https://github.com/AntsyLich)) ([`fb8e640`](https://github.com/mihonapp/mihon/commit/fb8e640))
  - Speed up checking which chapters are downloaded ([@AntsyLich](https://github.com/AntsyLich)) ([`6a32938`](https://github.com/mihonapp/mihon/commit/6a32938))
- Stop the entry details screen from refreshing its chapter list in the background while reading ([@AntsyLich](https://github.com/AntsyLich)) ([`7ff9776`](https://github.com/mihonapp/mihon/commit/7ff9776))
- Speed up opening the library on large libraries by loading tracker entries only for tracker filters and sorting ([@AntsyLich](https://github.com/AntsyLich)) ([`940272f`](https://github.com/mihonapp/mihon/commit/940272f))
- Speed up the library query on large libraries ([@AntsyLich](https://github.com/AntsyLich)) ([`5df78e3`](https://github.com/mihonapp/mihon/commit/5df78e3))
- Speed up the statistics screen on large libraries ([@AntsyLich](https://github.com/AntsyLich)) ([`179bfac`](https://github.com/mihonapp/mihon/commit/179bfac))
- Find settings by their group heading in settings search ([@kaosjammo](https://github.com/kaosjammo), [@AntsyLich](https://github.com/AntsyLich)) ([#4044](https://github.com/mihonapp/mihon/pull/4044))
- Predict the next library update from release patterns such as fixed weekdays or a day of the month, ignore chapters dated in the future, and include the predicted date in backups ([@AntsyLich](https://github.com/AntsyLich)) ([`2923816`](https://github.com/mihonapp/mihon/commit/2923816))
  - Also follow two days of the month, a weekday of the month, releases in batches and breaks between seasons, and never wait more than 28 days between checks ([@AntsyLich](https://github.com/AntsyLich)) ([`ba44815`](https://github.com/mihonapp/mihon/commit/ba44815))
- Recognize chapter numbers more accurately by looking at neighbouring chapters, and stop taking volume numbers or numbers every chapter name shares as the chapter number ([@AntsyLich](https://github.com/AntsyLich)) ([`e42e010`](https://github.com/mihonapp/mihon/commit/e42e010))
- Move blocking work off the main thread across the app for fewer freezes and stutters ([@AntsyLich](https://github.com/AntsyLich)) ([#4068](https://github.com/mihonapp/mihon/pull/4068))
- Load reader pages in parallel and preload the rest of the chapter and the next chapter, with a "Load ahead only on Wi-Fi" setting to save mobile data ([@AntsyLich](https://github.com/AntsyLich)) ([#2986](https://github.com/mihonapp/mihon/pull/2986))
- Cache extension and source icons so lists show them faster ([@AntsyLich](https://github.com/AntsyLich)) ([`b15af71`](https://github.com/mihonapp/mihon/commit/b15af71))
- Keep screens loaded while they're hidden so switching back to them is faster ([@AntsyLich](https://github.com/AntsyLich)) ([#4071](https://github.com/mihonapp/mihon/pull/4071))
- Speed up the migration list, the extensions list and settings search ([@AntsyLich](https://github.com/AntsyLich)) ([#4071](https://github.com/mihonapp/mihon/pull/4071))
- Cancel the previous tracker search when searching again ([@AntsyLich](https://github.com/AntsyLich)) ([#4071](https://github.com/mihonapp/mihon/pull/4071))
- Do less background work while reading, downloading and updating the library, and when no updates widget is placed ([@AntsyLich](https://github.com/AntsyLich)) ([#4071](https://github.com/mihonapp/mihon/pull/4071))
- Speed up loading extension repos at startup ([@AntsyLich](https://github.com/AntsyLich)) ([`8066b8d`](https://github.com/mihonapp/mihon/commit/8066b8d))
- Speed up opening the entry details screen and showing download progress there and in updates ([@AntsyLich](https://github.com/AntsyLich)) ([`ba16158`](https://github.com/mihonapp/mihon/commit/ba16158))
- Speed up queueing many chapters for download at once ([@AntsyLich](https://github.com/AntsyLich)) ([`f02bf5b`](https://github.com/mihonapp/mihon/commit/f02bf5b))

### Removed
- Remove "Use legacy decoder for long strip reader" advanced setting, since long strip pages no longer load as one big image ([@AntsyLich](https://github.com/AntsyLich))

### Fixed
- Fixed app and extension update check running again on configuration change ([@AntsyLich](https://github.com/AntsyLich)) ([#3708](https://github.com/mihonapp/mihon/pull/3708))
- Fixed MangaBaka user start/finish dates drifting in negative offset timezones ([@MajorTanya](https://github.com/MajorTanya)) ([#3711](https://github.com/mihonapp/mihon/pull/3711))
- Fixed MangaBaka scores being wrong when score step size was set to > 1, and being counted 10 times too high in library sorting by tracker score and in statistics ([@MajorTanya](https://github.com/MajorTanya)) ([#3740](https://github.com/mihonapp/mihon/pull/3740))
- Fixed tracking an entry on Shikimori failing with "Unknown status: 0" when it isn't in your Shikimori list ([@MajorTanya](https://github.com/MajorTanya)) ([#3810](https://github.com/mihonapp/mihon/pull/3810))
- Fixed default category and manga sometimes not getting their category set when restoring a backup ([@Secozzi](https://github.com/Secozzi)) ([#3891](https://github.com/mihonapp/mihon/pull/3891))
- Fixed text between dollar signs disappearing from descriptions and notes ([@renovate](https://github.com/apps/renovate)) ([#3806](https://github.com/mihonapp/mihon/pull/3806))
- Fixed AniList requests failing with rate limit errors by lowering the request rate to AniList's current limit ([@MajorTanya](https://github.com/MajorTanya)) ([#3942](https://github.com/mihonapp/mihon/pull/3942))
- Fixed library search when clicking source name in manga info screen ([@choppeh](https://github.com/choppeh)) ([#4002](https://github.com/mihonapp/mihon/pull/4002))
- Fixed entries being incorrectly marked as duplicates when tracked with some trackers ([@Secozzi](https://github.com/Secozzi)) ([#4008](https://github.com/mihonapp/mihon/pull/4008))
- Fixed the default chapter settings not being applied to entries added to the library from a source by long pressing them ([@AntsyLich](https://github.com/AntsyLich)) ([`f8fff31`](https://github.com/mihonapp/mihon/commit/f8fff31))
- Fixed chapter list updates being partially applied when a refresh fails, and sources that list a chapter twice adding it twice ([@AntsyLich](https://github.com/AntsyLich)) ([`6ee529c`](https://github.com/mihonapp/mihon/commit/6ee529c))
- Fixed downloads of entries from uninstalled extensions sometimes not being recognized ([@AntsyLich](https://github.com/AntsyLich)) ([`0044cc7`](https://github.com/mihonapp/mihon/commit/0044cc7))
- Fixed a removed extension repo coming back when it was removed while repos were refreshing ([@AntsyLich](https://github.com/AntsyLich)) ([`fc5592f`](https://github.com/mihonapp/mihon/commit/fc5592f))
- Fixed being able to rename a category to an empty name ([@AntsyLich](https://github.com/AntsyLich)) ([`8bfa495`](https://github.com/mihonapp/mihon/commit/8bfa495))
- Fixed reading time sometimes being counted twice, and tracker start dates being set to 1970 after removing history ([@AntsyLich](https://github.com/AntsyLich)) ([`553762f`](https://github.com/mihonapp/mihon/commit/553762f))
- Fixed chapters from excluded scanlators failing to open from notifications or links ([@AntsyLich](https://github.com/AntsyLich)) ([`2b4b847`](https://github.com/mihonapp/mihon/commit/2b4b847))
- Fixed queued offline tracker updates being lost when the track was refreshed ([@AntsyLich](https://github.com/AntsyLich)) ([`9a77bae`](https://github.com/mihonapp/mihon/commit/9a77bae))
- Fixed restoring a backup mixing up tracker entries of an entry that was already tracked ([@AntsyLich](https://github.com/AntsyLich)) ([`4b48a84`](https://github.com/mihonapp/mihon/commit/4b48a84))
- Fixed crashes from APIs extensions use being removed from release builds ([@AntsyLich](https://github.com/AntsyLich)) ([`6dfa10f`](https://github.com/mihonapp/mihon/commit/6dfa10f))
- Fixed the download service staying alive after downloads stopped for a network change ([@AntsyLich](https://github.com/AntsyLich)) ([`01d302f`](https://github.com/mihonapp/mihon/commit/01d302f))
- Fixed "database is locked" crashes ([@AntsyLich](https://github.com/AntsyLich)) ([`38e9308`](https://github.com/mihonapp/mihon/commit/38e9308))
  - Use WAL journaling on every device ([@AntsyLich](https://github.com/AntsyLich)) ([`61cd786`](https://github.com/mihonapp/mihon/commit/61cd786))
- Fixed global search leaking threads each time it was opened ([@choppeh](https://github.com/choppeh)) ([#4036](https://github.com/mihonapp/mihon/pull/4036))
- Fixed sources getting stuck loading in global and migration search ([@choppeh](https://github.com/choppeh)) ([#4037](https://github.com/mihonapp/mihon/pull/4037))
- Fixed webtoon reader leaving a gap after zooming in split screen or a resized window ([@AntsyLich](https://github.com/AntsyLich)) ([`d1c5c12`](https://github.com/mihonapp/mihon/commit/d1c5c12))
- Fixed download error notifications showing an old time and the previous warning's text ([@AntsyLich](https://github.com/AntsyLich)) ([`f82a7a6`](https://github.com/mihonapp/mihon/commit/f82a7a6))
- Fixed the paused downloads notification not appearing ([@AntsyLich](https://github.com/AntsyLich)) ([`7aacaa3`](https://github.com/mihonapp/mihon/commit/7aacaa3))
- Fixed duplicate page files and failed downloads after pausing and resuming downloads ([@AntsyLich](https://github.com/AntsyLich)) ([`6490c41`](https://github.com/mihonapp/mihon/commit/6490c41))
- Fixed high CPU use on the entry details and updates screens while many chapters are queued for download ([@AntsyLich](https://github.com/AntsyLich)) ([`9a6dea8`](https://github.com/mihonapp/mihon/commit/9a6dea8))
- Fixed backups dropping the names of sources whose extension isn't installed, which left them blank under missing sources when restoring ([@AntsyLich](https://github.com/AntsyLich)) ([`5910a51`](https://github.com/mihonapp/mihon/commit/5910a51))
- Fixed the updates widget showing "Can't show content" when there are no recent updates or app lock is on ([@AntsyLich](https://github.com/AntsyLich)) ([`76b146f`](https://github.com/mihonapp/mihon/commit/76b146f))
- Fixed a crash when range selecting library entries across categories ([@AntsyLich](https://github.com/AntsyLich)) ([`a6ee4bc`](https://github.com/mihonapp/mihon/commit/a6ee4bc))
- Fixed reader tap navigation not responding after a button press turned into a scroll ([@mujina3](https://github.com/mujina3)) ([#3655](https://github.com/mihonapp/mihon/pull/3655))
- Fixed editing the cover of an entry that isn't in the library saying the cover was updated without changing it, and say to add it to the library first instead ([@quickdesh](https://github.com/quickdesh), [@AntsyLich](https://github.com/AntsyLich)) ([#2265](https://github.com/mihonapp/mihon/pull/2265))
- Fixed downloads of duplicate chapters not being deleted when they were marked as read along with a chapter ([@leodyversemilla07](https://github.com/leodyversemilla07), [@AntsyLich](https://github.com/AntsyLich)) ([#3030](https://github.com/mihonapp/mihon/pull/3030))
- Fixed library updates skipping entries whose details were never fetched ([@NarwhalHorns](https://github.com/NarwhalHorns), [@AntsyLich](https://github.com/AntsyLich)) ([#3179](https://github.com/mihonapp/mihon/pull/3179))
- Fixed every library entry being matched as a duplicate of an entry with a blank title ([@NarwhalHorns](https://github.com/NarwhalHorns), [@AntsyLich](https://github.com/AntsyLich)) ([#3308](https://github.com/mihonapp/mihon/pull/3308))
- Fixed marking chapters as read deleting their downloads in categories excluded from "Delete after reading" ([@mliem2k](https://github.com/mliem2k)) ([#3558](https://github.com/mihonapp/mihon/pull/3558))
- Fixed local source entries missing from global search ([@mugetau](https://github.com/mugetau)) ([#3784](https://github.com/mihonapp/mihon/pull/3784))
- Fixed the Updates screen hiding the last update time and pull to refresh when it has no chapters, and saying there are no recent updates when filters hide them all ([@AMendoza180890](https://github.com/AMendoza180890), [@AntsyLich](https://github.com/AntsyLich)) ([#3790](https://github.com/mihonapp/mihon/pull/3790))
- Fixed downloads of chapters removed by the source getting stuck in the download queue ([@JoJoKorok](https://github.com/JoJoKorok), [@AntsyLich](https://github.com/AntsyLich)) ([#3845](https://github.com/mihonapp/mihon/pull/3845))
- Fixed the stored download index overwriting the startup rescan, which could show downloaded chapters as not downloaded ([@choppeh](https://github.com/choppeh), [@AntsyLich](https://github.com/AntsyLich)) ([#3968](https://github.com/mihonapp/mihon/pull/3968))
- Fixed local chapters no longer being listed after one archive couldn't be read ([@a-biad](https://github.com/a-biad), [@AntsyLich](https://github.com/AntsyLich)) ([#3997](https://github.com/mihonapp/mihon/pull/3997))
- Fixed "Hide missing chapter indicators" not hiding the indicator in chapter headers ([@kaosjammo](https://github.com/kaosjammo)) ([#4039](https://github.com/mihonapp/mihon/pull/4039))
- Fixed a chapter being downloaded a second time when downloads were stopped right as it finished ([@AntsyLich](https://github.com/AntsyLich)) ([`6115783`](https://github.com/mihonapp/mihon/commit/6115783))
- Fixed the chapter selection being cleared when new chapters were downloaded automatically after a refresh ([@AntsyLich](https://github.com/AntsyLich)) ([`a82d27c`](https://github.com/mihonapp/mihon/commit/a82d27c))
- Fixed actions started from a dialog sometimes not running when the dialog closed right away, Kitsu, Shikimori, MangaBaka, Bangumi and Hikka sometimes refreshing their login twice at once, adding an extension repo served over HTTP failing, and cancelling an extension install not stopping its download ([@AntsyLich](https://github.com/AntsyLich)) ([#4068](https://github.com/mihonapp/mihon/pull/4068))
- Fixed the next library update staying "Soon" after new chapters were found, and chapters that came out early, late or were dated earlier by the source pushing the next check back ([@AntsyLich](https://github.com/AntsyLich)) ([`ba44815`](https://github.com/mihonapp/mihon/commit/ba44815))
- Fixed long strip side padding being counted in zoom bounds ([@WizaHX](https://github.com/WizaHX)) ([#4072](https://github.com/mihonapp/mihon/pull/4072))
- Fixed long strip stuttering between pages and using a lot of memory with very tall pages ([@AntsyLich](https://github.com/AntsyLich), [@matheuswr89](https://github.com/matheuswr89))

### Other
- Show "Nightly" instead of "Beta" for preview builds and "FOSS" for FOSS builds in About ([@AntsyLich](https://github.com/AntsyLich)) ([#3760](https://github.com/mihonapp/mihon/pull/3760))
- Migrate Kitsu tracker to Kitsu's GraphQL API ([@MajorTanya](https://github.com/MajorTanya)) ([#3792](https://github.com/mihonapp/mihon/pull/3792))
  - Fixed Kitsu search showing novel results ([@MajorTanya](https://github.com/MajorTanya)) ([#4069](https://github.com/mihonapp/mihon/pull/4069))
- Extensions can only get Application, Context, Json, ProtoBuf, XML, NetworkHelper and JavaScriptEngine from Injekt ([@AntsyLich](https://github.com/AntsyLich)) ([#3965](https://github.com/mihonapp/mihon/pull/3965))
- Use Apollo GraphQL for AniList, Kitsu, Shikimori and Suwayomi tracker APIs ([@MajorTanya](https://github.com/MajorTanya), [@Syer10](https://github.com/Syer10)) ([#3827](https://github.com/mihonapp/mihon/pull/3827))

## [v0.20.4] - 2026-08-05
### Fixed
- Fixed some dates being wrongly shown as "Today" or otherwise closer in time ([@MajorTanya](https://github.com/MajorTanya)) ([#3696](https://github.com/mihonapp/mihon/pull/3696))

## [v0.20.3] - 2026-08-04
### Added
- Add Category filtering for the Updates tab ([@MajorTanya](https://github.com/MajorTanya)) ([#3589](https://github.com/mihonapp/mihon/pull/3589))
- Add Category filtering for the Upcoming calendar ([@MajorTanya](https://github.com/MajorTanya)) ([#3607](https://github.com/mihonapp/mihon/pull/3607))

### Changed
- Update default user agent to Chrome 149 ([@AntsyLich](https://github.com/AntsyLich)) ([#3678](https://github.com/mihonapp/mihon/pull/3678))

### Improved
- Spoof `Sec-CH-UA` client hints in WebView to match the user agent ([@AntsyLich](https://github.com/AntsyLich)) ([#3678](https://github.com/mihonapp/mihon/pull/3678))

### Fixed
- Fixed extension installation with shizuku installer ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#3676](https://github.com/mihonapp/mihon/pull/3676))
- Fixed `X-Requested-With` spoofing leaking to unrelated callers ([@AntsyLich](https://github.com/AntsyLich)) ([#3678](https://github.com/mihonapp/mihon/pull/3678))
- Fixed reader loading indefinitely in some scenarios ([@AntsyLich](https://github.com/AntsyLich)) ([#3686](https://github.com/mihonapp/mihon/pull/3686))
- Fix MyAnimeList error for list entries with partial start/finish reading dates by setting those dates to either Jan 1st or 1st of the month ([@MajorTanya](https://github.com/MajorTanya)) ([#3573](https://github.com/mihonapp/mihon/pull/3573))

## [v0.20.2] - 2026-08-01
### Added
- Support resumable image downloads if supported by source ([@xMohnad](https://github.com/xMohnad)) ([#3167](https://github.com/mihonapp/mihon/pull/3167))
  - Fix HTTP Error 416 not being handled properly ([@AntsyLich](https://github.com/AntsyLich)) ([#3563](https://github.com/mihonapp/mihon/pull/3563))
  - Fix incorrect progress when resuming downloads ([@xMohnad](https://github.com/xMohnad)) ([#3616](https://github.com/mihonapp/mihon/pull/3616))
- Add Tokyo Night Theme ([@xMohnad](https://github.com/xMohnad)) ([#3502](https://github.com/mihonapp/mihon/pull/3502))

### Changed
- Detect Shizuku with permission check ([@Small-Ku](https://github.com/Small-Ku)) ([#3565](https://github.com/mihonapp/mihon/pull/3565))
- Check for app and extension update on every cold start ([@AntsyLich](https://github.com/AntsyLich)) ([#3658](https://github.com/mihonapp/mihon/pull/3658))

### Improved
- Library search ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#3554](https://github.com/mihonapp/mihon/pull/3554))
  - Support logical operators (`&&`, `||`, `-`), implicit `AND` separators, and nested expressions with `()`
  - Add comparison operators (`>`, `>=`, `<`, `<=`, `=`) for `id`, `added`, `fetchinterval` / `fi`, `nextupdate` / `nu`, `unread`, `read`, and `total` (Uses `yyyy-MM-dd` dates for `added` and `nextupdate`)
  - Support field-specific prefixes (`title`, `author`, `artist`, `description` / `desc`, `genre` / `tag`, `source` / `src`, `source_id` / `src_id`, `notes` / `note`, `language` / `lang`) and empty field matching (`""`, `''`)
- Always use Private installer to update privately installed extensions ([@MajorTanya](https://github.com/MajorTanya)) ([#3614](https://github.com/mihonapp/mihon/pull/3614))
- App update prompt flow experience ([@AntsyLich](https://github.com/AntsyLich)) ([#3669](https://github.com/mihonapp/mihon/pull/3669))

### Fixed
- Fixed app bars remaining visible after changing pages by tapping in the paged reader after using the chapter navigator slider ([@AntsyLich](https://github.com/AntsyLich)) ([#3567](https://github.com/mihonapp/mihon/pull/3567))
- Fixed MangaBaka User Agent string ([@MajorTanya](https://github.com/MajorTanya)) ([#3578](https://github.com/mihonapp/mihon/pull/3578))
- Fixed extension installation with shizuku installer ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#3630](https://github.com/mihonapp/mihon/pull/3630))
- Fixed backup restore dropping library entries when the backup contains duplicate chapters ([@na-ji](https://github.com/na-ji)) ([#3667](https://github.com/mihonapp/mihon/pull/3667))

## [v0.20.1] - 2026-07-09
### Added
- [Hikka](https://hikka.io/) tracker support ([@Lorg0n](https://github.com/Lorg0n)) ([#1386](https://github.com/mihonapp/mihon/pull/1386))
  - Fix Hikka not defaulting to "Plan to Read" for unread titles ([@MajorTanya](https://github.com/MajorTanya)) ([#3534](https://github.com/mihonapp/mihon/pull/3534))
  - Fix Hikka search throwing error due to unclosed response ([@MajorTanya](https://github.com/MajorTanya)) ([#3548](https://github.com/mihonapp/mihon/pull/3548))
- Add support for [MangaBaka](https://mangabaka.org) tracker ([@MajorTanya](https://github.com/MajorTanya)) ([#3047](https://github.com/mihonapp/mihon/pull/3047))
- Display authors and description in Shikimori search results ([@MajorTanya](https://github.com/MajorTanya)) ([#3499](https://github.com/mihonapp/mihon/pull/3499))
- Invalidate download cache after backup restore ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3096](https://github.com/mihonapp/mihon/pull/3096))
- Add setting to control vertical chapter navigator height ([@AntsyLich](https://github.com/AntsyLich)) ([#3528](https://github.com/mihonapp/mihon/pull/3528))
- Add option to set which readers use vertical chapter navigator ([@AntsyLich](https://github.com/AntsyLich)) ([#3528](https://github.com/mihonapp/mihon/pull/3528))

### Changed
- Don't use GMS to detect if GMS is available ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3525](https://github.com/mihonapp/mihon/pull/3525))

### Improved
- Show usernames in Tracking settings ([@MajorTanya](https://github.com/MajorTanya)) ([#3533](https://github.com/mihonapp/mihon/pull/3533))

### Fixed
- Fix Shikimori tracking not working ([@MajorTanya](https://github.com/MajorTanya)) ([#3497](https://github.com/mihonapp/mihon/pull/3497))
- Fix crash trying to select text in notes screen ([@AntsyLich](https://github.com/AntsyLich)) ([#3516](https://github.com/mihonapp/mihon/pull/3516))
- Fix crash when putting app in background ([@AntsyLich](https://github.com/AntsyLich)) ([#3523](https://github.com/mihonapp/mihon/pull/3523))
- Fix support for non-system SAF providers ([@AntsyLich](https://github.com/AntsyLich)) ([#3530](https://github.com/mihonapp/mihon/pull/3530))
- Fix chapter's `memo` field not being updated for existing chapters ([@cuong-tran](https://github.com/cuong-tran)) ([#3538](https://github.com/mihonapp/mihon/pull/3538))
- Fix app not reading `tachiyomix.extensionLib` extension metadata ([@AntsyLich](https://github.com/AntsyLich)) ([#3545](https://github.com/mihonapp/mihon/pull/3545), [#3559](https://github.com/mihonapp/mihon/pull/3559))
- Fix reader navigator slider steps not updating after changing chapter ([@AntsyLich](https://github.com/AntsyLich)) ([#3549](https://github.com/mihonapp/mihon/pull/3549))

## [v0.20.0] - 2026-06-27
### Added
- Add support for `tachiyomix` 1.6 extensions ([@AntsyLich](https://github.com/AntsyLich))
- Add support for `tachiyomix` extension index format ([@AntsyLich](https://github.com/AntsyLich)) ([#3349](https://github.com/mihonapp/mihon/pull/3349))
- Add vertical chapter navigator for long strip mode ([@AntsyLich](https://github.com/AntsyLich)) ([#3377](https://github.com/mihonapp/mihon/pull/3377))
- Add option to open app settings from system settings ([@JFronny](https://github.com/JFronny)) ([#3180](https://github.com/mihonapp/mihon/pull/3180))

### Changed
- Change the term "extension repo" to "extension store" ([@AntsyLich](https://github.com/AntsyLich)) ([#3349](https://github.com/mihonapp/mihon/pull/3349))
- Change the term "Obsolete" to "Orphaned" for extensions ([@AntsyLich](https://github.com/AntsyLich)) ([#3383](https://github.com/mihonapp/mihon/pull/3383))
- Remove text limit of manga notes ([@AntsyLich](https://github.com/AntsyLich)) ([#3410](https://github.com/mihonapp/mihon/pull/3410))
- Tweak Catppuccin color scheme for clarity ([@xenitane](https://github.com/xenitane)) ([#3436](https://github.com/mihonapp/mihon/pull/3436))
- Update app shortcuts to use app icon color scheme ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#2835](https://github.com/mihonapp/mihon/pull/2835))

### Improved
- Batch database operations during backup restore for improved performance ([@Lolle2000la](https://github.com/Lolle2000la)) ([#3267](https://github.com/mihonapp/mihon/pull/3267))

### Fixed
- Add missing `outlineVariant` color to Nord theme ([@CompileConnected](https://github.com/CompileConnected)) ([#3184](https://github.com/mihonapp/mihon/pull/3184))
- Continue reading button missing when unread filter is off ([@AntsyLich](https://github.com/AntsyLich)) ([#3382](https://github.com/mihonapp/mihon/pull/3382))
- Fix random `FileNotFoundException` when reading chapters ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3154](https://github.com/mihonapp/mihon/pull/3154))

## [v0.19.9] - 2026-04-11
### Fixed
- Regression with installing/updating extension ([@AntsyLich](https://github.com/AntsyLich))

## [v0.19.8] - 2026-04-11
### Added
- Add dedicated "Support Us" screen ([@AntsyLich](https://github.com/AntsyLich)) ([#3200](https://github.com/mihonapp/mihon/pull/3200))
- Add a one time popup asking for donation from long time users ([@AntsyLich](https://github.com/AntsyLich)) ([#3203](https://github.com/mihonapp/mihon/pull/3203))

### Changed
- Don't prompt users to enable Google Play services if disabled or unavailable ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3152](https://github.com/mihonapp/mihon/pull/3152))
- Make "Support Us" more prominent in More screen ([@AntsyLich](https://github.com/AntsyLich)) ([#3196](https://github.com/mihonapp/mihon/pull/3196))

### Improved
- Show informative error when trying to add unapproved titles to list on MAL ([@MajorTanya](https://github.com/MajorTanya)) ([#3155](https://github.com/mihonapp/mihon/pull/3155))
- Show AniList publishing type based on country of origin ([@zweimach](https://github.com/zweimach)) ([#3100](https://github.com/mihonapp/mihon/pull/3100))

### Fixed
- Fix app trying to split long strip when not needed ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3121](https://github.com/mihonapp/mihon/pull/3121))

### Removed
- Remove the empty "Updated to X.Y.Z" popup after app update ([@AntsyLich](https://github.com/AntsyLich)) ([#3203](https://github.com/mihonapp/mihon/pull/3203))

## [v0.19.7] - 2026-03-23
Same as v0.19.6

## [v0.19.6] - 2026-03-23
### Fixed
- Fix app crashing when trying to add extension repo with existing signature ([@AntsyLich](https://github.com/AntsyLich)) ([`cb0e329`](https://github.com/mihonapp/mihon/commit/cb0e329))
- Potentially fix 'database is locked' crash ([@AntsyLich](https://github.com/AntsyLich)) ([`f8e82b9`](https://github.com/mihonapp/mihon/commit/f8e82b9))
- Fix occasional crash when mass installing/uninstalling extension using `PackageManager` ([@AntsyLich](https://github.com/AntsyLich)) ([`42daa3f`](https://github.com/mihonapp/mihon/commit/42daa3f))
- Fix app crash on startup on some Android TV ([@AntsyLich](https://github.com/AntsyLich)) ([`b40f1d3`](https://github.com/mihonapp/mihon/commit/b40f1d3))

## [v0.19.5] - 2026-03-20
### Changed
- Retry in reader now redownloads image ([@AntsyLich](https://github.com/AntsyLich)) ([#3089](https://github.com/mihonapp/mihon/pull/3089))

### Fixed
- Fix performance regression introduced in v0.19.4 ([@AntsyLich](https://github.com/AntsyLich)) ([#3082](https://github.com/mihonapp/mihon/pull/3082))
- Fix duplicate key crash in duplicate detection ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3040](https://github.com/mihonapp/mihon/pull/3040))
- Fix MangaUpdates HTTP 4XX errors ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3021](https://github.com/mihonapp/mihon/pull/3021))
- Fix WebView JavaScript dialogs popup after screen is closed ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3041](https://github.com/mihonapp/mihon/pull/3041))
- Fix extension actions disappearing after installing and uninstalling in same session ([@leodyversemilla07](https://github.com/leodyversemilla07)) ([#3049](https://github.com/mihonapp/mihon/pull/3049))

## [v0.19.4] - 2026-02-25
### Added
- Automatically remove downloads on Suwayomi after reading, configurable via extension settings ([@cpiber](https://github.com/cpiber)) ([#2673](https://github.com/mihonapp/mihon/pull/2673))
- Display author & artist name in MAL search results ([@MajorTanya](https://github.com/MajorTanya)) ([#2833](https://github.com/mihonapp/mihon/pull/2833))
- Add filter options to Updates tab ([@MajorTanya](https://github.com/MajorTanya)) ([#2851](https://github.com/mihonapp/mihon/pull/2851))
- Add bookmarked chapters to chapter download options ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#2891](https://github.com/mihonapp/mihon/pull/2891))
- Add `src:` prefix to search the library by source ID ([@MajorTanya](https://github.com/MajorTanya)) ([#2927](https://github.com/mihonapp/mihon/pull/2927))
  - Add `src:local` as a way to search for Local Source entries ([@MajorTanya](https://github.com/MajorTanya)) ([#2928](https://github.com/mihonapp/mihon/pull/2928))

### Improved
- Minimize memory usage by reducing in-memory cover cache size ([@Lolle2000la](https://github.com/Lolle2000la)) ([#2266](https://github.com/mihonapp/mihon/pull/2266))
- Optimize MAL search queries ([@MajorTanya](https://github.com/MajorTanya)) ([#2832](https://github.com/mihonapp/mihon/pull/2832))
- Reword download reindexing message to avoid confusion ([@MajorTanya](https://github.com/MajorTanya)) ([#2874](https://github.com/mihonapp/mihon/pull/2874))
- Optimize tracked library filter ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#2977](https://github.com/mihonapp/mihon/pull/2977))
- Utilize tracker for library duplicate detection ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#2978](https://github.com/mihonapp/mihon/pull/2978))

### Changed
- Update tracker icons ([@AntsyLich](https://github.com/AntsyLich)) ([#2773](https://github.com/mihonapp/mihon/pull/2773))
- Add a small increment to chapter number before comparison to fix progress sync issues for Suwayomi ([@cpiber](https://github.com/cpiber)) ([#2657](https://github.com/mihonapp/mihon/pull/2675))
- Add all pages of adjacent chapters in the UI instead of only the first or last three ([@AntsyLich](https://github.com/AntsyLich)) ([#2995](https://github.com/mihonapp/mihon/pull/2995))
- Going back now first clears search query on browse extension tab ([@cuong-tran](https://github.com/cuong-tran)) ([#2906](https://github.com/mihonapp/mihon/pull/2906))
- Automatic library updates now run even when connected to a VPN ([@AntsyLich](https://github.com/AntsyLich)) ([#2773](https://github.com/mihonapp/mihon/pull/2773))

### Fixed
- Fix reader tap zones triggering after scrolling is stopped by tapping ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#2680](https://github.com/mihonapp/mihon/pull/2680))
- Fix shizuku installer not updating installed extensions ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#2697](https://github.com/mihonapp/mihon/pull/2697))
- Fix mass migration not using the same search queries as individual migration ([@AntsyLich](https://github.com/AntsyLich)) ([#2736](https://github.com/mihonapp/mihon/pull/2736))
- Fix reader not saving read duration when changing chapter ([@AntsyLich](https://github.com/AntsyLich), [@KotlinHero](https://github.com/KotlinHero)) ([#2784](https://github.com/mihonapp/mihon/pull/2784))
- Fix pre-1970 upload date display in chapter list ([@MajorTanya](https://github.com/MajorTanya)) ([#2779](https://github.com/mihonapp/mihon/pull/2779))
- Fix crash when trying to install/update extensions while shizuku is not running ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#2837](https://github.com/mihonapp/mihon/pull/2837))
- Fix Add Repo input not taking up the full dialog width ([@cuong-tran](https://github.com/cuong-tran)) ([#2816](https://github.com/mihonapp/mihon/pull/2816))
- Fix migration's selected sources order not preserved ([@AntsyLich](https://github.com/AntsyLich)) ([#2993](https://github.com/mihonapp/mihon/pull/2993))
- Fix migration dialog not showing for consecutive prompts from the same screen ([@AntsyLich](https://github.com/AntsyLich)) ([#2994](https://github.com/mihonapp/mihon/pull/2994))
- Fix extension install/update stuck at pending ([@AntsyLich](https://github.com/AntsyLich)) ([#3000](https://github.com/mihonapp/mihon/pull/3000))
- Fix crash when downloading multiple chapters with Arabic locale ([@MajorTanya](https://github.com/MajorTanya)) ([#2676](https://github.com/mihonapp/mihon/pull/2676))

### Other
- Enable logcat logging on stable and debug builds without enabling verbose logging ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#2836](https://github.com/mihonapp/mihon/pull/2836))

## [v0.19.3] - 2025-11-07
### Improved
- Improved various aspects of the WebView multi window support ([@TheUnlocked](https://github.com/TheUnlocked)) ([#2662](https://github.com/mihonapp/mihon/pull/2662))

### Removed
- Revert "Fix reader tap zones triggering after scrolling was stopped by the user" due to introduction of regression ([@AntsyLich](https://github.com/AntsyLich)) ([#2670](https://github.com/mihonapp/mihon/pull/2670))

### Fixed
- Fix WebView crash introduced in 0.19.2 ([@bapeey](https://github.com/bapeey)) ([#2649](https://github.com/mihonapp/mihon/pull/2649))
- Fix extra padding appearing in reader after user interactions ([@AntsyLich](https://github.com/AntsyLich)) ([#2669](https://github.com/mihonapp/mihon/pull/2669))
- Fix long strip reader not scrolling on consecutive taps ([@AntsyLich](https://github.com/AntsyLich)) ([#2670](https://github.com/mihonapp/mihon/pull/2670))

## [v0.19.2] - 2025-11-02
### Added
- Advanced setting to limit download filenames to ASCII characters. This is provided only as a workaround for OSes that do not properly handle standard Unicode filenames. This setting is generally not recommended and should only be used as a last resort ([@raxod502](https://github.com/radian-software)) ([#2305](https://github.com/mihonapp/mihon/pull/2305))
- Option to customize the number of concurrent source and page downloads ([@AntsyLich](https://github.com/AntsyLich)) ([#2637](https://github.com/mihonapp/mihon/pull/2637))

### Changed
- Increased default concurrent page downloads to 5 ([@AntsyLich](https://github.com/AntsyLich)) ([#2637](https://github.com/mihonapp/mihon/pull/2637))

### Improved
- Spoofing of `X-Requested-With` header to support newer WebView versions ([@Guzmazow](https://github.com/Guzmazow)) ([#2491](https://github.com/mihonapp/mihon/pull/2491))
- Download support for chapters with the same metadata. Now a hash based on chapter's url is appended to download filename to tell them apart, letting you download both. Existing downloaded chapters will continue to work normally ([@raxod502](https://github.com/radian-software)) ([#2305](https://github.com/mihonapp/mihon/pull/2305))
- Auto refresh extension list whenever a repository is added or removed ([@c2y5](https://github.com/c2y5)) ([#2483](https://github.com/mihonapp/mihon/pull/2483))
- Added proper multi window support in WebView instead of treating everything as a redirect ([@TheUnlocked](https://github.com/TheUnlocked)) ([#2584](https://github.com/mihonapp/mihon/pull/2584))

### Fixed
- Fix height of description not being calculated correctly if images are present ([@Secozzi](https://github.com/Secozzi)) ([#2382](https://github.com/mihonapp/mihon/pull/2382))
- Fix migration progress not updating after manual search ([@Secozzi](https://github.com/Secozzi)) ([#2484](https://github.com/mihonapp/mihon/pull/2484))
- Fix category migration flag being ignored due to incorrect check against chapter flag ([@Secozzi](https://github.com/Secozzi)) ([#2484](https://github.com/mihonapp/mihon/pull/2484))
- Fix disabling incognito mode from notification ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#2512](https://github.com/mihonapp/mihon/pull/2512))
- Fix mass migration advanced search query building ([@AntsyLich](https://github.com/AntsyLich)) ([#2629](https://github.com/mihonapp/mihon/pull/2629))
- Fix migration dialog migrating to wrong entry ([@AntsyLich](https://github.com/AntsyLich)) ([#2631](https://github.com/mihonapp/mihon/pull/2631))
- Fix migration "Attempt to invoke virtual method" crash ([@AntsyLich](https://github.com/AntsyLich)) ([#2632](https://github.com/mihonapp/mihon/pull/2632))
- Fix reader "Unable to edit key" error ([@AntsyLich](https://github.com/AntsyLich)) ([#2634](https://github.com/mihonapp/mihon/pull/2634))
- Fix extension download stuck in pending state in some cases ([@c2y5](https://github.com/c2y5)) ([#2483](https://github.com/mihonapp/mihon/pull/2483))
- Fix scrollbar not showing when animator duration scale animation is turned off ([@anirudhsnayak](https://github.com/anirudhsnayak)) ([#2398](https://github.com/mihonapp/mihon/pull/2398))
- Fix date picker not allowing the same start and finish date in negative time zones ([@AntsyLich](https://github.com/AntsyLich), [@kashish-aggarwal21](https://github.com/kashish-aggarwal21)) ([#2617](https://github.com/mihonapp/mihon/pull/2617))
- Fix reader tap zones triggering after scrolling was stopped by the user ([@Naputt1](https://github.com/Naputt1), [@AntsyLich](https://github.com/AntsyLich)) ([#2518](https://github.com/mihonapp/mihon/pull/2518))
- Fix reader page indicator being partially visible on some devices ([@AntsyLich](https://github.com/AntsyLich)) ([#1908](https://github.com/mihonapp/mihon/pull/1908))
- Fix inconsistent system bar and reader app bar background ([@AntsyLich](https://github.com/AntsyLich)) ([#1908](https://github.com/mihonapp/mihon/pull/1908))
- Fix transparent system bar background in reader on Android 15+ ([@AntsyLich](https://github.com/AntsyLich)) ([#1908](https://github.com/mihonapp/mihon/pull/1908))

### Other
- Delegate Suwayomi tracker authentication to extension ([@cpiber](https://github.com/cpiber)) ([#2476](https://github.com/mihonapp/mihon/pull/2476))
- Fix Kitsu tracker to conform to tracker data structure properly ([@cpiber](https://github.com/cpiber)) ([#2609](https://github.com/mihonapp/mihon/pull/2609))
- Update Suwayomi tracker to use GraphQL API instead of REST API ([@cpiber](https://github.com/cpiber)) ([#2585](https://github.com/mihonapp/mihon/pull/2585))

## [v0.19.1] - 2025-08-07
### Changed
- LocalSource now reads ComicInfo.xml file for chapter (if available) to display chapter title, number and scanlator ([@raxod502](https://github.com/radian-software)) ([#2332](https://github.com/mihonapp/mihon/pull/2332))

### Removed
- Predictive back support ([@AntsyLich](https://github.com/AntsyLich)) ([#2362](https://github.com/mihonapp/mihon/pull/2362))

### Fixed
- Fix scrollbar sometimes not showing during scroll or not reaching the bottom with few items ([@anirudhsnayak](https://github.com/anirudhsnayak)) ([#2304](https://github.com/mihonapp/mihon/pull/2304))
- Fix local source EPUB files not loading ([@AntsyLich](https://github.com/AntsyLich)) ([#2369](https://github.com/mihonapp/mihon/pull/2369))
- Fix title text color in light mode on mass migration list ([@AntsyLich](https://github.com/AntsyLich)) ([#2370](https://github.com/mihonapp/mihon/pull/2370))
- Fix 'Default' category showing in library with no user-added categories ([@AntsyLich](https://github.com/AntsyLich)) ([#2371](https://github.com/mihonapp/mihon/pull/2371))
- Fix crash when opening filter sheet with an empty library ([@krysanify](https://github.com/krysanify/)) ([#2355](https://github.com/mihonapp/mihon/pull/2355))
- Fix mark as read/unread not working for selected library items ([@krysanify](https://github.com/krysanify/)) ([#2355](https://github.com/mihonapp/mihon/pull/2355))

## [v0.19.0] - 2025-08-04
### Added
- Add more Kaomoji for empty/error screens ([@ianfhunter](https://github.com/ianfhunter/)) ([#1909](https://github.com/mihonapp/mihon/pull/1909))
- Add user manga notes ([@imkunet](https://github.com/imkunet), [@AntsyLich](https://github.com/AntsyLich)) ([#428](https://github.com/mihonapp/mihon/pull/428))
  - Fix user notes not restoring when manga doesn't exist in DB ([@AntsyLich](https://github.com/AntsyLich)) ([#1945](https://github.com/mihonapp/mihon/pull/1945))
- Add markdown support for manga descriptions ([@Secozzi](https://github.com/Secozzi)) ([#1948](https://github.com/mihonapp/mihon/pull/1948))
  - Use simpler markdown flavour ([@Secozzi](https://github.com/Secozzi)) ([#2000](https://github.com/mihonapp/mihon/pull/2000))
  - Use Github markdown flavour for Github releases & fix bullet list alignment ([@Secozzi](https://github.com/Secozzi)) ([#2024](https://github.com/mihonapp/mihon/pull/2024))
  - Add option to toggle image loading ([@Secozzi](https://github.com/Secozzi)) ([#2076](https://github.com/mihonapp/mihon/pull/2076))
- Add Nord Theme ([@Riztard](https://github.com/Riztard)) ([#1951](https://github.com/mihonapp/mihon/pull/1951))
- Option to keep read manga when clearing database ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#1979](https://github.com/mihonapp/mihon/pull/1979))
- Add advanced option to always update manga title from source ([@FlaminSarge](https://github.com/FlaminSarge)) ([#1182](https://github.com/mihonapp/mihon/pull/1182))
- Full predictive back support ([@AntsyLich](https://github.com/AntsyLich)) ([#2085](https://github.com/mihonapp/mihon/pull/2085))
- Add Catppuccin theme (mocha for dark and latte for light, mauve accent) ([@claymorwan](https://github.com/claymorwan/)) ([#2117](https://github.com/mihonapp/mihon/pull/2117))
- Manga mass migration ([@AntsyLich](https://github.com/AntsyLich), [@jobobby04](https://github.com/jobobby04)) ([#2110](https://github.com/mihonapp/mihon/pull/2110), [#2336](https://github.com/mihonapp/mihon/pull/2336), [#2338](https://github.com/mihonapp/mihon/pull/2338), [`f119386`](https://github.com/mihonapp/mihon/commit/f119386))

### Improved
- Significantly improve browsing speed (near instantaneous) ([@AntsyLich](https://github.com/AntsyLich)) ([#1946](https://github.com/mihonapp/mihon/pull/1946))
- Deduplicate entries when browsing ([@AntsyLich](https://github.com/AntsyLich)) ([#1957](https://github.com/mihonapp/mihon/pull/1957))
- Update non-library manga data when browsing ([@AntsyLich](https://github.com/AntsyLich)) ([#1967](https://github.com/mihonapp/mihon/pull/1967))
- Surface image loading error in Reader ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#1981](https://github.com/mihonapp/mihon/pull/1981))
- Include source headers when opening failed images from reader ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#2004](https://github.com/mihonapp/mihon/pull/2004))
- Added autofill support to tracker login dialog ([@AntsyLich](https://github.com/AntsyLich)) ([#2069](https://github.com/mihonapp/mihon/pull/2069))
- Added option to hide missing chapter count ([@User826](https://github.com/User826), [@AntsyLich](https://github.com/AntsyLich)) ([#2108](https://github.com/mihonapp/mihon/pull/2108))
- Use median to determine smart update interval, making it more resilient to long hiatuses ([@Kladki](https://github.com/Kladki)) ([#2251](https://github.com/mihonapp/mihon/pull/2251))
- Optimize library code to potentially better handle big user libraries ([@AntsyLich](https://github.com/AntsyLich)) ([#2329](https://github.com/mihonapp/mihon/pull/2329), [#2341](https://github.com/mihonapp/mihon/pull/2341))

### Changed
- Display all similarly named duplicates in duplicate manga dialogue ([@NarwhalHorns](https://github.com/NarwhalHorns), [@AntsyLich](https://github.com/AntsyLich)) ([#1861](https://github.com/mihonapp/mihon/pull/1861))
  - Display chapter count on items in duplicate manga dialogue ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#1963](https://github.com/mihonapp/mihon/pull/1963))
- Update Facebook and Reddit icons ([@Joehuu](https://github.com/Joehuu)) ([#1994](https://github.com/mihonapp/mihon/pull/1994))
- Switch default user agent to Android Chrome ([@AntsyLich](https://github.com/AntsyLich)) ([#2048](https://github.com/mihonapp/mihon/pull/2048))
- Changed log in button text when processing tracker login ([@AntsyLich](https://github.com/AntsyLich)) ([#2069](https://github.com/mihonapp/mihon/pull/2069))
- Disable reader's 'Keep screen on' setting by default ([@AntsyLich](https://github.com/AntsyLich)) ([#2095](https://github.com/mihonapp/mihon/pull/2095))
- Update manga without chapters even if restricted by source ([@AntsyLich](https://github.com/AntsyLich)) ([#2224](https://github.com/mihonapp/mihon/pull/224))
- Make local source default chapter sorting match file explorer behavior ([@AntsyLich](https://github.com/AntsyLich)) ([#2224](https://github.com/mihonapp/mihon/pull/224))
- Include Manga `initialized` status in backup ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#2285](https://github.com/mihonapp/mihon/pull/2285))

### Fixed
- Fix Bangumi search results including novels ([@MajorTanya](https://github.com/MajorTanya)) ([#1885](https://github.com/mihonapp/mihon/pull/1885))
- Fix next chapter button occasionally jumping to the last page of the current chapter ([@perokhe](https://github.com/perokhe)) ([#1920](https://github.com/mihonapp/mihon/pull/1920))
  - Fix page number not appearing when opening chapter ([@perokhe](https://github.com/perokhe)) ([#1936](https://github.com/mihonapp/mihon/pull/1936))
- Fix backup sharing from notifications not working when app is in background ([@JaymanR](https://github.com/JaymanR))([#1929](https://github.com/mihonapp/mihon/pull/1929))
- Fix mark existing duplicate read chapters as read option not working in some cases ([@AntsyLich](https://github.com/AntsyLich)) ([#1944](https://github.com/mihonapp/mihon/pull/1944))
- Fix app bar action tooltips blocking clicks ([@Bartuzen](https://github.com/Bartuzen)) ([#1928](https://github.com/mihonapp/mihon/pull/1928))
- Fix unintended app permissions due to Firebase misconfiguration ([@AntsyLich](https://github.com/AntsyLich)) ([#1960](https://github.com/mihonapp/mihon/pull/1960))
- Fix navigation issue after migrating a duplicated entry from History tab ([@cuong-tran](https://github.com/cuong-tran)) ([#1980](https://github.com/mihonapp/mihon/pull/1980))
- Fix duplicate requests in WebView due to empty reasonPhrase ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#2003](https://github.com/mihonapp/mihon/pull/2003))
- Fix content under source browse screen top appbar is interactable ([@AntsyLich](https://github.com/AntsyLich)) ([#2026](https://github.com/mihonapp/mihon/pull/2026))
- Fix crash when trying use source sort filter without a pre-selection ([@AntsyLich](https://github.com/AntsyLich)) ([#2036](https://github.com/mihonapp/mihon/pull/2036))
- Fix empty layout not appearing in browse source screen in some cases ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#2043](https://github.com/mihonapp/mihon/pull/2043))
- Fix Pill not following the local text style ([@AntsyLich](https://github.com/AntsyLich)) ([`f8cb506`](https://github.com/mihonapp/mihon/commit/f8cb506))
- Fix downloader stopping after failing to create download directory of a manga ([@AntsyLich](https://github.com/AntsyLich)) ([#2068](https://github.com/mihonapp/mihon/pull/2068))
- Fix pressing `Enter` while searching also triggering navigation back on physical keyboards ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#2077](https://github.com/mihonapp/mihon/pull/2077))
- Ensure app waits for Cloudflare challenge to complete before continuing ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#2200](https://github.com/mihonapp/mihon/pull/2200))

### Removed
- Remove Okhttp networking from WebView Screen ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#2020](https://github.com/mihonapp/mihon/pull/2020))

## [v0.18.0] - 2025-03-20
### Added
- Add option to always decode long strip images with SSIV ([@AntsyLich](https://github.com/AntsyLich)) ([`c5655e8`](https://github.com/mihonapp/mihon/commit/c5655e8803bc32d0931657f0b7bc6afeab70feaf))
  - Change option label ([@AntsyLich](https://github.com/AntsyLich)) ([#1835](https://github.com/mihonapp/mihon/pull/1835))
- Added option to enable incognito per extension ([@sdaqo](https://github.com/sdaqo), [@AntsyLich](https://github.com/AntsyLich)) ([#157](https://github.com/mihonapp/mihon/pull/157))
- Add button to favorite manga from history screen ([@Animeboynz](https://github.com/Animeboynz)) ([#1733](https://github.com/mihonapp/mihon/pull/1733))
- Add Monochrome theme (made with e-ink displays in mind) ([@MajorTanya](https://github.com/MajorTanya)) ([#1752](https://github.com/mihonapp/mihon/pull/1752))
- Support for private tracking with AniList and Bangumi ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#1736](https://github.com/mihonapp/mihon/pull/1736))
  - Add private tracking support for Kitsu ([@MajorTanya](https://github.com/MajorTanya)) ([#1774](https://github.com/mihonapp/mihon/pull/1774))
- Add option to export minimal library information to a CSV file ([@Animeboynz](https://github.com/Animeboynz), [@AntsyLich](https://github.com/AntsyLich)) ([#1161](https://github.com/mihonapp/mihon/pull/1161))
- Add back support for drag-and-drop category reordering ([@cuong-tran](https://github.com/cuong-tran)) ([#1427](https://github.com/mihonapp/mihon/pull/1427))
- Add option to mark duplicate read chapters as read after library update or while reading ([@AntsyLich](https://github.com/AntsyLich)) ([#1785](https://github.com/mihonapp/mihon/pull/1785), [#1791](https://github.com/mihonapp/mihon/pull/1791), [#1870](https://github.com/mihonapp/mihon/pull/1870))
- Display staff information on Anilist tracker search results ([@NarwhalHorns](https://github.com/NarwhalHorns)) ([#1810](https://github.com/mihonapp/mihon/pull/1810))
- Add `id:` prefix search to library to search by internal DB ID ([@MajorTanya](https://github.com/MajorTanya)) ([#1856](https://github.com/mihonapp/mihon/pull/1856))
- Add back option to disable unread chapter badge in library ([@AntsyLich](https://github.com/AntsyLich)) ([#1871](https://github.com/mihonapp/mihon/pull/1871))

### Changed
- Sliders UI ([@AntsyLich](https://github.com/AntsyLich)) ([#1840](https://github.com/mihonapp/mihon/pull/1840))
- Apply "Downloaded only" filter to all entries regardless of favourite status ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#1603](https://github.com/mihonapp/mihon/pull/1603))
- Ignore hidden files/folders for Local Source chapter list ([@BrutuZ](https://github.com/BrutuZ)) ([#1763](https://github.com/mihonapp/mihon/pull/1763))
- Migrate to newer Bangumi API ([@MajorTanya](https://github.com/MajorTanya)) ([#1748](https://github.com/mihonapp/mihon/pull/1748))
  - Now showing manga starting dates in search
  - Reduced request load by 2-4x in certain situations
- Bump default user agent ([@AntsyLich](https://github.com/AntsyLich)) ([#1833](https://github.com/mihonapp/mihon/pull/1833))
- Changed the label of chapter swipe settings and renamed the group to "Behavior" ([@AntsyLich](https://github.com/AntsyLich)) ([#1870](https://github.com/mihonapp/mihon/pull/1870))

### Fixed
- Fix MAL `main_picture` nullability breaking search if a result doesn't have a cover set ([@MajorTanya](https://github.com/MajorTanya)) ([#1618](https://github.com/mihonapp/mihon/pull/1618))
- Fix Bangumi and MAL tracking 401 errors due to Mihon sending expired credentials ([@MajorTanya](https://github.com/MajorTanya)) ([#1681](https://github.com/mihonapp/mihon/pull/1681), [#1682](https://github.com/mihonapp/mihon/pull/1682))
- Fix certain Infinix, Xiaomi devices being unable to use any "Open link in browser" actions, including tracker setup ([@MajorTanya](https://github.com/MajorTanya)) ([#1684](https://github.com/mihonapp/mihon/pull/1684)) ([#1776](https://github.com/mihonapp/mihon/pull/1776))
- Fix App's preferences referencing deleted categories ([@cuong-tran](https://github.com/cuong-tran)) ([#1734](https://github.com/mihonapp/mihon/pull/1734))
- Fix backup/restore of category related preferences ([@cuong-tran](https://github.com/cuong-tran)) ([#1726](https://github.com/mihonapp/mihon/pull/1726))
- Fix WebView sending app's package name in `X-Requested-With` header, which led to sources blocking access ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#1812](https://github.com/mihonapp/mihon/pull/1812))
- Fix an issue where tracker reading progress is changed to a lower value ([@Animeboynz](https://github.com/Animeboynz)) ([#1795](https://github.com/mihonapp/mihon/pull/1795))
- Attempt to fix crash when migrating or removing entries from library ([@FlaminSarge](https://github.com/FlaminSarge)) ([#1828](https://github.com/mihonapp/mihon/pull/1828))

### Removed
- Remove alphabetical category sort option ([@AntsyLich](https://github.com/AntsyLich)) ([#1781](https://github.com/mihonapp/mihon/pull/1781))

### Other
- Add zoned "Current time" to debug info and include year & timezone in logcat output ([@MajorTanya](https://github.com/MajorTanya)) ([#1672](https://github.com/mihonapp/mihon/pull/1672))
- Add application package ID to debug info ([@MajorTanya](https://github.com/MajorTanya)) ([#1847](https://github.com/mihonapp/mihon/pull/1847))

## [v0.17.1] - 2024-12-06
### Changed
- Bump default user agent ([@AntsyLich](https://github.com/AntsyLich)) ([`76dcf90`](https://github.com/mihonapp/mihon/commit/76dcf903403d565056f44c66d965c1ea8affffc3))

### Improved
- Bangumi search now shows the score and summary of a search result ([@MajorTanya](https://github.com/MajorTanya)) ([#1396](https://github.com/mihonapp/mihon/pull/1396))
- Extension repo URLs are now auto-formatted ([@AntsyLich](https://github.com/AntsyLich), [@MajorTanya](https://github.com/MajorTanya)) ([`22d8aad`](https://github.com/mihonapp/mihon/commit/22d8aad598bea8f00f2831779e45a6645392ca0f))

### Fixed
- Fix "currentTab was used multiple times" ([@AntsyLich](https://github.com/AntsyLich)) ([`371c143`](https://github.com/mihonapp/mihon/commit/371c1432e218f6dcf129f05405dceb2cd351c647))
- Fix a rare crash when invoking "Mark previous as read" action ([@AntsyLich](https://github.com/AntsyLich)) ([`f508d10`](https://github.com/mihonapp/mihon/commit/f508d10ad13560d7316df8642bc93fe66c05b9a8))
- Fix long strip images not loading in some old devices ([@AntsyLich](https://github.com/AntsyLich)) ([`06efc3b`](https://github.com/mihonapp/mihon/commit/06efc3b25c5af51f42448af27a269ee459d9093d))
  - Switch to hardware bitmap in reader only if device can handle it ([@AntsyLich](https://github.com/AntsyLich)) ([`e6d96bd`](https://github.com/mihonapp/mihon/commit/e6d96bd348ea5d18a005d6465222ad5f5123103e))
  - Add option to lower the threshold for hardware bitmaps ([@AntsyLich](https://github.com/AntsyLich)) ([`dcddac5`](https://github.com/mihonapp/mihon/commit/dcddac5daaff3ec89c8507c35dc13d345ffdb6d7))
    - Improve hardware bitmap threshold option ([@AntsyLich](https://github.com/AntsyLich)) ([`d6dfd24`](https://github.com/mihonapp/mihon/commit/d6dfd24548eaa05a8c3e478068fe2e08f2ee4473))
  - Always use software bitmap on certain devices ([@MajorTanya](https://github.com/MajorTanya)) ([#1543](https://github.com/mihonapp/mihon/pull/1543))
- Fix crash after removing last category while it's active in library ([@cuong-tran](https://github.com/cuong-tran)) ([#1450](https://github.com/mihonapp/mihon/pull/1450))
- Fix reader transition color scheme in auto background mode ([@cuong-tran](https://github.com/cuong-tran)) ([#1487](https://github.com/mihonapp/mihon/pull/1487))
- Fix app update error notification disappearing ([@cuong-tran](https://github.com/cuong-tran)) ([#1476](https://github.com/mihonapp/mihon/pull/1476))
- Fix browser not opening in some cases in Honor devices ([@AntsyLich](https://github.com/AntsyLich), [@MajorTanya](https://github.com/MajorTanya)) ([#1520](https://github.com/mihonapp/mihon/pull/1520))

## [v0.17.0] - 2024-10-26
### Added
- Option to disable reader zoom out ([@Splintorien](https://github.com/Splintorien)) ([#302](https://github.com/mihonapp/mihon/pull/302))
- Source name and tracker urls to app generated `ComicInfo.xml` file ([@Shamicen](https://github.com/Shamicen)) ([#459](https://github.com/mihonapp/mihon/pull/459))
- Option to migrate in Duplicate entry dialog ([@sirlag](https://github.com/sirlag)) ([#492](https://github.com/mihonapp/mihon/pull/492))
- Upcoming screen to visualize expected update dates ([@sirlag](https://github.com/sirlag)) ([#420](https://github.com/mihonapp/mihon/pull/420))
  - Only show upcoming updates in the future ([@sirlag](https://github.com/sirlag)) ([#606](https://github.com/mihonapp/mihon/pull/606))
  - Add Quantity Badge to Upcoming Screen ([@Animeboynz](https://github.com/Animeboynz), [@AntsyLich](https://github.com/AntsyLich)) ([#1250](https://github.com/mihonapp/mihon/pull/1250))
- Crash screen error message to the top of the crash log generated from that screen ([@FooIbar](https://github.com/FooIbar)) ([#742](https://github.com/mihonapp/mihon/pull/742))
- Support for 7Zip and RAR5 archives ([@FooIbar](https://github.com/FooIbar)) ([#949](https://github.com/mihonapp/mihon/pull/949))
- Extra configuration options to e-ink page flashes ([@sirlag](https://github.com/sirlag)) ([#625](https://github.com/mihonapp/mihon/pull/625))
- 8-bit+ AVIF image support ([@WerctFourth](https://github.com/WerctFourth)) ([#971](https://github.com/mihonapp/mihon/pull/971))
- Smart update dialog message when no predicted released date exists ([@Animeboynz](https://github.com/Animeboynz)) ([#977](https://github.com/mihonapp/mihon/pull/977))
- Option to copy reader panel to clipboard ([@Animeboynz](https://github.com/Animeboynz)) ([#1003](https://github.com/mihonapp/mihon/pull/1003))
- Copy Tracker URL option to tracker sheet ([@mm12](https://github.com/mm12)) ([#1101](https://github.com/mihonapp/mihon/pull/1101))
- A button to exclude all scanlators in exclude scanlators dialog ([@AntsyLich](https://github.com/AntsyLich)) ([`84b2164`](https://github.com/mihonapp/mihon/commit/84b2164787a795f3fd757c325cbfb6ef660ac3a3))
- Open in browser option to reader menu ([@mm12](https://github.com/mm12)) ([#1110](https://github.com/mihonapp/mihon/pull/1110))
  - Reorder reader menu overflow items ([@AntsyLich](https://github.com/AntsyLich)) ([`788235f`](https://github.com/mihonapp/mihon/commit/788235feeca241228eac0561339dd07b5ea0b77d))
- Option to skip downloading duplicate read chapters ([@shabnix](https://github.com/shabnix)) ([#1125](https://github.com/mihonapp/mihon/pull/1125))
- Add confirmation dialog when adding repo via URI ([@Animeboynz](https://github.com/Animeboynz)) ([#1158](https://github.com/mihonapp/mihon/pull/1158))
- Add "show entry" action to download notifications ([@mm12](https://github.com/mm12), [@AntsyLich](https://github.com/AntsyLich)) ([#1159](https://github.com/mihonapp/mihon/pull/1159))
- Option to update trackers when chapter marked as read ([@Animeboynz](https://github.com/Animeboynz), [@AntsyLich](https://github.com/AntsyLich)) ([#1177](https://github.com/mihonapp/mihon/pull/1177), [#1365](https://github.com/mihonapp/mihon/pull/1365), [#1374](https://github.com/mihonapp/mihon/pull/1374))
- Toast to restart app when User-Agent is changed ([@NGB-Was-Taken](https://github.com/NGB-Was-Taken)) ([#1204](https://github.com/mihonapp/mihon/pull/1204))
- Added more profile compilation status (p) ([`c8bb78d`](https://github.com/mihonapp/mihon/commit/c8bb78d91afc2824baaca999f0095559c49d1306))
- Add option to opt out of Analytics and Crashlytics ([@Animeboynz](https://github.com/Animeboynz)) ([#1237](https://github.com/mihonapp/mihon/pull/1237))
  - Rework Firebase setup ([@AntsyLich](https://github.com/AntsyLich)) ([`15e3f28`](https://github.com/mihonapp/mihon/commit/15e3f28aa36bec3c31f212c572ab57ce960cc862))
- Added random library sort ([@jackhamilton](https://github.com/jackhamilton)) ([#1317](https://github.com/mihonapp/mihon/pull/1317))
  - Make sure random library sort is at the bottom ([@AntsyLich](https://github.com/AntsyLich)) ([`2e2c8d3`](https://github.com/mihonapp/mihon/commit/2e2c8d36c1e23bf274c7c19f1242e14b0c7afbc1))
- Confirmation dialog when removing privately installed extensions ([@Animeboynz](https://github.com/Animeboynz), [@AntsyLich](https://github.com/AntsyLich)) ([#1320](https://github.com/mihonapp/mihon/pull/1320))
- Option to backup non-library read entries ([@Animeboynz](https://github.com/Animeboynz), [@jobobby04](https://github.com/jobobby04), [@AntsyLich](https://github.com/AntsyLich)) ([#1324](https://github.com/mihonapp/mihon/pull/1324))

### Changed
- Read archive files from memory instead of temporarily extracting to internal storage ([@FooIbar](https://github.com/FooIbar)) ([#326](https://github.com/mihonapp/mihon/pull/326))
  - Fix dual page split ([@FooIbar](https://github.com/FooIbar)) ([#485](https://github.com/mihonapp/mihon/pull/485))
- Bump default user agent ([@AntsyLich](https://github.com/AntsyLich)) ([`8160b47`](https://github.com/mihonapp/mihon/commit/8160b47ff5fbbd9b32caeb462b5be881fabd3449))
- Wait for sources to be initialized before performing source related tasks ([@jobobby04](https://github.com/jobobby04)) ([`a08e03f`](https://github.com/mihonapp/mihon/commit/a08e03f5cbf3f4e6be1de35f97ef8ebb26a1210e))
- Duplicate entry dialog UI ([@sirlag](https://github.com/sirlag)) ([#492](https://github.com/mihonapp/mihon/pull/492))
- Extension trust system
  - Store extension repo details from `repo.json` in database ([@sirlag](https://github.com/sirlag)) ([#506](https://github.com/mihonapp/mihon/pull/506))
    - Fix extension repo migration not triggering ([@AntsyLich](https://github.com/AntsyLich)) ([`9672ea8`](https://github.com/mihonapp/mihon/commit/9672ea8b1b06f464800e310c96e060ead182f7ca))
    - Refactor the ExtensionRepoService to use DTOs ([@MajorTanya](https://github.com/MajorTanya)) ([#573](https://github.com/mihonapp/mihon/pull/573))
    - Fix extension repo name is used to construct URL instead of baseUrl ([@MajorTanya](https://github.com/MajorTanya)) ([#572](https://github.com/mihonapp/mihon/pull/572))
    - Fix crash with `TypeReference` issue when creating extension repo ([@AntsyLich](https://github.com/AntsyLich)) ([#574](https://github.com/mihonapp/mihon/pull/574), [`e020ae5`](https://github.com/mihonapp/mihon/commit/e020ae5ed558e80742ef0ad8bfa0f69af0959d5a))
      - Fix mishap in [`e020ae5`](https://github.com/mihonapp/mihon/commit/e020ae5ed558e80742ef0ad8bfa0f69af0959d5a) ([@AntsyLich](https://github.com/AntsyLich)) ([`6965e59`](https://github.com/mihonapp/mihon/commit/6965e59a643c67a2bf81b3c69ec70268e5da5797))
    - Backup and Restore ([@Animeboynz](https://github.com/Animeboynz)) ([#1057](https://github.com/mihonapp/mihon/pull/1057))
  - Trust extension by repo ([@AntsyLich](https://github.com/AntsyLich)) ([#570](https://github.com/mihonapp/mihon/pull/570))
- From M2 ripple to M3 ([@FooIbar](https://github.com/FooIbar)) ([#675](https://github.com/mihonapp/mihon/pull/675))
- Increased continue reading button size ([@AntsyLich](https://github.com/AntsyLich), [@Animeboynz](https://github.com/Animeboynz)) ([`e17f70f`](https://github.com/mihonapp/mihon/commit/e17f70f7226ea031fc1f962c9dfea3e404ba53ad))
- Global search "Has result" choice is now sticky ([@AntsyLich](https://github.com/AntsyLich)) ([`5a61ca5`](https://github.com/mihonapp/mihon/commit/5a61ca5535fe0d9e8e7bcb9e665ba2f9cb0cf649))
- Make category backup/restore not dependant on library backup ([@AntsyLich](https://github.com/AntsyLich)) ([`56fb4f6`](https://github.com/mihonapp/mihon/commit/56fb4f62a152e87a71892aa68c78cac51a2c8596))
- Rename backup restore error log file ([@AntsyLich](https://github.com/AntsyLich)) ([`2858ef8`](https://github.com/mihonapp/mihon/commit/2858ef835fec8d7278b1d0cad1b5664104d1e4b0))
- Keyboard type in add extension repo dialog ([@xbjfk](https://github.com/xbjfk)) ([#764](https://github.com/mihonapp/mihon/pull/764))
- Adjust collapse/open animation on manga description ([@AntsyLich](https://github.com/AntsyLich), [@ivaniskandar](https://github.com/ivaniskandar)) ([`1c16fc7`](https://github.com/mihonapp/mihon/commit/1c16fc79c2ac4c4be30308fed84ffb371dab5902))
- Kitsu domain to `kitsu.app` ([@MajorTanya](https://github.com/MajorTanya)) ([#1106](https://github.com/mihonapp/mihon/pull/1106))
- Respect privacy settings in extension update notification ([@Animeboynz](https://github.com/Animeboynz)) ([#1156](https://github.com/mihonapp/mihon/pull/1156))
- Hide keyboard when a Tracker SearchResultItem is clicked ([@Animeboynz](https://github.com/Animeboynz)) ([#1168](https://github.com/mihonapp/mihon/pull/1168))
- Enable 'Split Tall Images' by default ([@Smol-Ame](https://github.com/Smol-Ame)) ([#1185](https://github.com/mihonapp/mihon/pull/1185))
- Ignore "intent://" urls on webview ([@bapeey](https://github.com/bapeey)) ([#1193](https://github.com/mihonapp/mihon/pull/1193))
- Make reader chapter navigator slightly wider on small screens (p) ([#1202](https://github.com/mihonapp/mihon/pull/1202))
- Re-enable fetching chapters list for entries with licenced status ([@Animeboynz](https://github.com/Animeboynz)) ([#1230](https://github.com/mihonapp/mihon/pull/1230))
- Change casing for Extention Repos String ([@Animeboynz](https://github.com/Animeboynz)) ([#1248](https://github.com/mihonapp/mihon/pull/1248))
- Retain remote last chapter read if it's higher than the local one for EnhancedTracker ([@brewkunz](https://github.com/brewkunz)) ([#1301](https://github.com/mihonapp/mihon/pull/1301))
- Adjust expandable fab animation (p) ([`eb6092b`](https://github.com/mihonapp/mihon/commit/eb6092bd0cfa09694985a8bafdd8bbf2815190a1))
- "Invalidate downloads index" to "Reindex downloads" ([@AntsyLich](https://github.com/AntsyLich)) ([`d2afbfe`](https://github.com/mihonapp/mihon/commit/d2afbfe4ede283076aae40633c79c3f90b4390e7))

### Improved
- Reader performance
  - Avoid unnecessary copying when processing reader image ([@FooIbar](https://github.com/FooIbar)) ([#691](https://github.com/mihonapp/mihon/pull/691))
  - Significantly improve performance when loading extremely long images in long strip mode ([@FooIbar](https://github.com/FooIbar)) ([#692](https://github.com/mihonapp/mihon/pull/692))
  - Use `Bitmap.Config.HARDWARE` if possible to improve image loading speed ([@wwww-wwww](https://github.com/wwww-wwww)) ([#687](https://github.com/mihonapp/mihon/pull/687))
  - Improve preloading in long strip mode ([@FooIbar](https://github.com/FooIbar)) ([#1076](https://github.com/mihonapp/mihon/pull/1076))
- Performance when looking up specific files ([@raxod502](https://github.com/raxod502)) ([#728](https://github.com/mihonapp/mihon/pull/728))
- Chapter number parsing ([@Naputt1](https://github.com/Naputt1)) ([`6a80305`](https://github.com/mihonapp/mihon/commit/6a80305d6c572da6c08c0c69f5c25ff26ecf7383))
- Error message on restoring if backup decoding fails ([@vetleledaal](https://github.com/vetleledaal)) ([#1056](https://github.com/mihonapp/mihon/pull/1056))

### Removed
- Legacy download folder names no longer supported ([@AntsyLich](https://github.com/AntsyLich)) ([`e55e5f6`](https://github.com/mihonapp/mihon/commit/e55e5f6f64f872475d370d6ce0c186e2601776e4))
- Remove legacy broken source and history backup ([@AntsyLich](https://github.com/AntsyLich)) ([`518abf0`](https://github.com/mihonapp/mihon/commit/518abf032ccb9bb45d197927be2a5faca4167d29))
- Remove more unnecessary permissions from Firebase dependency ([@AntsyLich](https://github.com/AntsyLich)) ([`02af9b1`](https://github.com/mihonapp/mihon/commit/02af9b1acf9f590d29560bc3fc90d206e8e6e1af))
  - Fix mishap in `02af9b1` ([@AntsyLich](https://github.com/AntsyLich)) ([`f22767d`](https://github.com/mihonapp/mihon/commit/f22767d863a0fa001f93f24092cd5ade87350502))

### Fixed
- Extracting `ComicInfo.xml` from local source archives ([@FooIbar](https://github.com/FooIbar)) ([#325](https://github.com/mihonapp/mihon/pull/325))
- Chapter download indicator ([@ivaniskandar](https://github.com/ivaniskandar)) ([`d8b9a9f`](https://github.com/mihonapp/mihon/commit/d8b9a9f593911569ff2bceb49b4f020978d0d2e1))
- Issues with shizuku in a multi user setup ([@Redjard](https://github.com/Redjard)) ([#494](https://github.com/mihonapp/mihon/pull/494))
- Fix reader page image not being decoded until it's visible ([@FooIbar](https://github.com/FooIbar)) ([#563](https://github.com/mihonapp/mihon/pull/563))
- Reader chapter progress slider visuals ([@FooIbar](https://github.com/FooIbar)) ([#674](https://github.com/mihonapp/mihon/pull/674))
- Extension being marked as not installed instead of untrusted after updating with private installer ([@AntsyLich](https://github.com/AntsyLich)) ([`2114514`](https://github.com/mihonapp/mihon/commit/21145144cdf550aa775047603e06e261951ebc42))
- Extension update counter not updating due to extension being marked as untrusted ([@AntsyLich](https://github.com/AntsyLich)) ([`2114514`](https://github.com/mihonapp/mihon/commit/21145144cdf550aa775047603e06e261951ebc42))
- `Key "extension-XXX-YYY" was already used` crash ([@AntsyLich](https://github.com/AntsyLich)) ([`2114514`](https://github.com/mihonapp/mihon/commit/21145144cdf550aa775047603e06e261951ebc42))
- Navigation layout tap zones shifting after zooming out in webtoon readers ([@FooIbar](https://github.com/FooIbar)) ([#767](https://github.com/mihonapp/mihon/pull/767))
- Some extension not loading due to missing classes ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#783](https://github.com/mihonapp/mihon/pull/783))
- Theme colors in accordance to upstream changes ([@CrepeTF](https://github.com/CrepeTF), [@AntsyLich](https://github.com/AntsyLich)) ([#766](https://github.com/mihonapp/mihon/pull/766), [#963](https://github.com/mihonapp/mihon/pull/963), [#976](https://github.com/mihonapp/mihon/pull/976), [9a34ace](https://github.com/mihonapp/mihon/commit/9a34ace09c66274e6c2b3f9446058a0fa99d4bd0))
- Crash when requesting folder access on non-conforming devices ([@mainrs](https://github.com/mainrs)) ([#726](https://github.com/mihonapp/mihon/pull/726))
- Fix unexpected skips in strong skipping mode ([@FooIbar](https://github.com/FooIbar)) ([#940](https://github.com/mihonapp/mihon/pull/940))
- Bugged color for Date/Scanlator in chapter list for read chapters ([@ivaniskandar](https://github.com/ivaniskandar)) ([`15d9992`](https://github.com/mihonapp/mihon/commit/15d999229fcce865001d5fa77d0163e6e80e38db))
- Categories having same `order` after restoring backup ([@Cologler](https://github.com/Cologler)) ([`119bcbf`](https://github.com/mihonapp/mihon/commit/119bcbf8ed2415664922ea77fadf0da1165d1732))
- Filter by "Tracking" temporarily stuck after signing out of tracker ([@AntsyLich](https://github.com/AntsyLich)) ([#987](https://github.com/mihonapp/mihon/pull/987))
  - Fix login prompts despite being logged in to trackers in Manga screen ([@AntsyLich](https://github.com/AntsyLich)) ([`cbcd8bd`](https://github.com/mihonapp/mihon/commit/cbcd8bd6682023f728568f2b44da26124618aed7))
- JXL image downloading and loading ([@FooIbar](https://github.com/FooIbar)) ([#993](https://github.com/mihonapp/mihon/pull/993))
- Crash when using `%` in category name ([@Animeboynz](https://github.com/Animeboynz), [@FooIbar](https://github.com/FooIbar)) ([#1030](https://github.com/mihonapp/mihon/pull/1030))
- Fix item disappearing when fast scrolling ([@cuong-tran](https://github.com/cuong-tran)) ([#1035](https://github.com/mihonapp/mihon/pull/1035))
- Library is backed up while being disabled ([@AntsyLich](https://github.com/AntsyLich)) ([`56fb4f6`](https://github.com/mihonapp/mihon/commit/56fb4f62a152e87a71892aa68c78cac51a2c8596))
- Crash on list with only sticky header ([@cuong-tran](https://github.com/cuong-tran)) ([#1083](https://github.com/mihonapp/mihon/pull/1083))
- Crash when trying to clear cookies of some source ([@FooIbar](https://github.com/FooIbar)) ([#1084](https://github.com/mihonapp/mihon/pull/1084))
- MAL search results not showing start dates ([@MajorTanya](https://github.com/MajorTanya)) ([#1098](https://github.com/mihonapp/mihon/pull/1098))
- Android SDK 35 API collision ([@AntsyLich](https://github.com/AntsyLich)) ([`fdb9617`](https://github.com/mihonapp/mihon/commit/fdb96179c6373eb0a8e7d6daea671a315d5ce5f0))
- Manga next update calculation when considering custom fetch interval ([@cuong-tran](https://github.com/cuong-tran)) ([#1206](https://github.com/mihonapp/mihon/pull/1206))
- WheelPicker Manual Input ([@Animeboynz](https://github.com/Animeboynz)) ([#1209](https://github.com/mihonapp/mihon/pull/1209))
- EnhancedTracker not auto binding when adding manga to library ([@brewkunz](https://github.com/brewkunz)) ([#1298](https://github.com/mihonapp/mihon/pull/1298))
- Step count in settings slider ([@abdurisaq](https://github.com/abdurisaq)) ([#1356](https://github.com/mihonapp/mihon/pull/1356))
- Freezing in some screens due to blocking call ([@cuong-tran](https://github.com/cuong-tran)) ([#1364](https://github.com/mihonapp/mihon/pull/1364))
- Crash when removing non-existent tracked entry from tracker ([@cuong-tran](https://github.com/cuong-tran)) ([#1380](https://github.com/mihonapp/mihon/pull/1380))

### Other
- Code cleanup
  - Minor refactor of theming when expressions ([@MajorTanya](https://github.com/MajorTanya)) ([#396](https://github.com/mihonapp/mihon/pull/396))
  - Inside `WorkerInfoScreen` ([@AntsyLich](https://github.com/AntsyLich)) ([`5aec8f8`](https://github.com/mihonapp/mihon/commit/5aec8f8018236a38106483da08f9cbc28261ac9b))
  - Inside `ChapterDownloadIndicator`, `MangaChapterListItem` ([@AntsyLich](https://github.com/AntsyLich)) ([`b7e091d`](https://github.com/mihonapp/mihon/commit/b7e091d5d039e00cababc7daf555280df6cf9c03))
  - MangaCoverFetcher ([@ivaniskandar](https://github.com/ivaniskandar)) ([`1365695`](https://github.com/mihonapp/mihon/commit/13656959ae0606736f6ca9eb62699dc23e467c2f))
- Cleanup `LibraryScreenModel` `LibraryMap.applySort` and some more ([@AntsyLich](https://github.com/AntsyLich)) ([`2beb89d`](https://github.com/mihonapp/mihon/commit/2beb89d53163a6d288f8acdebe0f5d26fea8ab3e))
- Address `overridePendingTransition` deprecation ([@MajorTanya](https://github.com/MajorTanya)) ([#410](https://github.com/mihonapp/mihon/pull/410))
- Prioritize extension classes and files over app ([@beer-psi](https://github.com/beer-psi)) ([#433](https://github.com/mihonapp/mihon/pull/433))
- Use compose pager implementation ([@ivaniskandar](https://github.com/ivaniskandar)) ([`84984ef`](https://github.com/mihonapp/mihon/commit/84984ef7e1d7242924120cd2f171cb9dd75bc916))
- Switch to coil3 from coil2 ([@ivaniskandar](https://github.com/ivaniskandar)) ([`f72b6e4`](https://github.com/mihonapp/mihon/commit/f72b6e4d7c1f2f93d705402e4d80c94160bef54d))
  - Fix GIF not playing ([@jobobby04](https://github.com/jobobby04)) ([`59bedb3`](https://github.com/mihonapp/mihon/commit/59bedb33ff59ad5db1df2e93567a2266fb63eacc))
- Accommodate db for sync support ([@kaiserbh](https://github.com/kaiserbh)) ([#450](https://github.com/mihonapp/mihon/pull/450))
- Fix webtoon last visible item position calculation ([@FooIbar](https://github.com/FooIbar)) ([#562](https://github.com/mihonapp/mihon/pull/562))
- Migrate from `com.google.accompanist:accompanist-webview` to `io.github.kevinnzou:compose-webview` ([@sirlag](https://github.com/sirlag)) ([#569](https://github.com/mihonapp/mihon/pull/569))
- Rewrite migrations ([@ghostbear](https://github.com/ghostbear)) ([#577](https://github.com/mihonapp/mihon/pull/577))
  - Further improve migration ([@ghostbear](https://github.com/ghostbear)) ([#588](https://github.com/mihonapp/mihon/pull/588))
  - Fix migrations not running ([@ghostbear](https://github.com/ghostbear)) ([#604](https://github.com/mihonapp/mihon/pull/604))
  - Fix MigratorTest after updating to Kotlin 2 ([@cuong-tran](https://github.com/cuong-tran)) ([#896](https://github.com/mihonapp/mihon/pull/896))
  - Add MigratorTest to build script ([@cuong-tran](https://github.com/cuong-tran)) ([#896](https://github.com/mihonapp/mihon/pull/896))
  - Fix UI freeze after migration ([@AntsyLich](https://github.com/AntsyLich)) ([`3f1d28c`](https://github.com/mihonapp/mihon/commit/3f1d28c3833e6b868152149ed02b3fb8c54eccef))
  - Fix some migrations never running ([@MajorTanya](https://github.com/MajorTanya), [@AntsyLich](https://github.com/AntsyLich)) ([#1114](https://github.com/mihonapp/mihon/pull/1114))
- Add ProGuard rule to keep `mihon` namespace classes ([@MajorTanya](https://github.com/MajorTanya)) ([#605](https://github.com/mihonapp/mihon/pull/605))
- Use gradle plugins to share build configuration instead of subprojects ([@AntsyLich](https://github.com/AntsyLich)) ([`e448e40`](https://github.com/mihonapp/mihon/commit/e448e40406e8d9916120a278e42829a6f1b25a7a))
- Remove dependency on compose material 2 components ([@AntsyLich](https://github.com/AntsyLich)) ([`fb94230`](https://github.com/mihonapp/mihon/commit/fb9423028eb017c110cb805f2d0601e5b02e50f9))
- Upload PR build artifacts to GitHub ([@FooIbar](https://github.com/FooIbar)) ([#941](https://github.com/mihonapp/mihon/pull/941))
- Refactor archive support with libarchive ([@FooIbar](https://github.com/FooIbar)) ([#949](https://github.com/mihonapp/mihon/pull/949))
  - Add safeguard to prevent ArchiveInputStream from being closed twice ([@null2264](https://github.com/null2264)) ([#967](https://github.com/mihonapp/mihon/pull/967))
  - Move archive related code to :core:archive ([@AntsyLich](https://github.com/AntsyLich)) ([`bd7b354`](https://github.com/mihonapp/mihon/commit/bd7b35419861df6d426d6ec0a188391910d0f615))
- Replace detekt with ktlint via spotless ([@AntsyLich](https://github.com/AntsyLich)) ([#1130](https://github.com/mihonapp/mihon/pull/1130), [#1136](https://github.com/mihonapp/mihon/pull/1136), [#1138](https://github.com/mihonapp/mihon/pull/1138))
  - Refrain from running spotless on weblate files ([@AntsyLich](https://github.com/AntsyLich)) ([`32d2c2a`](https://github.com/mihonapp/mihon/commit/32d2c2ac1bc224cbda2f09a4023d7d120ea0e954))
- Use feature flags in compose compiler plugin ([@AntsyLich](https://github.com/AntsyLich)) ([`8f9a325`](https://github.com/mihonapp/mihon/commit/8f9a325895bb7b94c2ec92dd969094fc30b3b5e2))
- PagerPageHolder: lazy init loading indicator ([@AntsyLich](https://github.com/AntsyLich), [@ivaniskandar](https://github.com/ivaniskandar)) ([`a45eb5e`](https://github.com/mihonapp/mihon/commit/a45eb5e5288159dbbbbb5f92140ce0dd32a8f3ab))
- Collect MangaScreen state with lifecycle ([@AntsyLich](https://github.com/AntsyLich), [@ivaniskandar](https://github.com/ivaniskandar)) ([`03eb756`](https://github.com/mihonapp/mihon/commit/03eb756ecba0692d88d3a76254afc4c157fa225b))
- Add stable marker to Manga data class ([@AntsyLich](https://github.com/AntsyLich), [@ivaniskandar](https://github.com/ivaniskandar)) ([`03eb756`](https://github.com/mihonapp/mihon/commit/03eb756ecba0692d88d3a76254afc4c157fa225b))
- Use DTOs to parse tracking API responses ([@MajorTanya](https://github.com/MajorTanya)) ([#1103](https://github.com/mihonapp/mihon/pull/1103))
  - Fix Kitsu ratingTwenty being typed as String ([@MajorTanya](https://github.com/MajorTanya)) ([#1191](https://github.com/mihonapp/mihon/pull/1191))
  - Fix Kitsu `synopsis` nullability ([@MajorTanya](https://github.com/MajorTanya)) ([#1233](https://github.com/mihonapp/mihon/pull/1233))
  - Fix AniList `ALSearchItem.status` nullibility ([@Secozzi](https://github.com/Secozzi)) ([#1297](https://github.com/mihonapp/mihon/pull/1297))
- Migrate some classpaths to gradle plugins ([@AntsyLich](https://github.com/AntsyLich)) ([`fc1c804`](https://github.com/mihonapp/mihon/commit/fc1c804bfda1d76c0399bbb6214e75b3def951cc))
- Add crashlytics to standard builds ([@AntsyLich](https://github.com/AntsyLich)) ([`3c611b9`](https://github.com/mihonapp/mihon/commit/3c611b95fb79e5ac972019b76c7b24f46a3087fd))
- Switch to stable compose ([@AntsyLich](https://github.com/AntsyLich)) ([`2baffa6`](https://github.com/mihonapp/mihon/commit/2baffa62cade1abd978d5fd03151b47fc87fd31e))
- Switch from inorichi injekt to kohesive Injekt ([@AntsyLich](https://github.com/AntsyLich)) ([#1205](https://github.com/mihonapp/mihon/pull/1205))
  - Use custom injekt register with inorichi patch ([@AntsyLich](https://github.com/AntsyLich)) ([`83fd474`](https://github.com/mihonapp/mihon/commit/83fd4746eda1b99f35292b0c2211e606a421b3eb))
- Use TextFieldState in BasicTextField where applicable (p) ([#1201](https://github.com/mihonapp/mihon/pull/1201))
- Bump NDK version ([@AntsyLich](https://github.com/AntsyLich)) ([#1203](https://github.com/mihonapp/mihon/pull/1203))
- Move firebase permission removal to standard flavor ([@AntsyLich](https://github.com/AntsyLich)) ([`be671b4`](https://github.com/mihonapp/mihon/commit/be671b42cefd70180644e01bb065a18cb7701bf9))
- Adjust distinct checker in WidgetManager and run on default dispatcher (p) ([`9b8ab6a`](https://github.com/mihonapp/mihon/commit/9b8ab6acc25a5f99c9c5eebf9cc250975931c57c))
- Update resources exclusion rules (p) ([`481cfed`](https://github.com/mihonapp/mihon/commit/481cfedf08576cecfbb35616837bd8f627d8f959))
- Bump compile sdk to 35 (p) ([`37419cd`](https://github.com/mihonapp/mihon/commit/37419cdc26c2b5c4f8583fc2ba439b08fab42856))
- ChapterNavigator: dispatch page change only when needed (p) ([`f84d9a0`](https://github.com/mihonapp/mihon/commit/f84d9a08b4af768b1e9920c43cc445c86f5427fc))
- Remove usage of deprecated accompanist SystemUiController ([@AntsyLich](https://github.com/AntsyLich)) ([`2ba3f06`](https://github.com/mihonapp/mihon/commit/2ba3f0612c08c7021fed2f6d96cd538da2f34a13))
- Run PR check when base strings are changed ([@AntsyLich](https://github.com/AntsyLich)) ([`4051f18`](https://github.com/mihonapp/mihon/commit/4051f180a2e36e8a2cde6c55f0bea7952fdc4704))
  - Fix PR build check ([@AntsyLich](https://github.com/AntsyLich)) ([`9503082`](https://github.com/mihonapp/mihon/commit/9503082d44b5bd868ee1bfc42741dc978d1d9047))
- Cleanup .gitignore files ([@AntsyLich](https://github.com/AntsyLich)) ([`afa5002`](https://github.com/mihonapp/mihon/commit/afa50029882655af8d5eea40aed7644fce4564d8))
- Pass uncaught exception to default handler in GlobalExceptionHandler (so it's reported to crashlytics) ([@AntsyLich](https://github.com/AntsyLich)) ([`f3a2f56`](https://github.com/mihonapp/mihon/commit/f3a2f566c8a09ab862758ae69b43da2a2cd8f1db))

## [v0.16.5] - 2024-04-09
### Added
- Relative date for up to a week in the future ([@sirlag](https://github.com/sirlag)) ([#415](https://github.com/mihonapp/mihon/pull/415))
- Advance setting to install custom color profiles ([@wwww-wwww](https://github.com/wwww-wwww)) ([#523](https://github.com/mihonapp/mihon/pull/523))

### Changed
- Permanently enable 32-bit color mode ([@wwww-wwww](https://github.com/wwww-wwww)) ([#523](https://github.com/mihonapp/mihon/pull/523))

### Fixed
- Wrong dates in Updates and History tab due to time zone issues ([@sirlag](https://github.com/sirlag)) ([#402](https://github.com/mihonapp/mihon/pull/402))
  - Fix extra date header introduced by parent PR ([@sirlag](https://github.com/sirlag)) ([#415](https://github.com/mihonapp/mihon/pull/415))
  - Fix build time in about screen displayed in UTC ([@AntsyLich](https://github.com/AntsyLich)) ([`aed53d3`](https://github.com/mihonapp/mihon/commit/aed53d3bdc85ce0e899fbb90b9f9cad0f1b86480))
- App infinitely retries tracker update instead of failing after 3 tries ([@MajorTanya](https://github.com/MajorTanya)) ([#411](https://github.com/mihonapp/mihon/pull/411))
- Crash on Pixel devices (was introduced due to compose update) ([@AntsyLich](https://github.com/AntsyLich)) ([`ab06720`](https://github.com/mihonapp/mihon/commit/ab067209661eceefc04c65f6bdbfcaa8a1264651))
- Crash when opening some heif/heic images ([@az4521](https://github.com/az4521)) ([#466](https://github.com/mihonapp/mihon/pull/466))
- Crash when putting app in background while track date selection dialog is open ([@ivaniskandar](https://github.com/ivaniskandar)) ([`c348fac`](https://github.com/mihonapp/mihon/commit/c348fac78fac479fb123bd617c01c78b9ca851d5))
- Dates for saved images not following the specification (fixes date issue mainly on Samsung devices) ([@MajorTanya](https://github.com/MajorTanya)) ([#552](https://github.com/mihonapp/mihon/pull/552))
- Colors getting distorted when opening CMYK jpeg images ([@wwww-wwww](https://github.com/wwww-wwww)) ([#523](https://github.com/mihonapp/mihon/pull/523))

## [v0.16.4] - 2024-02-27
### Changed
- Don't include custom user agent for MAL (circumvents MAL block) ([@AntsyLich](https://github.com/AntsyLich)) ([`085ad8d`](https://github.com/mihonapp/mihon/commit/085ad8d44637c375a8ed24aba3a6f75f5b0cc9ee))

## [v0.16.3] - 2024-01-30
### Added
- Copy extension debug info when clicking logo or name in the extension details screen ([@MajorTanya](https://github.com/MajorTanya)) ([#271](https://github.com/mihonapp/mihon/pull/271))

### Changed
- Hide display cutoff setting in reader settings sheet if fullscreen is disabled ([@Riztard](https://github.com/Riztard)) ([#241](https://github.com/mihonapp/mihon/pull/241))
- Library update error filename to `mihon_update_errors.txt` from `tachiyomi_update_errors.txt` ([@mjishnu](https://github.com/mjishnu)) ([#253](https://github.com/mihonapp/mihon/pull/253))

### Fixed
- Bottom sheet UI issues on non-tablet devices ([@theolm](https://github.com/theolm)) ([#182](https://github.com/mihonapp/mihon/pull/182))
- Crash when switching screen while a list is scrolling ([@theolm](https://github.com/theolm)) ([#272](https://github.com/mihonapp/mihon/pull/272))
- Newly installed extensions not being recognized by Mihon ([@AwkwardPeak7](https://github.com/AwkwardPeak7)) ([#275](https://github.com/mihonapp/mihon/pull/275))
- Failing to refresh MAL token being inferred as token expiration ([@AntsyLich](https://github.com/AntsyLich)) ([`0f4de03`](https://github.com/mihonapp/mihon/commit/0f4de03d7a77b52490dc9a95e96a308b93b26e4f))

### Other
- Add `detekt` (kotlin code analyzer) to the project ([@theolm](https://github.com/theolm)) ([#216](https://github.com/mihonapp/mihon/pull/216))

## [v0.16.2] - 2024-01-28
### Changed
- Backup now contains scanlator filter of a series ([@jobobby04](https://github.com/jobobby04)) ([#166](https://github.com/mihonapp/mihon/pull/166))
- App icon scaling ([@AntsyLich](https://github.com/AntsyLich)) ([`26815c7`](https://github.com/mihonapp/mihon/commit/26815c7356111394665467c1e81255ac9ee33c1a))
- Tracker OAuth client to Mihon's (fixes login issue for Shikimori tracker) ([@AntsyLich](https://github.com/AntsyLich)) ([`e3f33e2`](https://github.com/mihonapp/mihon/commit/e3f33e24f5e928ac8a85d1f500fd42d4715fc6b5))
- Tracker user agents ([@AntsyLich](https://github.com/AntsyLich), [@kitsumed](https://github.com/kitsumed)) ([`e3f33e2`](https://github.com/mihonapp/mihon/commit/e3f33e24f5e928ac8a85d1f500fd42d4715fc6b5))
- Crash log filename to `mihon_crash_logs.txt` from `tachiyomi_crash_logs.txt` ([@MajorTanya](https://github.com/MajorTanya)) ([#234](https://github.com/mihonapp/mihon/pull/234))
- Don't try to refresh MAL token after refresh token expires ([@AntsyLich](https://github.com/AntsyLich)) ([`32188f9`](https://github.com/mihonapp/mihon/commit/32188f9f65009a18250674ef1bd6e57d351c1fba))

### Fixed
- "Flash screen on page change" making the screen full black ([@AntsyLich](https://github.com/AntsyLich)) ([`38d6ab8`](https://github.com/mihonapp/mihon/commit/38d6ab80ce868707829dbc81de4170afe3c2f2a5))
- Faulty MangaUpdates score in database ([@AntsyLich](https://github.com/AntsyLich)) ([`a024218`](https://github.com/mihonapp/mihon/commit/a024218410953a389b8af4880fa7ae6cc30124a2))
- Updating extension not reflecting correctly ([@AntsyLich](https://github.com/AntsyLich)) ([`cb06898`](https://github.com/mihonapp/mihon/commit/cb068984303f811692531bf6f14902ae118d8ac7))
- Inconsistent button height in "Data and storage" for some languages ([@theolm](https://github.com/theolm)) ([#202](https://github.com/mihonapp/mihon/pull/202))
- Chapter not being marked as read locally when refreshing Enhanced Trackers ([@Secozzi](https://github.com/Secozzi)) ([#219](https://github.com/mihonapp/mihon/pull/219))

### Other
- Make `last_modified_at` field in database be `0` on insert ([@kaiserbh](https://github.com/kaiserbh)) ([#113](https://github.com/mihonapp/mihon/pull/113))
- Remove usage of `.not()` where possible in code ([@AntsyLich](https://github.com/AntsyLich)) ([`3940740`](https://github.com/mihonapp/mihon/commit/39407407f282dbb7fa972b12053c26b3e3bd66d8))
- Use type-safe project accessors ([@theolm](https://github.com/theolm)) ([#194](https://github.com/mihonapp/mihon/pull/194))
- Legacy tracker model properties now has the same type as the domain ones ([@AntsyLich](https://github.com/AntsyLich)) ([#245](https://github.com/mihonapp/mihon/pull/245))

## [v0.16.1] - 2024-01-18
### Changed
- Branding to Mihon (for references we missed) ([@AntsyLich](https://github.com/AntsyLich)) ([`6539406`](https://github.com/mihonapp/mihon/commit/653940613d661eb371aab3b3c3a8181e4e308c43))
- Preview builds are now called Beta builds ([@AntsyLich](https://github.com/AntsyLich)) ([`3c3a1cd`](https://github.com/mihonapp/mihon/commit/3c3a1cd448ab1f653ddd12b2afe0cba38968d1b9))

### Fixed
- App icon not following the [specification](https://developer.android.com/develop/ui/views/launch/icon_design_adaptive) ([@AntsyLich](https://github.com/AntsyLich)) ([`1849715`](https://github.com/mihonapp/mihon/commit/18497154183356bb0d469b27827f9f7d6b7a3130))
- MangaUpdates default score being set to -1.0 ([@AntsyLich](https://github.com/AntsyLich)) ([`99fd273`](https://github.com/mihonapp/mihon/commit/99fd2731f5d9d374700e89fa67d4d5bf611bbafa))

## [v0.16.0] - 2024-01-16
### Changed
- Branding to Mihon ([@AntsyLich](https://github.com/AntsyLich))
- Minimum supported Android version to 8 ([@AntsyLich](https://github.com/AntsyLich)) ([`dfb3091`](https://github.com/mihonapp/mihon/commit/dfb3091e380dda3e9bfb64bf5c9a685cf3a03d0e))

[unreleased]: https://github.com/mihonapp/mihon/compare/v0.21.3...main
[v0.21.3]: https://github.com/mihonapp/mihon/compare/v0.21.2...v0.21.3
[v0.21.2]: https://github.com/mihonapp/mihon/compare/v0.21.1...v0.21.2
[v0.21.1]: https://github.com/mihonapp/mihon/compare/v0.21.0...v0.21.1
[v0.21.0]: https://github.com/mihonapp/mihon/compare/v0.20.4...v0.21.0
[v0.20.4]: https://github.com/mihonapp/mihon/compare/v0.20.3...v0.20.4
[v0.20.3]: https://github.com/mihonapp/mihon/compare/v0.20.2...v0.20.3
[v0.20.2]: https://github.com/mihonapp/mihon/compare/v0.20.1...v0.20.2
[v0.20.1]: https://github.com/mihonapp/mihon/compare/v0.20.0...v0.20.1
[v0.20.0]: https://github.com/mihonapp/mihon/compare/v0.19.9...v0.20.0
[v0.19.9]: https://github.com/mihonapp/mihon/compare/v0.19.8...v0.19.9
[v0.19.8]: https://github.com/mihonapp/mihon/compare/v0.19.7...v0.19.8
[v0.19.7]: https://github.com/mihonapp/mihon/compare/v0.19.6...v0.19.7
[v0.19.6]: https://github.com/mihonapp/mihon/compare/v0.19.5...v0.19.6
[v0.19.5]: https://github.com/mihonapp/mihon/compare/v0.19.4...v0.19.5
[v0.19.4]: https://github.com/mihonapp/mihon/compare/v0.19.3...v0.19.4
[v0.19.3]: https://github.com/mihonapp/mihon/compare/v0.19.2...v0.19.3
[v0.19.2]: https://github.com/mihonapp/mihon/compare/v0.19.1...v0.19.2
[v0.19.1]: https://github.com/mihonapp/mihon/compare/v0.19.0...v0.19.1
[v0.19.0]: https://github.com/mihonapp/mihon/compare/v0.18.0...v0.19.0
[v0.18.0]: https://github.com/mihonapp/mihon/compare/v0.17.1...v0.18.0
[v0.17.1]: https://github.com/mihonapp/mihon/compare/v0.17.0...v0.17.1
[v0.17.0]: https://github.com/mihonapp/mihon/compare/v0.16.5...v0.17.0
[v0.16.5]: https://github.com/mihonapp/mihon/compare/v0.16.4...v0.16.5
[v0.16.4]: https://github.com/mihonapp/mihon/compare/v0.16.3...v0.16.4
[v0.16.3]: https://github.com/mihonapp/mihon/compare/v0.16.2...v0.16.3
[v0.16.2]: https://github.com/mihonapp/mihon/compare/v0.16.1...v0.16.2
[v0.16.1]: https://github.com/mihonapp/mihon/compare/v0.16.0...v0.16.1
[v0.16.0]: https://github.com/mihonapp/mihon/compare/a9c7cbf...v0.16.0

## Mihon Fix

### Fijado
- Fallo E: el visor EXPERIMENTAL WebGPU crasheaba (ValidationException) con contenido
  más alto/ancho que el límite de textura de la GPU (p.ej. tiras webtoon 800×50000 vs
  límite 16384). Ahora se trocea en teselas ordenadas dentro del límite real del
  dispositivo, sin escalar ni perder calidad, en modo continuo y paginado (rama
  `fix/fallo-e-textura`, T-E del PROMPT 9; informe en
  `docs/INFORME_FALLO_E_TEXTURA.md`).

### Other
- Rename del repositorio: `kayb28/mihon` → `kayb28/mihonfix` + identidad visual
  «MihonFix»: app_name «Mihon Fix», icono adaptativo con fondo tinta `#12141A` y glifo
  ámbar `#E8B54A` (mismos trazados, sin rediseño), banner README. Sin cambios de
  applicationId/versión/firma (rama `docs/rebrand-mihonfix`, T-REB del PROMPT 9-ADD-2).
