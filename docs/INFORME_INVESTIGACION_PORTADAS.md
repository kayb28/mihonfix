# INFORME_INVESTIGACION_PORTADAS — Refresco de portadas en la actualización de biblioteca

> **SNAPSHOT CONGELADO** (reglas del sistema documental compactado): se publica una vez; correcciones futuras = nota fechada en append. Todo lo citado fue verificado sobre el árbol local del fork (`main` = `670895647`, base upstream v0.21.3 = merge-base `e588e0435`) y sobre upstream remoto (consultas del 2026-12-01). Lo no verificable en este entorno se marca **[NO VERIFICADO AQUÍ]**.
>
> Orden: `[USUARIO | 2026-12-02 UTC | investigación refresco de portadas + ecosistema]` — INVESTIGACIÓN PURA, cero cambios de código (así se ejecutó: solo este informe + entrada de REGISTRO).

---

## 1. Veredicto (§1) — con anclas archivo:línea

**Respuesta corta: ni (a) ni (b) puras; el mecanismo es (c) habilitado por una decisión de diseño de 2020.** La opción «Actualizar automáticamente los metadatos» (`autoUpdateMetadata`) **gobierna únicamente si se pidE la página de detalles a la fuente**; nunca ha gobernado si se **aplica** lo que la fuente devuelve. La portada se refresca si —y solo si— la URL de miniatura que llega **es distinta** de la guardada. Con la implementación por defecto de la fuente, con la opción desactivada la URL devuelta es literalmente la local y el refresco es imposible; el síntoma del usuario solo puede producirse si una extensión devuelve detalles en el camino de capítulos (permitido por el contrato de la API) y el CDN rota la URL.

### 1.4 por partes

**(a) ¿La opción está siendo ignorada en la ruta de actualización?** — Parcialmente, por diseño y desde 2020:
- La opción se consulta en UN solo punto de la ruta: `LibraryUpdateWorker.kt:615` — `fetchDetails = libraryPreferences.autoUpdateMetadata.get()`. Decide si se piden detalles, no qué se aplica.
- El contrato de la API lo dice explícitamente: `source-api/.../Source.kt:70-73` — «*If a value is not requested, the existing provided value can be returned as-is. **The host app may apply any returned updates regardless of the flags***». La lógica de portadas (`UpdateMangaFromRemote.kt:111-126`) **no consulta la opción**.

**(b) ¿Se toca `coverLastModified` aunque la imagen no cambie?** — NO en la ruta de biblioteca:
- `UpdateMangaFromRemote.kt:114` — `!manualFetch && localManga.thumbnailUrl == remoteManga.thumbnail_url -> null`: misma URL ⇒ timestamp `null`.
- `manga.sq:262` — `state_cover_last_modified = coalesce(:stateCoverLastModified, state_cover_last_modified)`: un `null` **no sobrescribe** el valor existente. Lo mismo para la URL (`manga.sq:259`, `coalesce`).
- La actualización de biblioteca pasa `manualFetch=false` (`LibraryUpdateWorker.kt:612-617` no lo pasa ⇒ default). `manualFetch=true` (que refresca SIEMPRE, por diseño) solo existe en el botón refrescar del título (`MangaViewModel.kt:355`), la reparación desde la lista de errores (`UpdateErrorsViewModel.kt:122`) y la migración (`MigrationListViewModel.kt:246`, que además fuerza `fetchDetails=true`).
- Fuera de esa ruta, el otro escritor del timestamp es la edición manual de portada (`UpdateManga.kt:55-62`).

