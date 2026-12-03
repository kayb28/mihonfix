# INFORME_EXPLORACION_FORKS — Código de otras versiones de Mihon y Tachiyomi: catálogo comparativo

> **SNAPSHOT CONGELADO** (reglas del sistema documental compactado): se publica una vez; correcciones futuras = nota fechada en append. Todo lo citado fue verificado sobre clones shallow de solo lectura (2026-12-02) fuera del repo: `tachiyomiJ2k` @ `b83defe` (master, 2026-09-20), `yokai` @ `843a59b` (master, 2026-09-28), `TachiyomiSY` @ `5c77cad` (master, 2026-11-14), `aniyomi` @ `9741444` (main, 2026-09-14); más la historia local del propio fork (8841 commits; inicial `b69510e97`, 2015-09-24) y consultas a la API de GitHub del 2026-12-02. MihonFix = `main` `e3b95ff78` (mihon v0.21.3 + adiciones propias del fork; release instalable vigente: `v0.21.3-fork.43`). Lo no verificable en este entorno se marca **[NO VERIFICADO AQUÍ]**.
>
> **Método**: una exploración dedicada de solo lectura por clon (J2K/Yokai/SY) + dives propios (Tachiyomi histórico en el git local, SIN red; Aniyomi en lectura breve por diseño de la orden). Anclas marcadas ✓ = re-verificadas por muestreo sobre el fichero real; las demás provienen de la exploración dedicada tal cual (dos no cuadraron en el muestreo y se citan a nivel de fichero). Nada se ejecutó de los clones: código de terceros tratado como datos. Procedencias «era-Tachiyomi vs propio del fork» inferidas de README/estructura/marcadores, sin `git blame` (clones shallow) — **[NO VERIFICADO AQUÍ]** en esos casos.

## 1. Tabla-resumen (§1)

| Objetivo | Estado (API 2026-12-02) | Base técnica | Contrato de portadas | Lectura de esta sesión |
|---|---|---|---|---|
| **TachiyomiJ2K** | Vivo, última push 2026-09-20 | Era-Tachiyomi: Kotlin+Rx, Conductor/Views, SIN Compose | Dos pases EXPLÍCITOS con gate por opción (default **true**) ✓ | A fondo |
| **Yokai** | Vivo, última push 2026-09-28 | Mihon + refactor propio: módulos KMP `yokai.*`, UI era-J2K | Respetado, pero más laxo: default ON y solo tras capítulos nuevos | A fondo |
| **TachiyomiSY** | Vivo, última push 2026-11-14 | Mihon rebaseado (`mihon.*`/`eu.kanade.*`) + paquete `exh/` | Igual que mihon: gate por `autoUpdateMetadata` ✓ | A fondo |
| **Aniyomi** | **Archivado** (última push 2026-09-14; 7919★) | Mihon + anime (modelos `anime/`, Episode/AnimeSession) | (fuera de la pregunta de portadas) | Breve, por diseño |
| **Tachiyomi histórico** | En el git local del fork (hasta 2015) | Era rx | Origen del contrato (dos pases, mayo 2020) | Dive propio, sin red |
| Forks avalados de Aniyomi | `animiruorg/Animiru` (939★, push 2026-11-18); `Animetailapp/Animetail` (628★, push 2026-12-01, «Official fork of Aniyomi»); `andarcanum/Tadami-Aniyomi-fork` (301★) | Aniyomi | — | Solo estado, sin deep-dive (pendiente §6) |

## 2. Deep-dives por objetivo (§2)

### 2.1 TachiyomiJ2K — la era Tachiyomi viva

**Portadas (contrato era-Tachiyomi)**: dos pasadas explícitas. La pasada de capítulos solo pide detalles si la opción está activa Y la fuente lo merece: `LibraryUpdateJob.kt:453` ✓ `val fetchDetails = preferences.refreshCoversToo().get() && source.overridesGetMangaUpdate`. Segunda pasada tras notificar: `LibraryUpdateJob.kt:370-374` (`if (!wasStopped && preferences.refreshCoversToo()...` → `updateDetails(remainingDetails)`, con filtro `detailsRefreshedMangaIds` `:116`/`:464`); la portada solo se toca si la URL cambió (`:306-307`). **Default distinto**: J2K `refreshCoversToo` default **true** (`PreferencesHelper.kt:475`) vs MihonFix `autoUpdateMetadata` default **false** (`LibraryPreferences.kt:62`). J2K además permite lanzar a mano la pasada de detalles y de trackers: `SettingsAdvancedController.kt:394/401`.

**Candidatos** (anclas en el clon):
1. **Edición de metadatos/portada por manga** (`CustomMangaManager.kt:15` ✓ `edits.json`; `EditMangaDialog.kt:48`; flag de migración `MigrationFlags.kt:17`) — overlay de título/autor/géneros/estado/portada sin tocar la fuente; complementa el reparador de enlaces del fork. Coste medio; riesgo bajo-medio (debe prevalecer sobre `thumbnail_url` remoto — interacción con `CoverRefreshPolicy`).
2. **Hoja de capítulos en el lector** (`ReaderChapterSheet.kt:39` ✓; `ReaderActivity.kt:1014` `toggleChapterList`) — saltar a cualquier capítulo sin salir; MihonFix solo tiene prev/next. Coste medio; riesgo bajo.
3. **Doble página + modo automático** (`PageLayout.kt:13-14` DOUBLE_PAGES/AUTOMATIC; `PagerConfig.kt:56/68`; `ReaderActivity.kt:866` `shiftDoublePages`) — era-Tachiyomi que mihon abandonó (solo conserva split). Coste alto (adaptador pager + interacción con el visor propio HQ/EXPERIMENTAL); riesgo medio.
4. **Barra inferior del lector configurable** (`ReaderBottomButton.kt:10-24`; `ReaderActivity.kt:804-821`) — acciones rápidas (capítulos, WebView, rotación, crop, page layout). Coste bajo-medio; riesgo bajo.
5. **Búsquedas guardadas + historial por fuente** (`SearchHistory.kt:7` límite 20; `SavedSearch.kt:9`) — reutilizar filtros complejos de una fuente. Coste medio; riesgo bajo.
6. **Atajos dinámicos de launcher** (`MangaShortcutManager.kt:32/40`, llamado desde `LibraryUpdateJob.kt:400`) — long-press del icono → seguir leyendo / última fuente. Coste bajo; riesgo bajo.
7. **Recents unificada** (`RecentsController.kt:100/152`; acciones por capítulo en `RecentsPresenter.kt:636/693/700`) — historial + actualizaciones con descargar/borrar/empezar ya. Coste alto; riesgo medio (solapa con Updates/History).
8. **Edición masiva** (`BulkEditMangaDialog.kt:22`; `LibraryPresenter.kt:1306`) — estado/tipo/tags para N mangas. Coste medio; riesgo medio.
9. **Categorías/grupos colapsables** (`PreferencesHelper.kt:416-418`; `LibraryPresenter.kt:1634/1672`) — plegar grupos, incluidos los de la vista por fuente del fork. Coste medio; riesgo bajo.
10. **Seekbar vertical** (`ReaderActivity.kt:646/663`; prefs `PreferencesHelper.kt:230-238`). Coste medio; riesgo bajo.
11. **Detalles a dos paneles en tablet** (`MangaDetailsController.kt:418-420`; layout `manga_details_controller.xml:22-44`). Coste alto; riesgo medio.
12. **Updater in-app** (`AppDownloadInstallJob.kt:60/126/203/229` — `PackageInstaller` sin salir de la app) — MihonFix solo abre el navegador (`MainActivity.kt:384-393`). Coste bajo-medio; riesgo medio (permisos/origen).
Menores: gamepad en lector (`GamepadInput.kt:43`), aviso anti-ráfaga >60 mangas/fuente (`LibraryUpdateJob.kt:409/690` — misma filosofía anti-ban del fork), añadir a una actualización en marcha (`LibraryUpdateJob.kt:644-673`), pestaña inicial configurable (`PreferencesHelper.kt:120`), hopper de categorías (`LibraryController.kt:229-253`).
**Descartes** (MihonFix ya los tiene, verificado): EPUB, bloqueo biométrico, widget de actualizaciones, download-ahead leyendo, DSL de búsqueda con más campos, trackers (incl. Suwayomi), borrar tras leer, DoH, smart-search Levenshtein. **Sync con Google Drive: NO existe en J2K** (grep sin resultados).

### 2.2 Yokai — J2K reencarnado sobre mihon

**Arquitectura**: UI y flujos era-J2K (Conductor/FastAdapter/active-record) sobre módulos KMP `yokai.*` con SQLDelight y migraciones propias; i18n moko-resources propio. Es, en la práctica, la continuación de J2K con base mihon — el mayor catálogo de mecanismos era-Tachiyomi vivos.