**(c) ¿El thumbnail cambia «de verdad» porque los CDNs rotan la URL?** — Es la única vía mecánica compatible con el árbol:
- Con `fetchDetails=false`, la implementación por defecto devuelve **el mismo objeto local sin tocar**: `CatalogueSource.kt:41-43` — `SMangaUpdate(asyncManga?.await() ?: manga, ...)`. (Verificado idéntico en upstream `main` actual.) Por tanto, con fuentes bien portadas, la URL no puede cambiar y la portada no puede refrescarse.
- Para que cambie, la extensión debe devolver detalles en el camino de capítulos — por override de `getMangaUpdate` o mutando el `SManga` recibido en `fetchChapterList` — y el contrato lo permite (Source.kt arriba). Entonces:
  1. `UpdateMangaFromRemote.kt:121-122` — `coverCache.deleteFromCache(localManga, false)` + `coverLastModified = Clock.System.now()`;
  2. `:126/:137` — la URL nueva se escribe;
  3. el archivo en disco se llama `md5(URL)` (`CoverCache.kt:19` y `:68-70`), así que el archivo de la URL nueva **no existe**;
  4. `MangaCoverFetcher.httpLoader` — el archivo inexistente ⇒ `executeNetworkRequest()` ⇒ **descarga de red**;
  5. y además la clave de caché de Coil cambia (`MangaCoverKeyer.kt:15` — `"${thumbnailUrl};${coverLastModified}"`).
- Las dos fuentes embebidas del fork **no** tienen ese comportamiento: `MHScans.kt` y `ImperioManhwa.kt` no sobreescriben `getMangaUpdate` ni mutan `thumbnail_url` en `fetchChapterList` (solo lo asignan en los parse de listas/detalles: `MHScans.kt:155,169`; `ImperioManhwa.kt:203,269`). Con la opción desactivada, sus portadas **no pueden** refrescarse en la actualización de biblioteca.
- **[NO VERIFICADO AQUÍ]** Las fuentes externas del usuario (p. ej. LectorTaurus) no son inspeccionables desde este entorno (el catálogo de keiyoushi está empaquetado). El §5 propone el diagnóstico en dispositivo para identificar la fuente concreta que rota URLs (una sola consulta SQL o un log).

### 1.3 — Hechos ya leídos, confirmados con ancla

- `CoverCache.kt:19` — «*Names of files are created with the md5 of the thumbnail URL*» (impl. en `:68-70` con `DiskUtil.hashKeyForDisk`; las portadas personalizadas usan `md5(mangaId)`, `:80-81`).
- `MangaCoverKeyer.kt:10-18` (`MangaKeyer`, clave `"${thumbnailUrl};${coverLastModified}"`) y `:20-30` (`MangaCoverKeyer`, `"${data.url};${data.lastModified}"`, o por `mangaId` si hay portada personalizada).
- `domain/.../Manga.kt:28` — `val coverLastModified: Instant?` (y `MangaRemoteUpdate.kt:19`, `MangaUpdate.kt:13`).
- Por tanto: escritura de URL o `coverLastModified` ⇒ cambio de clave ⇒ fallo de caché ⇒ re-descarga. Confirmado por la cadena del §2.

---

## 2. Cadena de código completa, paso a paso

1. **Disparo**: actualización de biblioteca (auto o manual) → `LibraryUpdateWorker.updateChapterList()` → `updateManga(manga, fetchWindow)` (`LibraryUpdateWorker.kt:602-607`).
2. **Llamada**: `updateManga` → `updateMangaFromRemote(source, manga, fetchDetails = libraryPreferences.autoUpdateMetadata.get(), fetchChapters = true, fetchWindow)` (`LibraryUpdateWorker.kt:612-618`). Nótese: `manualFetch` no se pasa ⇒ `false` (default del parámetro, `UpdateMangaFromRemote.kt:44`).
3. **Fetch**: `source.getMangaUpdate(manga.toSManga(), capítulos locales, fetchDetails, fetchChapters)` (`UpdateMangaFromRemote.kt:64-74`). Implementación por defecto (`CatalogueSource.kt:35-44`): con `fetchDetails=false` **no** hay petición de detalles y el objeto devuelto es el propio manga local; con `fetchDetails=true` se ejecuta `fetchMangaDetails` (petición a la página del título). Con `fetchChapters=true` se ejecuta `fetchChapterList`.
4. **Aplicación** (`awaitUpdateFromSource`, `UpdateMangaFromRemote.kt:92-148`):
   - título: solo si no es favorito o si `updateMangaTitles` está activo (`:104-109`);
   - **portada** (`:111-126`): `coverLastModified = when { URL vacía → null; misma URL y no manual → null; local → now; portada personalizada → borrar caché no-personalizada y null; otherwise (URL DISTINTA o manual) → deleteFromCache + now }`, y `thumbnailUrl = la que llegó` (`:126`);
   - todo lo demás (autor, artista, descripción, géneros, estado, estrategia, memo, `initialized=true`) se pasa SIEMPRE tal cual llegó (`:128-143`) — sin consultar la opción.