**Portadas**: la pasada de capítulos nunca pide detalles (`LibraryUpdateJob.kt:422-425`, `fetchDetails = false`); los detalles/portadas solo en `updateDetails` (`:260/279/287`), disparada a mano o tras un update SOLO si la opción está activa (`:351-353`, default **true**) — contrato era-Tachiyomi respetado pero **más laxo** que el gate de MihonFix (`autoUpdateMetadata` por manga en cada update). Guardias en `Manga.kt:242` (`prepareCoverUpdate`: nunca URL nula/vacía; no refresca si la URL es igual salvo `refreshSameUrl`; portada custom conservada).

**Candidatos**:
1. **Edits por manga EN SQL con `relink`** (`custom_manga_info.sq:1-2` ✓ tabla `custom_manga_info` con `UNIQUE (manga_id) ON CONFLICT REPLACE` y query `relink`; `CustomMangaManager.kt:31`; `RelinkCustomManga.kt`) — la versión J2K del candidato 1 de §2.1, pero persistida en BD y re-anclada al migrar de fuente: encaja de serie con la migración con guards del fork. Coste medio; riesgo bajo-medio.
2. **Agrupaciones dinámicas de biblioteca** (`LibraryGroup.kt:12/14/15` ✓ `BY_TAG=1/BY_STATUS=3/BY_TRACK_STATUS=4`, más autor/idioma/ungrouped) — extiende el agrupado por fuente del fork. Coste medio; riesgo medio (rendimiento en memoria).
3. **Filtros compuestos de biblioteca** (`LibraryPresenter.kt:488` `matchesCustomFilters`: estado/tipo/idioma/fuente/puntuación/año/longitud/tags) + gestión reordenable de filtros. Coste medio; riesgo bajo-medio.
4. **Filtro SFW/NSFW** (`LewdMangaChecker.kt:9`; uso `LibraryPresenter.kt:483-484`) — heurística por tags/nombre de fuente. Coste bajo; riesgo bajo (falsos positivos).
5. **Orden drag & drop** (`LibrarySort.kt:30-38` DragAndDrop; `LibraryController.kt:1550`) — coste alto en Compose (campo de orden manual nuevo); riesgo medio.
6. **Recents con «continuar leyendo»** (`RecentsViewType.kt:10-16`; `RecentMangaHeaderItem.kt:86-88`; SQL `history.sq:59/80`) — coste medio-alto; riesgo bajo.
7. **Updater in-app** (misma familia que J2K; `AppDownloadInstallJob.kt:60/126/182`, citado a nivel de fichero — muestreo no cuadró en línea).
8. **Atajos de launcher** (`MangaShortcutManager.kt:37/43`; disparo `LibraryUpdateJob.kt:376`) — igual que J2K.
9. **Refresco de trackers por lotes** (`LibraryUpdateJob.kt:317/335`; `Target.TRACKING` `:631-638`) — tercer tipo de job de actualización; sincroniza MAL/AniList/Kitsu de toda la biblioteca. Coste bajo; riesgo bajo-medio (ráfagas contra trackers).
10. **Fuente local multi-raíz** (`LocalSource.kt:148-156/355-357` con dedupe por nombre; pref `SourcePreferences.kt:8`) — SD/USB externos como raíces adicionales. Coste medio; riesgo medio.
11. **Grid escalonado** (`LibraryMangaItem.kt:13/53`) — coste medio; riesgo bajo.
12. **Búsquedas guardadas serializadas por filtro** (`SavedSearch.kt:5`; `FilterSerializer.kt:21`; `saved_search.sq`) — versión BD del candidato 5 de J2K; serialización contra source-api propia (habría que reescribirla): coste medio-alto; riesgo medio.
**Descartes** (MihonFix ya los tiene): `getMangaUpdate` unificado, reintentos/backoff 429 en update, cola viva de updates, download-ahead, dual page, reintentos de imágenes, ComicInfo.xml, smart-search de migración, auto-descarga por categorías, duración real de lectura, backup `.tachibk` rotativo. Yokai NO tiene reintentos de update (el fork sí).

### 2.3 TachiyomiSY — mihon + el stack `exh/`

**Portadas**: hereda el gate de mihon tal cual — `LibraryUpdateWorker.kt:523` ✓ `fetchDetails = libraryPreferences.autoUpdateMetadata.get(),`; con `fetchDetails=false` el `SMangaUpdate` lleva el manga local (`CatalogueSource.kt:41-43`). Sin divergencia que portar (MihonFix ya cubre el resto con `CoverRefreshPolicy`).

**Candidatos** (base `exh/` + SY):
1. **Fuentes E-Hentai/ExHentai embebidas** (`EHentai.kt:109` con `MetadataSource/UrlImportableSource/NamespaceSource/PagePreviewSource` `:122-125`; prefs `ExhPreferences.kt:11/17`; worker de galerías `EHentaiUpdateWorker.kt:58/302`) — ~150 ficheros; coste ALTO; riesgo alto (scraping frágil, cookies).
2. **Merge de fuentes** (`MergedSource.kt:44` ✓; edición `EditMergedSettingsDialog.kt:73`; derivación en `LibraryUpdateWorker.kt:496-502`) — un manga virtual con capítulos de varias fuentes: la respuesta clásica a fuentes espejo. Coste alto; riesgo medio-alto (dedupe).
3. **Feed de búsquedas guardadas** (`FeedTab.kt:37-43`; `FeedSavedSearch.kt:6`; `SavedSearchCreateDialog` en `BrowseSourceDialogs.kt:89`) — pestañas «latest» persistentes por fuente. Coste medio-alto; riesgo medio.
4. **Sync multi-dispositivo SyncYomi/Google Drive con disparadores** (`SyncService.kt:42`; `GoogleDriveSyncService.kt:45`; `SyncTriggerOptions.kt:9-13` al leer capítulo/abrir/arrancar) — coste alto; riesgo alto (conflictos, OAuth).
5. **Extras de lector SY** (`ReaderPreferences.kt:268/276-280/260-262/270`: auto-webtoon, pageLayout double+automatic con margen central para plegables, conservar posición por manga, vertical-continuo por página; detección de tipo en `MangaType.kt:40-41`) — complementa (no choca con) el visor GPU del fork. Coste medio a medio-alto; riesgo bajo-medio.
6. **DataSaver** (proxy Bandwidth Hero/wsrv.nl; `DataSaver.kt` citado a nivel de fichero — muestreo no cuadró en línea; uso en descargas `Downloader.kt:474-478`) — recodifica imágenes para ahorrar datos. Coste bajo-medio; riesgo medio (proxy externo).
7. **Vista de metadatos por fuente + interfaces source-api nuevas** (`MetadataViewScreen.kt:32`; `MetadataSource.kt`, `PagePreviewSource.kt`, `UrlImportableSource.kt`, `NamespaceSource.kt`) — coste medio-alto; riesgo medio.
8. **Recomendaciones + follows de MangaDex → biblioteca** (`RecommendsScreen.kt:27`; `RecommendationPagingSource.kt:29`; `MangaDexFollowsScreen.kt:37`; `LibraryUpdateWorker.kt:530-536` `syncFollows()`) — descubrimiento desde AniList/MAL/MD. Coste medio-alto; riesgo bajo-medio.
9. **Import por URL + batch add + InterceptActivity** (`SearchOverride.kt:16-17`; `GalleryAdder.kt:27/51`; `BatchAddViewModel.kt:29-31`; `InterceptActivity.kt:53`) — añadir cientos de entradas pegando URLs. Coste medio; riesgo medio.
10. **Backup ampliado** (`BackupOptions.kt:18-21` customInfo/savedSearches; `BackupCreator.kt:190-191`) — coste bajo-medio; riesgo medio (bump de versión de backup).
11. **Agrupación extendida + filtro lewd + stats fuera de biblioteca** (`LibraryGroup.kt:3-14` BY_STATUS/BY_TRACK_STATUS/UNGROUPED; `LewdMangaChecker.kt:9`; `StatsViewModel.kt:176-179`) — solapa con los candidatos 2/4 de Yokai (misma estirpe). Coste bajo-medio; riesgo bajo.
12. **Seguridad: biometría por franjas horarias, SQLCipher, CBZ con contraseña** (`SecurityPreferences.kt:30-35`; `SecureActivityDelegate.kt:66-75`; `CbzCrypto.kt:29` con BD `tachiyomiEncrypted.db`) — coste medio; riesgo alto (contraseña olvidada = datos perdidos).
**Descartes**: migración wizard smart-search (mihon stock; SY solo añade «migrar toda una fuente de un tap» `MigrateSourceTab.kt:59-73`), notas, bloqueo biométrico básico, bypass Cloudflare/WebView, ajustes webtoon stock, extensiones embebidas (mecanismo distinto). Categorías de fuentes SY (`SourceCategoryScreen.kt`) excluidas por solaparse con la clasificación propia del fork.