5. **Persistencia**: `MangaRepositoryImpl.updateRemote` (`MangaRepositoryImpl.kt:231-252`) → SQL `updateRemote` (`manga.sq:251-264`): `remote_cover = coalesce(:remoteCover, remote_cover)` (`:259`) y `state_cover_last_modified = coalesce(...)` (`:262`) — NULL no pisa. **Escrituras relevantes**: la URL solo cambia si llegó una distinta no vacía; el timestamp solo cambia en las ramas que lo deciden arriba.
6. **Render**: la rejilla pide la portada a Coil → `MangaCoverFetcher.fetch()` (`MangaCoverFetcher.kt:62-77`): si hay archivo en `CoverCache` **lo sirve de disco sin red**; si no existe → `httpLoader` → red (`executeNetworkRequest` → `writeResponseToCoverCache`). La clave de memoria/disco de Coil la ponen los Keyers (`MangaCoverKeyer.kt`) = `"URL;timestamp"` ⇒ cualquier escritura de URL o timestamp invalida y fuerza refetch.

**Dónde puede «colarse» un refresco con la opción desactivada**: únicamente en el paso 3→4, si la extensión devuelve (o muta) una `thumbnail_url` distinta en el camino de capítulos. Ahí el paso 4 (rama `else`, `:120-123`) borra el archivo y pone timestamp, el 5 escribe la URL nueva, y el 6 re-descarga. **Con fuentes bien portadas eso es imposible** (el objeto devuelto es el local).

---

## 3. Comparativa con upstream y Tachiyomi (§2)

### 3.1 Upstream actual (mihonapp/mihon, main, consultado 2026-12-01)

- `UpdateMangaFromRemote.awaitUpdateFromSource` — **idéntico** al del fork (cinco ramas, mismas condiciones; verificado por fetch directo del fichero).
- `LibraryUpdateWorker.updateManga` — **idéntico**: `fetchDetails = libraryPreferences.autoUpdateMetadata.get()` es la única aparición de la opción en el worker.
- `CatalogueSource.getMangaUpdate` — **idéntico** default (`fetchDetails=false → manga tal cual`).
- La base del fork (merge-base `e588e0435` = v0.21.3) es igual: diff 0 en TODOS los ficheros de la cadena de portadas (`UpdateMangaFromRemote.kt` — solo +3 líneas ajenas de la orden de errores de actualización —, `manga.sq`, `MangaRepositoryImpl.kt`, `Source.kt`, `CatalogueSource.kt`, `MangaCoverFetcher.kt`, `MangaCoverKeyer.kt`, `CoverCache.kt`). **El fork no tocó nada de esto.**

### 3.2 Historia del comportamiento — la decisión fue en Tachiyomi, mayo de 2020