### 2.4 Aniyomi archivado + forks avalados (lectura breve, por diseño)

- **aniyomiorg/aniyomi**: `archived: true` (API 2026-12-02), última push 2026-09-14, 7919★/702 forks. Divergencia estructural verificada en el clon: modelo anime paralelo (`data/database/models/anime/EpisodeImpl.kt:8` ✓ `class EpisodeImpl : Episode`), historial de visionado y extensiones de anime además de las de manga — el resto de la divergencia interna queda **pendiente de explorar** (§6).
- **Forks avalados**: `animiruorg/Animiru` (939★, push 2026-11-18, «video player and library manager») y `Animetailapp/Animetail` (628★, push 2026-12-01, «Official fork of Aniyomi»); también activo `andarcanum/Tadami-Aniyomi-fork` (301★, manga+anime+ranobe). Ninguno clonado esta sesión: **[NO VERIFICADO AQUÍ]** más allá de la API.

### 2.5 Tachiyomi histórico (git local, SIN red)

- La historia completa vive en el git del fork: 8841 commits hasta `b69510e97` (inicial, 2015-09-24); mihon v0.21.3 desciende de ella.
- **El dos-pases de actualización** (la decisión de mayo de 2020) ya está documentado con anclas en `docs/INFORME_INVESTIGACION_PORTADAS.md` §3.2 — no se re-deriva aquí. Intento de leer la última versión rx del `LibraryUpdateJob.kt` con `git show` sobre el commit de 2016-11-06 (`2856d9d6a`): la ruta del fichero no coincide en ese árbol — **[NO VERIFICADO AQUÍ]**; el contrato se cita del informe de portadas.
- **Perdido por obsolescencia, confirmado con `git diff --name-status` era→v0.21.3**: borrados al llegar a mihon v0.21.3 (muestra): `LibraryUpdateJob.kt` (dos pases), `UpdaterJob.kt`/`UpdaterService.kt` + `GithubService.kt` (updater in-app), `LibraryUpdateService.kt`, `BackupCreateService.kt`/`BackupRestoreService.kt` (reemplazados por workers), `ExtensionUpdateJob.kt`, `BaseController.kt` (fin de Conductor). Los mecanismos viven hoy solo en J2K/Yokai (§2.1/§2.2).

## 3. Menú de adopción (§3) — SIN implementar nada

Ordenado por coste; «dónde» = ancla en el fork ajeno (clon de esta sesión).

| # | Candidato | Dónde vive | Coste | Riesgo | A quién sirve |
|---|---|---|---|---|---|
| A1 | Atajos de launcher (seguir leyendo/última fuente) | J2K `MangaShortcutManager.kt:32/40`; Yokai `:37/43` | Bajo | Bajo | Lectura diaria en móvil |
| A2 | Filtro SFW/NSFW | Yokai `LewdMangaChecker.kt:9` | Bajo | Bajo | Bibliotecas mixtas |
| A3 | Refresco de trackers por lotes (`Target.TRACKING`) | Yokai `LibraryUpdateJob.kt:317/335/631-638` | Bajo | Bajo-medio (ráfagas) | Usuarios de MAL/AniList |
| A4 | Barra inferior del lector configurable | J2K `ReaderBottomButton.kt:10-24` | Bajo-medio | Bajo | Lectura sin abrir ajustes |
| A5 | Edición de metadatos/portada por manga (SQL + `relink`) | Yokai `custom_manga_info.sq:1-2` ✓, `RelinkCustomManga.kt`; J2K `CustomMangaManager.kt:15` ✓ | Medio | Bajo-medio | Fuentes con metadatos sucios (casos del reparador de enlaces) |
| A6 | Agrupaciones dinámicas (tags/estado/track/autor/idioma) | Yokai `LibraryGroup.kt:12-15` ✓ | Medio | Medio (rendimiento) | Bibliotecas grandes multi-fuente |
| A7 | Categorías/grupos colapsables (incluida la vista por fuente) | J2K `LibraryPresenter.kt:1634/1672` | Medio | Bajo | Bibliotecas grandes |
| A8 | Hoja de capítulos en el lector | J2K `ReaderChapterSheet.kt:39` ✓ | Medio | Bajo | Salto entre capítulos sin salir |
| A9 | Búsquedas guardadas por fuente | J2K `SavedSearch.kt:9`; Yokai `saved_search.sq` | Medio-alto (serialización de filtros) | Medio | Fuentes con filtros complejos |
| A10 | Recents unificada con «continuar leyendo» | J2K `RecentsController.kt:100`; Yokai `RecentsViewType.kt:10-16` | Alto | Medio | «¿Qué leo ahora?» |
| A11 | Doble página + modo automático (+ margen central SY) | J2K `PageLayout.kt:13-14`; SY `ReaderPreferences.kt:276-280` | Alto | Medio | Manga a doble página, tablets/plegables |
| A12 | Merge de fuentes (manga virtual multi-fuente) | SY `MergedSource.kt:44` ✓ | Alto | Medio-alto | Fuentes espejo/traducciones paralelas |
| A13 | Updater in-app (descarga + instalación del APK) | J2K `AppDownloadInstallJob.kt:203/229` | Bajo-medio | Medio (permisos/origen) | Distribución del fork sin navegador |
| A14 | Sync multi-dispositivo (SyncYomi/Drive) | SY `SyncService.kt:42`, `SyncTriggerOptions.kt:9-13` | Alto | Alto | Varios dispositivos |