- **PR #3101 «Manga cover updates»** (commit `dc54299e2`, 2020-05-10, era tachiyomiorg/tachiyomi): introdujo `cover_last_modified` (nacido como `metadata_date`, renombrado en el propio PR), el `deleteFromCache` al cambiar la URL y la rama «misma URL → no refrescar». El propio mensaje del commit cuenta la decisión: primero «*add setting for updating cover when refreshing library*» y después «***remove toggle and explicit action for updating covers***» — el toggle dedicado de portadas se añadió y se QUITÓ en el mismo PR: desde entonces el refresco de portada sigue al cambio de URL, no a ninguna preferencia.
- **#6725 «Coil 2.x upgrade»** (2022-03-05) y **#7276 «Change cover memory key»** (2022-06-10): la clave pasa a ser `"URL;coverLastModified"` (los Keyers actuales).
- **Era rx de Tachiyomi (hasta ~2023): el comportamiento que el usuario recuerda ERA real.** En esa arquitectura había DOS pases separados en la actualización de biblioteca: el pase de capítulos **no tocaba el manga** (en el código heredado que aún conserva yokai: `LibraryUpdateJob.kt:419-425` — `source.getMangaUpdate(...).chapters`, el manga devuelto se descarta) y un pase de detalles aparte, gated por una preferencia DEDICADA de portadas (`refreshCoversToo`: yokai `LibraryUpdateJob.kt:351`; J2K `LibraryUpdateJob.kt:370` y `:453` — `fetchDetails = refreshCoversToo() && source.overridesGetMangaUpdate`). Es decir: portadas estables salvo opción activa — exactamente lo que el usuario describe.
- **El cambio llegó con el refactor unificado (WorkManager, tachiyomi #9007 → Mihon)**, no con Mihon «cambiando la lógica de portadas»: el trabajo de actualizar un manga se unificó en `UpdateMangaFromRemote`, que aplica el manga devuelto (con la guarda de misma-URL). La opción de detalles/portadas pasó a ser `autoUpdateMetadata` = «solo se piden detalles si está activa». La API combinada `getMangaUpdate` («tachiyomix 1.6», `Source.kt:65-86`) añadió además el aviso explícito de que la app anfitriona «may apply any returned updates regardless of the flags» — la superficie que hoy permite a una extensión aplicar portadas con la opción desactivada.
- **Upstream no tiene ninguna preferencia adicional de portadas** en la ruta de biblioteca: la equivalente es exactamente `autoUpdateMetadata` (fetchDetails). **[NO VERIFICADO AQUÍ]** la discusión del PR original (el repo tachiyomiorg/tachiyomi ya no está accesible; véase §4), pero el propio mensaje del commit es evidencia primaria suficiente de la decisión.

### 3.3 ¿Equivalente en upstream? — Sí: `autoUpdateMetadata` (`LibraryPreferences.kt:62`, `auto_update_metadata`, default `false`), UI en `SettingsLibraryScreen.kt:190-194`. El resumen en ES promete «*Comprueba si hay una nueva portada, información y descripción al actualizar la biblioteca*» (`es/strings.xml:416`) — el texto promete un gate de portada que el código no impone sobre lo que la fuente devuelve: la promesa se cumple solo para fuentes bien portadas.

---

## 4. Forks y ecosistema (§3, ACOTADO — estado al 2026-12-01, GitHub API)

### 4.1 Forks vivos: ¿cómo tratan el refresco de portadas en la actualización?

| Fork (raíz) | Estado | ¿Portadas en actualización? | ¿Opción equivalente y la respeta? |
|---|---|---|---|
| **Mihon** (mihonapp/mihon) — upstream | activo (push 2026-12-01) | Cambio de URL ⇒ refresco, con guarda misma-URL (cadena §2) | `autoUpdateMetadata` gobierna SOLO el fetch de detalles; la aplicación sigue al contrato (§3.1) |
| **TachiyomiSY** (jobobby04/TachiyomiSY) — rebaseado sobre el refactor de Mihon (usa paquetes `mihon.*`) | activo (push 2026-11-13) | Cadena de Mihon **idéntica** (`UpdateMangaFromRemote.kt:137-158` = mismas cinco ramas) | Ídem Mihon: hereda el mismo gate y el mismo riesgo |
| **TachiyomiJ2K** (Jays2Kings/tachiyomiJ2k) — código de era Tachiyomi con refactor propio | activo (push 2026-12-01) | Pase de capítulos toma capítulos; portadas solo en el pase de detalles | **`refreshCoversToo()` — opción DEDICADA de portadas** que gobierna el pase de detalles y el combinado (`LibraryUpdateJob.kt:370`, `:453`): portadas estables salvo opción — el comportamiento que el usuario recuerda |
| **Yokai** (null2264/yokai) — refactor propio desde era Tachiyomi (`yokai.*`) | activo (push 2026-11-03) | Pase de capítulos **descarta** el manga devuelto (`.chapters`, `:419-425`); portadas solo en `updateDetails` | **`refreshCoversToo()`** gate del pase de detalles (`:351`) — igual que J2K: portadas estables salvo opción |
| **Aniyomi** (aniyomiorg/aniyomi) — fork anime+manga | **ARCHIVADO** (2026; push 2026-09-14) | (heredaba la cadena de Mihon) | Los forks avalados por su sitio: **Animiru** (solo anime) y **Animetail** (anime+manga, «features from Mihon forks») |

Lectura acotada: el comportamiento «portadas estables salvo opción» que el usuario recuerda NO es nostalgia — es el diseño de la era Tachiyomi que J2K y Yokai conservan (y SY perdió al rebasearse sobre el refactor de Mihon). El fix propuesto (§5) restaura exactamente ese contrato.

### 4.2 Ecosistema alrededor de Tachiyomi — qué sobrevivió (2026-12-01)

| Pieza | Estado | Fuente |
|---|---|---|
| Repo original **tachiyomiorg/tachiyomi** | **NO DISPONIBLE (404)** — ya no es accesible; su historia solo vive en los forks (el git del fork la contiene completa) | API 2026-12-01 |
| **keiyoushi/extensions** + `extensions-source`, `runtime`, `user-agents` | **Activos** (push 2026-12-01) — el catálogo de extensiones que sobrevivió; `keiyoushi/docs` ya no existe (el sitio vive en `keiyoushi.github.io`); subproyectos menores archivados (`rco-script`, `extensions-inspector`) | API org keiyoushi |
| **Archivo histórico de extensiones retiradas** (timschneeb/tachiyomi-extensions-archive) | Archivado, preservación histórica («this repository was DMCA'd and has been erased» — se refiere al catálogo original retirado) | GitHub |
| **Suwayomi-Server** (antes Tachidesk/Taidum) | **Activo** (push 2026-11-30) — «a rewrite of Tachiyomi for the Desktop» | GitHub |
| **Kotatsu** (KotatsuApp/Kotatsu — lector independiente, no fork) | **ARCHIVADO** (2025-11) | GitHub |
| **Aniyomi** (anime+manga) | **Archivado** en 2026 (despedida de la comunidad r/animeapp); forks avalados: Animiru (anime), Animetail (anime+manga) | aniyomi.org/forks + Reddit |
| **Backup/sync** | El formato de backup de Tachiyomi (`.tachibk`) sigue siendo el estándar de facto: la app lo genera/restaura (Mihon y forks); Suwayomi mantiene el lado servidor. No se encontró herramienta de backup de terceros activa equivalente — **[NO VERIFICADO AQUÍ]** más allá de lo listado | — |

---

## 5. PROPUESTA de fix — manda el código (alcance y riesgo)

**Diagnóstico que el fix debe atacar**: la opción deja de «proteger» las portadas cuando una extensión devuelve detalles en el camino de capítulos y el CDN rota la URL. Con fuentes bien portadas el síntoma es imposible; con las que rotan, hoy se aplica siempre.

### Propuesta A (recomendada — quirúrgica): respetar la opción en la APLICACIÓN

Cambiar `UpdateMangaFromRemote.awaitUpdateFromSource` (y solo ahí): recibir `fetchDetails` y, cuando `!fetchDetails && !manualFetch`, **ignorar un cambio de `thumbnail_url`** (no escribir URL nueva, no `deleteFromCache`, no tocar `coverLastModified`) — igual que ya se ignora una URL vacía (`:113`). Con la opción activada o el refresco manual del título, el comportamiento actual se conserva al 100 %.

- **Alcance**: 1 fichero (`UpdateMangaFromRemote.kt`) + tests JVM (la rama es pura decisión; el repo tiene el patrón de policies puras listo). Sin migraciones, sin tocar `CoverCache`/Keyers/SQL.
- **Efecto**: restaura el contrato de la era Tachiyomi/J2K/Yokai — «portadas estables salvo opción activa o refresco manual». También estabiliza la clave Coil (sin re-descargas espurias).
- **Riesgos (honestos)**: (1) una portada NUEVA de verdad (el sitio cambió su imagen y la extensión la trae) no se aplicará hasta que el usuario active la opción o refresque el título a mano — esto es exactamente el comportamiento que el usuario pide, pero conviene decidirlo a conciencia; (2) si una fuente cambia de dominio de imágenes definitivamente, la portada antigua (archivo local existente) sigue sirviéndose de disco — sin pérdida, solo sin actualización; (3) el resto de metadatos (descripción, géneros…) se seguiría aplicando tal cual llega — fuera del alcance de este fix, que es de portadas.

### Propuesta B (la hipótesis 2 del usuario): clave estable por mangaId + reutilización de archivos

Nombrar los archivos de portada por `md5(mangaId)` (como YA hacen las portadas personalizadas, `CoverCache.kt:80-81`) y usar `coverLastModified` solo como invalidador, con reutilización de archivos existentes al migrar.

- **Alcance**: `CoverCache` + `MangaCoverFetcher` + Keyers + una migración de los archivos existentes en disco (renombrar `md5(url)` → `md5(mangaId)` consultando la URL guardada) — cambio estructuralmente mayor.
- **Motivo por el que NO se recomienda primero**: con la Propuesta A el síntoma desaparece (la URL no cambia en la DB salvo opción/refresco manual ⇒ la clave actual `"URL;timestamp"` ya queda estable) y no hay migración que pueda romper bibliotecas reales. La B aporta valor adicional solo si se quieren portadas inmutables incluso CON la opción activa — caso distinto y no pedido.
- **Nota**: la B por sí sola no evita la re-descarga cuando la URL cambia (la B cambia el nombre del archivo, no la decisión de invalidar), así que NO sustituye a la A para el síntoma reportado.

### Diagnóstico en dispositivo previo (barato, recomendado en paralelo)

Confirmar cuál fuente rota URLs antes/depués de una actualización: una sola consulta SQL (`SELECT id, title, remote_cover FROM manga WHERE favorite=1` antes y después — vía el export/inspección de la DB del debug del lector) o un `logcat` en `updateRemote`. Así la Propuesta A se valida contra el culpable real. **[NO VERIFICADO AQUÍ]**: las fuentes externas del usuario.

---

## 6. Decisiones que requieren al usuario

1. **¿Adoptar la Propuesta A** (respetar la opción en la aplicación de portadas), asumiendo que una portada nueva de verdad no se aplicará hasta activar la opción o refrescar el título a mano?
2. **¿O prefieres la B** (renombre por mangaId + migración), o A+B, o ninguna, tras leer los riesgos del §5?
3. **¿Añadir al fix un feedback visible** (p. ej. un log/toast cuando una URL distinta se descarta por la opción), para que la próxima ronda de dispositivo identifique de inmediato a la fuente que rota URLs?
4. **¿Ejecutar primero el diagnóstico de dispositivo del §5** (identificar la fuente concreta) y decidir el fix con ese dato, o ir directo al fix?
5. Para el registro histórico: este informe confirma que el comportamiento recordado (era Tachiyomi) era real y fue el refactor unificado (WorkManager → `UpdateMangaFromRemote`) quien abrió la puerta — ¿anclar esa lectura en la fila de PROBLEMAS si se abre fila correctiva?