Fuera del menú a conciencia: fuentes EH embebidas (riesgo alto, nicho), DataSaver (proxy externo), SQLCipher/CBZ con contraseña (riesgo de pérdida de datos), import por URL/batch add, drag & drop (estructura de BD), vista de metadatos por fuente (source-api nueva), recomendaciones/MangaDex follows (5 APIs clientes), seguridad horaria — se documentan en §2 por si el usuario los reclama.

## 4. Qué se confirmó «perdido» (solo accesible vía forks/historia local) (§4)

1. **Dos pases de actualización + gate real de portadas** (era-Tachiyomi, mayo 2020; `LibraryUpdateJob` borrado en v0.21.3) — MihonFix ya lo RESTAURÓ con `CoverRefreshPolicy` (v0.21.3-fork.43): no está perdido para el fork.
2. **Updater in-app con `PackageInstaller`** — borrado en v0.21.3 (`UpdaterJob`/`UpdaterService`/`GithubService`); hoy vive en J2K y Yokai.
3. **Doble página + modo automático** — era-Tachiyomi; mihon solo conserva split; J2K lo mantiene completo.
4. **Hoja de capítulos en el lector** — era-Tachiyomi conservada por J2K.
5. **Edición de metadatos/portada por manga** — estirpe era-J2K (hoy J2K `edits.json` y Yokai SQL+relink); mihon jamás la tuvo.
6. **Detalles a dos paneles en tablet** — J2K; mihon nunca la tuvo en Compose.
7. **UI Conductor/active-record y su flujo de migración clásica** — reemplazados por Compose/SQLDelight (progreso legítimo, no candidato): solo se citan como contexto de §2.5.

## 5. Decisiones que requieren al usuario (§5)

1. **Priorizar el menú de adopción (§3)**: ¿por cuál fila se empieza? Recomendación del informe: A5 (edits por manga) + A6/A7 (agrupaciones/colapsables) por sinergia con lo que ya distingue al fork (fuentes con metadatos sucios, biblioteca agrupada); A1/A3/A4 como lote barato.
2. **Updater in-app (A13)**: cambiar la distribución del fork (hoy: release GitHub + instalación manual) — decisión de política, no de código.
3. **Sync multi-dispositivo (A14)**: asumir el riesgo de merge/conflictos y la dependencia de un servidor SyncYomi o credenciales Drive — sí/no.
4. **¿Profundizar en los «pendientes de explorar» (§6)?** — siguiente ronda de exploración, si se quiere.

## 6. Pendiente de explorar (append en siguiente sesión)

- Deep-dive de Aniyomi (divergencia anime completa) + los tres forks avalados (Animiru/Animetail/Tadami): no clonados esta sesión.
- `EHentai.kt` interno (950+ líneas) y `SyncManager`/`SyncDelta` de SY: inspección parcial.
- `git blame` de procedencias (era-Tachiyomi vs propio) — los clones son shallow.
- Última versión rx real del `LibraryUpdateJob.kt` (la ruta de 2016 no coincide; localizar el árbol correcto antes de citar líneas).
- Extensión de la lectura a Suwayomi (lado servidor) y al catálogo keiyoushi.
