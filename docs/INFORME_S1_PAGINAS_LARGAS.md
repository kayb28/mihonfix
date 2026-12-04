# INFORME_S1_PAGINAS_LARGAS — páginas largas SIGUEN comprimiéndose en el visor EXPERIMENTAL

> Orden del usuario 2026-12-04 «S1: páginas largas comprimidas» + enmienda v3 + repro con datos.
> Estado: base `54b3c80ff` (fork.46). Síntoma = la firma del Fallo F (fila cerrada como Corregido:
> mismo síntoma, fila NUEVA S1 — el Fallo F NO se reabre).

## 0. Reporte del usuario (sin interpretar)

- El problema de las páginas largas PERSISTE: el EXPERIMENTAL sigue COMPRIMIENDO (página alta
  escalada para caber en la ventana, en vez de fit-ancho+ventana legible). Lo había dado por
  resuelto (fork.42/43, ronda del visor) → regresión o caso no cubierto. Ventana sospechosa:
  fork.44 (validado) → main actual (push del 3-dic, traspaso tramo 1).
- Repro afianzada (enmienda v3): «Subiendo de Nivel 10.000 años en el futuro», cap. 373, pág. 2
  = JPEG 800×49740 (39.8MP, 20.9MB), archivo fuente INTACTO (guardado a Pictures verificado).
  **HQ y stock la pintan BIEN en el mismo dispositivo — solo el EXPERIMENTAL la comprime.**

## 1.0 Bisect de la ventana (§1.0) — qué cambió fork.44 → main

`git diff v0.21.3-fork.44..origin/main` sobre la ruta del lector: la ruta decodificar→colocar
del EXPERIMENTAL **NO cambió de conducta**:

- `LongStripFitPolicy.kt` movida de `app/` a `fork-core/` (traspaso): renombrado con 2 líneas
  (paquete + header). `AndroidxWebGpuSurfaceRenderer.kt`, `AndroidxWebGpuViewer.kt`,
  `PagedPagePlacement.kt`: **+1 import cada uno** (la nueva ubicación de la policy).
- Aditivo, sin tocar el EXPERIMENTAL: `TruncatedImageRecoveryPolicy.kt` (+53, Fallo D) y su
  wiring en `PagerPageHolder`/`WebtoonPageHolder` (los holders STOCK/HQ con Coil), más
  `retryAfterTruncatedImage` en `PageLoader` y `imageRecoveryAttempts` en `ReaderPage`.

**Conclusión §1.0:** sin regresión visible en la ruta sospechosa → la hipótesis pasa a caso no
cubierto (la validación V3 de fork.44 cubrió otra combinación imagen/modo que esta página).

## 1.0b Mapeo de pipelines (la jugada clave, enmienda v3) — para ESTA imagen 800×49740

**STOCK (WebtoonViewer + Coil/BitmapFactory)** — la pinta BIEN: Coil decodifica con
`inSampleSize` (submuestreo PROPORCIONAL: el aspecto se conserva) y el RecyclerView la coloca
fit-ancho. Sin tramo que pueda cambiar el aspecto.

**HQ (WebGpuViewer, librería ca.mpreg.webgpuviewer)** — la pinta BIEN:
`WebGpuViewer.decodeReaderPage` (`WebGpuViewer.kt:1247`) abre `ImageDecoder.open(input)`
(ca.mpreg.imagedecoder, la MISMA librería del EXPERIMENTAL) y su `nextWhole()`
(`:1404-1418`) hace `dec.decodeNext()` en bucle hasta el frame completo — **full-frame, sin
sampleSize** — y lo entrega a `Image(f.image, f.width, f.height…)` (`:1428-1434`): la librería
crea sus propias teselas internas (`TileRenderer`/`TileProfile` de ca.mpreg.webgpuviewer) y su
propia colocación fit-ancho con pan. **La ruta HQ demuestra en el dispositivo del usuario que
el decoder nativo PUEDE entregar el frame completo 800×49740 con sus dimensiones correctas.**

**EXPERIMENTAL (Androidx, la que falla):** `AndroidxWebGpuBaseViewer.decodeAndUpload`
(`AndroidxWebGpuBaseViewer.kt:681-691`) hace el mismo `ImageDecoder.open(stream)` +
bucle `decodeNext()` full-frame y pasa `full.width/full.height` **verbatim** a
`imageBackend.createFromImage` (`AndroidxWebGpuSurfaceRenderer.kt:1017`), que:
- lee el techo real del adapter con fallback a 8192 (`:1037-1040`, Fallo E/F ciclo 2) y planifica
  teselas: 800×49740 = **4 teselas** (techo 16384) o **7** (techo 8192) — ambas dentro del
  presupuesto `PARAMS_SLOTS = 12` (`:80`), con require fail-loud si no (`PagedPagePlacement.kt:49`);
- coloca: paginado `pageToTileQuads` (`:927`) → `PagedPagePlacement.quads` (`:43`) →
  `LongStripFitPolicy.place` (`:37`, `tallPage = fh·fitWidth > sh` en `:53` — fit-ancho+ventana
  para 800×49740 SIEMPRE que las dimensiones lleguen bien); continuo `drawVisible`
  (`AndroidxWebGpuContinuousViewer.kt:613-625`) — NDC fit-ancho dirigido por el aspecto.

**La divergencia exacta:** los tres visores derivan la colocación de las dimensiones que informa
el decoder; el EXPERIMENTAL ~~no tiene NINGÚN tramo fit-ventana entre el frame y la pantalla~~
~~Si las dimensiones llegan bien (como llegan al HQ con la misma librería), la página sale
legible~~ **[CORREGIDO 2026-12-05: FALSO para el CONTINUO — ver la nota fechada de abajo; el
PAGINADO sí era (y es) correcto con dimensiones correctas]**.

> **Nota fechada 2026-12-05 (ciclo 3, orden «PRIMERO: LECTURA DE CÓDIGO VERIFICADA»):** el
> párrafo de arriba, escrito por el agente del ciclo 1 antes de releer el visor continuo
> completo, **era FALSO**. El tramo fit-ventana EXISTÍA y existe desde el primer commit del
> modo continuo (`cac5014ff`, 2026-11-01): el piso de aspecto `.coerceAtLeast(0.05f)` en
> `relayout` y `pageHeightPx` (`AndroidxWebGpuContinuousViewer.kt:463` y `:665`) **apuesta la
> altura de documento en 20× el ancho de tira** — toda página más alta que 20× su ancho se
> aplasta verticalmente (la repro 800×49740, aspecto 0.0161: 67149 px reales, 21600
> colocados, 3.11× de aplastamiento) **VINIERA EL FRAME COMPLETO O EL FALLBACK PROPORCIONAL**.
> Ningún PR lo tocó (#58/#59 son solo decodificación). Ciclo 3 lo elimina
> (`ContinuousPageHeightPolicy`, serie roja `evidence/s1-ciclo3-red`).

## 1.1 Hipótesis (§1.1, enmienda v3 §1.1d) — qué queda vivo tras el mapeo

- **(a) Ruta degradada por lectura de límites (el «interruptor de R1»): DESCARTADA con ancla.**
  La lectura del techo (`createFromImage:1037-1040`, fallback `GpuTilePlanPolicy.kt:23` 8192)
  solo dimensiona TESLAS (`planTiles`, `GpuTilePlanPolicy.kt:74`); nunca interviene en la
  escala: `LongStripFitPolicy.place` no recibe límite alguno, `PagedPagePlacement.quads` y
  `drawVisible` tampoco. Un techo mal leído cambia 4→7 teselas (7 ≤ 12 ✓), no la colocación.
- **(b) Cadena con el Fallo D (decodificador fallando → recuperación): DESCARTADA con ancla.**
  La recuperación de stream truncado (`TruncatedImageRecoveryPolicy`, `recoverFromImageDecodeFailure`)
  solo está cableada en los holders STOCK/HQ (`PagerPageHolder`/`WebtoonPageHolder`, Coil); la
  ruta de decodificación del EXPERIMENTAL no pasa por ahí.
- **(c/d) El decoder real informa dimensiones equivocadas EN ESTE contexto: ÚNICA VÍA ABIERTA,
  y NO verificable en sandbox.** La firma del Fallo F (página entera encajada en la ventana)
  exige que la colocación reciba una altura ~28× menor que la real (para 800 de ancho en un
  viewport ~2400: `tallPage` solo se apaga con fh ≲ 1777). Con la API pública del decoder
  (`ca.mpreg.imagedecoder` 18, fuentes de Maven Central inspeccionadas): `open()` parsea la
  cabecera (ancho/alto en el constructor), `decodeNext()` devuelve el frame con su ancho/alto,
  y lanza `OutOfMemoryException` «si la imagen no cabe en memoria» — un JPEG de 39.8MP son
  151.6MB de píxeles RGBA. El EXPERIMENTAL sostiene además en vuelo el frame completo + 4–7
  texturas de tesela (hasta ~360MB transitorios), una ventana de memoria que el HQ no abre de
  golpe (su librería sube por dentro). Qué informa el decoder para ESTE JPEG en ESTA ventana —
  frame completo, frame degradado, o excepción — **solo puede decidirlo el log en dispositivo**
  (la librería es nativa y Android-only: los tests JVM usan decoders falsos con dimensiones
  perfectas — exactamente lo que no cubría este fallo, como señala la repro del usuario).

## 1.2 Veredicto (§1.2)

- **Caso no cubierto, no regresión** (§1.0: la ruta fork.44→main es imports + aditivo stock/HQ).
- **Modos afectados:** ambos comparten la misma entrada (las dimensiones del frame que informa
  el decoder, vía `PageImage.width/height` y `aspects[]`); si la entrada es errónea, paginado y
  continuo colocan mal con el mismo mecanismo. V6 cubre ambos (§3).
- **Causa:** sin el log en dispositivo no se puede afirmar más de lo probado: ~~la colocación del
  EXPERIMENTAL es correcta con dimensiones correctas (tests JVM + math arriba), el decoder
  entrega frames completos al HQ en el mismo dispositivo, y no existe tramo fit-ventana alguno
  en la ruta~~ **[CORREGIDO 2026-12-05: en el CONTINUO sí existía uno — el piso de aspecto 0.05
  (`AndroidxWebGpuContinuousViewer.kt:463/665`), un techo de altura de documento en 20× el
  ancho de tira: toda página más alta que 20× su ancho se aplastaba aunque el frame llegara
  perfecto; el PAGINADO sí es (y era) correcto con dimensiones correctas]**. El fix instala el
  observatorio que decide (los 3 valores) y una degradación PROPORCIONAL segura cuando el frame
  no es fiable.

## 2. Fix (§2) — rama propia, un cambio por commit

1. **Observatorio (lo que exige la enmienda):** cada decodificación de página grande (alto de
   cabecera > 8192) loguea los **3 valores en logcat**: las dimensiones REALES del archivo
   (parse de cabecera INDEPENDIENTE de píxeles, `ImageHeaderDimensionsPolicy` nueva — JPEG
   SOF/PNG IHDR/WebP VP8/GIF, bytes reales del stream reabierto), las INFORMADAS por el decoder
   (`dec.width/height` de la cabecera y `frame.width/height` del frame decodificado), y las
   USADAS por la colocación (las aceptadas). Divergencia → WARN con los tres valores: la
   divergencia exacta ES la causa, visible.
2. **Degradación proporcional (el contrato del HQ — nunca comprimir):** si el frame decodificado
   NO coincide con la cabecera del archivo (el decoder degradó/capó la decodificación) o
   `decodeNext` lanza `OutOfMemoryException`, se re-decodifica con `decode(region=null,
   sampleSize=2,4,8…32)` — el submuestreo nativo del propio decoder, PROPORCIONAL (aspecto
   intacto: legible a media resolución, como el HQ) — aceptando el frame solo cuando sus
   dimensiones son exactamente `ceil(cabecera/sample)`. A 32× todo JPEG cabe; si ni así
   cuadra, se acepta lo entregado con el WARN de los 3 valores (nunca peor que hoy).
3. **REGLA DURA:** intactos F (fit-ancho+ventana, `LongStripFitPolicy`), gap (V1), R2 de entrada
   (V2), hardening R1 (V3/V4), las policies de R2b en espera, y el comportamiento de las
   páginas normales (frame == cabecera → bit a bit: mismo frame, mismas dimensiones, sin log
   extra). Serie roja `evidence/s1-red` con los MISMOS tests contra las policies en forma
   baseline. Tests con un JPEG REAL 800×49740 (bytes reales generados, baseline y progresivo)
   para el parse de cabecera — el decoder real no corre en JVM (librería Android-only), y se
   documenta así.

## 3. Ronda de validación (§3 de la orden)

Punto **V6**: cap. 373 de «Subiendo de Nivel 10.000 años» legible SIN comprimir en el
EXPERIMENTAL (paginado y continuo), fit-ancho con ventana y pan — la página descargada
(archivo fuente INTACTO verificado por el usuario) sirve de referencia de tamaños. V1–V5 siguen
vigentes. El OK del usuario (uso diario / V6) cierra la fila.

## 4. Ciclo 2 (orden 2026-12-04 «busca y aplica soluciones + toma en cuenta el repo base de mihon»)

### 4.0 Re-reporte del usuario (sin interpretar)

- «El problema de las páginas largas sigue en la versión más reciente. Está vez te pediré a ti
  directamente que busques y apliques soluciones; también te pediré que tomes en cuenta el trabajo
  del repo base de mihon — si este problema también les pasa a ellos y cómo o si lo solucionaron.»
- Dos capturas (18:26:20 y 18:26:39, hora del dispositivo): la pág. **2/5** (la tira) con sus
  cuatro viñetas y márgenes visibles EN UNA SOLA pantalla, caras y globos achatados
  horizontalmente (la firma del Fallo F); la pág. **1/5** con proporciones normales.
- Nota honesta de cronología: las capturas se tomaron a las 18:26 hora del dispositivo; el sello
  local del usuario va ADELANTADO a UTC (sus órdenes de ejecuciones del 2026-12-03 UTC van
  firmadas «2026-12-04 UTC»), y fork.48 — la PRIMERA build con el fix del ciclo 1 — se publicó a
  las 19:53 UTC: las capturas son de ANTES de ese release (repro original, subidas con el
  re-reporte a las 21:27 UTC). El re-reporte se toma como válido; el log del observatorio
  (`adb logcat | grep "page 2:"`) sigue sin llegar — sigue siendo el dato que decidiría la causa
  nativa runtime.

### 4.1 Auditoría del wiring del ciclo 1 (lo que fork.48 realmente embarca)

- **La brecha:** el bucle de confianza del ciclo 1 contrasta el frame contra la cabecera del
  PROPIO decoder (`expectedSampledSize(dec.width, dec.height, sample)`, wiring del commit
  `bb9690c9d`), mientras el diseño de este informe (§2.1) y el contrato documentado de la policy
  («the ground truth the trust check is measured against», `ImageHeaderDimensionsPolicy.kt:7-9`)
  dicen la cabecera del ARCHIVO. El parse independiente solo llegaba al LOG, nunca a la decisión.
- **Dos escapatorias que aún podían colocar un frame achatado:** (a) un decoder que capa su
  propia cabecera a `open()` entrega un frame que CASA con esa cabecera capada → «confiable» →
  colocado; (b) el techo de muestreo («accepting it as delivered») aceptaba CUALQUIER frame,
  proporcional o no. La captura 2/5 del re-reporte es exactamente ese resultado.
- El contrato público de la librería (ca.mpreg:imagedecoder:18, fuentes de Maven Central
  inspeccionadas para este ciclo) dice que `decode(region=null, sampleSize=N)` devuelve
  exactamente ceil(w/N)×ceil(h/N) — proporcional por contrato — y `decodeNext()` el frame
  completo. Todo camino que honra el contrato termina proporcional: el síntoma exige un frame
  que VIOLA el contrato, y las escapatorias (a)/(b) eran por donde pasaba.

### 4.2 Upstream (lo que pidió el usuario): ¿les pasa? ¿cómo lo solucionaron?

- **SÍ les pasa (la clase del problema): mihon #3183 «Black space instead of image»** — webtoons
  altísimos (22.000 px+) cargados como UN bitmap vía Coil exceden el máximo de textura OpenGL
  (≈8.192 px) y el hardware renderer descarta el draw en silencio → página NEGRA (su síntoma; el
  nuestro es achatado: otro renderer, la misma frontera imagen-enorme vs. límites del hardware).
- **Su intento (PR #3190, CERRADO SIN MERGE por AntsyLich el 16-ago-2026 — NO está en la base
  v0.21.3 del fork; hallazgo de la revisión del usuario 2026-12-04, atribución corregida):**
  `ImageUtil.canUseHardwareBitmap(data)` — un peek de las dimensiones REALES antes de decodificar
  — y cuando exceden los límites, la página se enrutaría a SubsamplingScaleImageView (teselas de
  BitmapFactory) en vez del camino del bitmap único. La LECCIÓN que este fix aplica es del PR
  (cerrado sin aterrizar): **medir las dimensiones reales antes de confiar, y apartar la página
  del camino que no puede sostenerla.**
- Upstream tiene además «Split tall images» (ajuste de DESCARGAS: parte la tira en páginas al
  descargar; issues #3871/#4205/#556/#3117) — no aplica a la lectura online.
- Lo que protege al STOCK de ESTE fork es su PROPIO decoder de strips — ya en la base v0.21.3
  (del upstream base), NO herencia del PR #3190, que nunca aterrizó: el lector webtoon decodifica
  la página como PILA DE STRIPS (`WebtoonStripImageView` + `decodeStrips`, presupuesto
  MAX_PAGE_BYTES = 128MiB) — la página nunca existe como bitmap gigante único. Por eso STOCK
  pinta bien ESTA página en ESTE dispositivo.

### 4.3 Fix del ciclo 2 (rama `fix/fallo-s1-ciclo2`, un cambio por commit)

1. **La referencia de la confianza es la cabecera REAL del archivo** (el parse independiente,
   giro EXIF permitido); cabeceras que el parser no lee (AVIF/HEIF/JXL/JP2…) conservan la del
   decoder, como en ciclo 1. Cierra la escapatoria 4.1(a): un frame capado ya no casa con la
   referencia.
2. **Guarda de proporcionalidad en el techo** (`FrameDecodeTrustPolicy.acceptsDeliveredFrame`,
   tolerancia 1.25× con giro EXIF): un frame que conservó el aspecto se acepta como entregado
   (jamás peor que hoy); uno que NO lo conservó (la firma del Fallo F: ~28× desviado) JAMÁS se
   coloca.
3. **Fallback proporcional BitmapFactory** (`storeProportionalFallback`): la página se
   re-decodifica con `inSampleSize` proporcional — arranque
   `firstSampleFittingBudget` (32Mi px ≈ 128MiB ARGB, la filosofía del MAX_PAGE_BYTES del STOCK;
   OutOfMemoryError dobla el sample, como el bucle nativo). Es la MISMA respuesta que el upstream
   PROPUSO a esta clase (PR #3190, cerrado sin merge: BitmapFactory) y el único motor a mano
   proporcional POR CONSTRUCCIÓN e independiente del comportamiento runtime del decoder nativo. El OOM al techo
   también cae al fallback antes de rendirse. Solo si el fallback también falla se mantiene la
   conducta de hoy (el frame entregado, o el error original).
4. **Consecuencia estructural:** con la cabecera del decoder probada sana en este dispositivo
   (el STOCK la usa y pinta bien), TODOS los caminos terminan proporcional: frame completo
   confiable · muestreado confiable · proporcional al techo aceptado · NO proporcional →
   BitmapFactory. Una página achatada en el EXPERIMENTAL queda estructuralmente imposible, sea
   cual sea el comportamiento runtime del decoder nativo.
5. **REGLA DURA:** páginas normales bit a bit (frame == cabecera del archivo → el MISMO camino
   del ciclo 1, sin logs nuevos); F (fit-ancho+ventana), gap (V1), R2 (V2), hardening R1 (V3/V4)
   y las policies de R2b intactas con sus tests. Serie roja `evidence/s1-ciclo2-red`: las dos
   decisiones nuevas en forma baseline (aceptar-siempre / presupuesto siempre 1 = conducta
   fork.48) + los MISMOS tests → fallan.
6. **Límite documentado del fallback:** BitmapFactory no aplica el giro EXIF (el camino nativo
   sí cuando está sano — el mismo trade-off que asumió el upstream en su ruta SSIV, que tampoco
   gira). El observatorio intacto: divergencias y fallback dejan los 3 valores en logcat.

### 4.4 Qué NO afirma este ciclo

Sin el log del dispositivo, la causa nativa runtime sigue [I] (¿decoder que capa su cabecera a
`open()`? ¿`decodeNext` que degrada en esta ventana de memoria?): este fix elimina TODAS las
vías por las que ese comportamiento desconocido podía acabar en página achatada — cualquiera de
ellas termina ahora en la guarda o en el fallback. `adb logcat | grep "page 2:"` sobre la build
que incluya este merge sigue siendo el instrumento que decide la causa raíz nativa (ronda V6).

## 5. Ciclo 3 (orden del usuario 2026-12-05 «PRIMERO: LECTURA DE CÓDIGO VERIFICADA (obligatorio antes de diagnosticar)»)

### 5.0 Re-reporte del usuario (sin interpretar)

- «El problema de las páginas largas sigue» tras fork.49; borrar la caché de la app tampoco
  cambió nada. Hipótesis del usuario a verificar: «si el decoder devuelve el frame completo y
  correcto, el código nuevo no se ejecuta, y la compresión viene de la COLOCACIÓN o de la
  ESCALA MÍNIMA, que ningún PR tocó».
- Fallo NUEVO reportado (fuera de alcance de esta fila): al cambiar varias veces el modo de
  lectura dentro del mismo capítulo, la app bloquea los gestos de retroceso, la interfaz del
  sistema se reinicia (widgets recargados, pantalla negra momentánea) y la app queda cerrada
  del todo → **fila propia nueva en `docs/PROBLEMAS.md`** (no se arregla en este ciclo).

### 5.1 Lectura verificada (el paso «PRIMERO» de la orden — todo leído en ESTA sesión)

**Verificado (archivo:línea, leído íntegro en main `d241355ed` / fork.49):**

1. **El piso de aspecto es real y está en la COLOCACIÓN del continuo:**
   `AndroidxWebGpuContinuousViewer.kt:463` (`relayout`) y `:665` (`pageHeightPx`) —
   `pageWidth / (aspects[page] ?: DEFAULT_PAGE_ASPECT).coerceAtLeast(0.05f)`. Piso 0.05 =
   techo de altura de documento en **20× el ancho de tira**. La repro 800×49740 (aspecto
   0.0161 < 0.05) se coloca en 21600 px en vez de 67149 px → **aplastada 3.11×** aunque el
   frame llegue perfecto o el fallback BitmapFactory entregue su marco proporcional.
   Introducido en `cac5014ff` (2026-11-01, primer commit del modo continuo). **Ningún PR lo
   tocó: los diffs de #58 y #59 (leídos completos) solo tocan `AndroidxWebGpuBaseViewer.kt` +
   policies + tests + docs — CERO archivos de colocación.** La hipótesis del usuario queda
   CONFIRMADA para el modo continuo.
2. **El PAGINADO no tiene piso ni ajuste-entero:** `fork-core/src/main/kotlin/fork/core/
   reader/LongStripFitPolicy.kt:37-87` — rama `tallPage` (`:53` `fh·fitWidth > sh`): fit-ancho
   (`scaleX=z`, `:60`), ventana anclada arriba (`:64`) y pan acotado (`:80-85`), con su test
   real (`PagedPagePlacementTest`); ruta cableada en `AndroidxWebGpuSurfaceRenderer.kt`
   `pageToTileQuads`→`PagedPagePlacement.quads`→`place`. Con dimensiones correctas, el
   paginado SIEMPRE coloca fit-ancho.
3. **El continuo deriva TODO de `aspects[]`** (`AndroidxWebGpuContinuousViewer.kt:387-397`
   `onPageStored`: `image.width/image.height`; `:442-476` `relayout`; `:631-665` `drawVisible`
   y `pageHeightPx`): sin otro punto de escala. `DEFAULT_PAGE_ASPECT=0.7` (`:57`) solo es
   placeholder mientras no llega la textura.
4. **La ruta de decodificación fork.49** (`AndroidxWebGpuBaseViewer.kt:718-827`): frame
   completo (`decodeFullFrame` `:830-837`, bucle `decodeNext`), confianza contra la cabecera
   REAL del archivo (`:722-727`), re-muestreo 2…32 (`FrameDecodeTrustPolicy.nextSample`),
   guarda de proporcionalidad al techo (`acceptsDeliveredFrame`) y fallback BitmapFactory
   (`storeProportionalFallback` `:855+`). La página 2/5 CON UN DECODER QUE RESPETA SU
   CONTRATO ejecuta la rama confiable → `storeDecoded` → `createFromImage(full.image, 800,
   49740)` — y AUN ASÍ el continuo la aplasta por (1).
5. **Teselas GPU:** `AndroidxWebGpuSurfaceRenderer.kt` — techo pedido 16384 (`:106`), lectura
   real del adapter con fallback spec 8192 (`createFromImage:1037-1040`), `planTiles`
   (`GpuTilePlanPolicy.kt:74-89`): 800×49740 = 7 teselas a 8192 / 4 a 16384, ≤
   `PARAMS_SLOTS=12` (`:80`) con fallo-alto (`:1049`).
6. **Firmas reales del decoder (fuentes vendorizadas leídas, ca.mpreg:imagedecoder:18 ==
   versión del build, `gradle/libs.versions.toml:44`):** `decodeNext(): Frame`
   (`ImageDecoder.kt:245`), `decode(region: Rect?, sampleSize: Int)` (`:307` — región en
   coordenadas ORIENTADAS, `:347-358` la valida dentro de ancho×alto; sampleSize nativo JPEG
   `:289-297`), `OutOfMemoryException` en vez de `OutOfMemoryError` (`:141`). El visor HQ del
   repo usa el MISMO `decodeNext` full-frame (`WebGpuViewer.kt:1247/1404-1418/1521-1532`) y su
   librería (`ca.mpreg:webgpuviewer:58`, `Image.kt:37-39`) toma los píxeles+dims verbatim.
7. **Upstream mihonapp/mihon main (leído directo, no de memoria):**
   `WebtoonPageHolder.setImage` → `ReaderPageImageView.Config(minimumScaleType =
   SCALE_TYPE_FIT_WIDTH)` (WebtoonPageHolder.kt L174-178) + `processStripImage` (L166); el
   lector webtoon de coils va por strips: `ReaderPageImageView.kt` L195-197/L337-371
   (`webtoonStrips(true)` → `WebtoonStripImageView`); el DECODER de strips de Coil ES
   ca.mpreg.imagedecoder (`data/coil/ImageDecoder.kt` L5): `decodeStrips` (L97-150) decodifica
   el frame nativo completo UNA vez con sample proporcional (`dec.decode(null, decodeSample)`
   L116; presupuesto `MAX_PAGE_BYTES=128MiB` L177, strips de `STRIP_BYTES=4MiB` L176, ancho
   ≤`MAX_STRIP_WIDTH=4096` L178) y copia bandas — upstream rechazó la región por banda por
   CPU («per-strip regions would re-decode the rows above each», L91). El paged NO-tira usa
   `SubsamplingScaleImageView` + `ImageSource.inputStream` (ReaderPageImageView.kt L322) y su
   escala mínima por defecto es CENTER_INSIDE (L446) — el ajuste-entero existe PERO solo en
   modo página. El stock de ESTE fork es idéntico en todo lo citado (WebtoonPageHolder.kt:195/
   :205, data/coil/ImageDecoder.kt:106-136/192-196 del repo).

**Hipótesis NO verificada (no puede decidirse desde el código):**

- [I] **Qué entrega `decodeNext` en ESTE JPEG en ESTE dispositivo en el contexto del
  EXPERIMENTAL** (el decoder es nativo; el observatorio de #58/#59 dejó líneas en logcat pero
  Ken no tiene PC y nadie las leyó). Las capturas pre-fork.48 (VLM: tira entera en una sola
  pantalla, globos elípticos) SON compatibles con un frame entregado aplastado
  (~800×1777, la firma del Fallo F) — pero también con otros modos/anchos de pantalla; sin
  S1DIAG no se afirma. Lo verificable del código: con frame completo, #59 no se ejecuta
  (rama confiable) y la página sale aplastada IGUAL por (1) — la observación «sin cambios»
  del usuario en TIRA CONTINUA queda explicada por la COLOCACIÓN, sin necesidad de la
  hipótesis [I].

### 5.2 Respuestas directas (lo que pide el ENTREGABLE)

1. **Paso 1 — ¿dónde puede quedar la escala por debajo del fit-ancho?** SOLO en el continuo:
   `AndroidxWebGpuContinuousViewer.kt:463` y `:665` (`.coerceAtLeast(0.05f)`). Condición
   exacta: página con aspecto (ancho/alto) < 0.05, es decir, más alta que 20× su ancho — la
   repro (0.0161, 62.2×) cae de lleno. El techo de altura = 20× el ancho de tira equivale a
   una escala mínima implícita ABAJO del fit-ancho (3.11× menos para la repro). El paginado
   no tiene ninguna (LongStripFitPolicy, apartado 5.1-2).
2. **Paso 2 — qué rama ejecuta la página 2:** con el decoder respetando su contrato
   (documentado y demostrado por el HQ en el mismo dispositivo con el mismo `decodeNext`):
   la rama CONFIABLE del bucle full-frame (`storeDecoded` → frame 800×49740 → teselas 4-7) —
   las ramas de #58/#59 (re-muestreo, guarda, fallback) SOLO se activan si el decoder falla o
   entrega dimensiones que no casan. Y en TIRA CONTINUA el resultado visual es aplastado
   IGUAL en todas las ramas (5.1-1). Qué ejecutó REALMENTE en el teléfono de Ken: no decidible
   sin instrumentación → S1DIAG (5.4) es el instrumento.
3. **Paso 3 — tabla upstream:** apartado 5.3.

### 5.3 Tabla de diferencias con upstream (leído de mihonapp/mihon main)

| Punto | Upstream (mihonapp/mihon main) | EXPERIMENTAL de este fork (fork.49) | Ciclo 3 |
| --- | --- | --- | --- |
| (a) Escala mínima en tira | `SCALE_TYPE_FIT_WIDTH` (WebtoonPageHolder L174-178); SSIV nunca reduce por debajo de fit-ancho: la página alta se RECORRE | Continuo: PISO de aspecto 0.05 = techo de altura 20× el ancho → aplasta 3.11× la repro (5.1-1). Paginado: fit-ancho+ventana propio (`LongStripFitPolicy`), paridad | **Arreglado**: policy pura `ContinuousPageHeightPolicy`, fit-ancho para CUALQUIER aspecto, misma forma que el `onMeasure` del stock (WebtoonStripImageView.kt:88) |
| (b) Decodificación por regiones vs frame completo | Tira: UNA decodificación nativa completa del frame (`decode(null, decodeSample)`, L116) + copia por bandas a strips de 4MiB — el frame nativo completo SÍ existe una vez; eligió CPU sobre memoria. Página: SSIV tiles por región | SIEMPRE frame completo (159MB ARGB para la repro) + teselas GPU; #59 añadió fallback BitmapFactory (frame ~40MB) | **Nueva ruta por regiones**: bandas = las propias teselas GPU, `decode(region, sampleSize)` por banda (26-52MB máx en CPU), el frame completo jamás existe; la banda infiel CEDA al bucle full-frame de fork.49 (jamás peor) |
| (c) Cómo se recorre la página alta | Tira: RecyclerView con strips apilados (WRAP_CONTENT por aspecto; `WebtoonStripImageView.onMeasure` = fit-ancho exacto). Página: pan de SSIV | Continuo: documento propio (floats, sin medir Compose) + anclajes R2/R2b. Paginado: ventana superior + pan con pase solo en el borde | Sin cambios de recorrido en ciclo 3 (ya era correcto); solo la FORMA de la página (a) y la memoria (b) cambian |

### 5.4 Fix del ciclo 3 (rama `fix/fallo-s1-ciclo3`, PR SIN MERGE hasta orden)

1. **Colocación continua = fit-ancho para cualquier aspecto** (commit `fix(s1)`): policy pura
   `ContinuousPageHeightPolicy.pageHeightPx` (piso ELIMINADO; aspecto degenerado → placeholder
   0.7) cableada en `relayout` y `pageHeightPx`; el overlay MEDIBLE clampea a
   `MAX_OVERLAY_PX=262143` (el límite de Constraints del crash de la build 39) sin tocar el
   documento GPU. Serie roja: `evidence/s1-ciclo3-red` (la policy en forma baseline —el piso—
   + los tests del CONTRATO; los MISMOS tests, ver run en el cuerpo de la PR).
2. **Decodificación por regiones** (commit `feat(s1)`): páginas que necesitan >1 tesela GPU con
   cabecera del decoder consistente con la del archivo (`RegionDecodePolicy` pura, tests con
   los BYTES REALES de los fixtures 800×49740 baseline+progresivo) decodifican banda por
   banda (`decode(region, sampleSize)` — la firma verificada de 5.1-6) y suben cada banda a
   su textura ANTES de cerrar su frame: 26-52MB máx en CPU en vez de 159MB. Escalera de
   confianza POR BANDA (re-muestreo proporcional en OOM); banda NO proporcional al techo →
   cede al bucle full-frame.
3. **Fallback BitmapFactory (#59): retirado DONDE la ruta por regiones lo sustituye, y SOLO
   ahí** (justificación de la orden): en la ruta por regiones el frame completo jamás se
   decodifica, así que el fallback (que existe para rescatar un frame full-frame no
   proporcional) es inalcanzable por construcción — y ejecutarlo ahí reabriría la ventana de
   159MB que la ruta existe para evitar. DONDE la ruta por regiones no corre (cabecera del
   decoder INCONSISTENTE con la del archivo — el escenario de cabecera capada de 4.1 — o
   formatos sin parse independiente), el bucle full-frame de fork.49 con su escalera Y su
   fallback BitmapFactory queda INTACTO: jamás peor que fork.49 en ningún caso.
4. **S1DIAG — el observatorio EN la app** (commit `feat(s1)`): preferencia «Diagnóstico S1
   (páginas largas)» en los ajustes del lector de tira, **DESACTIVADA por defecto** (apagada =
   cero líneas nuevas: páginas normales bit a bit). Encendida: cada rama deja UNA línea
   (`decode route=region|full-frame`, bandas, trusted/accepted/fallback, `continuo
   aspect/pageHeight/surface`, `paginado frame/fit/offset`) al tag **S1DIAG** de logcat Y a
   `filesDir/s1diag.log`, compartible con la fila «Compartir diagnóstico S1» (ACTION_SEND) —
   **Ken comparte el archivo desde el propio teléfono, sin PC**.
5. **REGLAS DURAS respetadas:** F/gap/R2/R1/R2b intactos con sus tests (F = LongStripFitPolicy
   intocado; el cambio de (1) es SOLO el continuo y para aspectos <0.05, páginas normales bit
   a bit); sin mezclar el fallo de cambio de modo (fila nueva aparte); un cambio por commit.

### 5.5 Qué NO afirma este ciclo

- La causa [I] nativa runtime (qué entrega el decoder en el dispositivo) sigue sin decidir —
  pero YA NO HACE FALTA para la corrección visual: (1) arregla la colocación viniera el frame
  como viniera, y la ruta por regiones (2) hace infiel-al-rectángulo al decoder en la ruta de
  páginas altas. S1DIAG (4) es el instrumento que la cerraría si Ken comparte el archivo.
- La validación V6 (Paso 3 de la orden): sobre una build que incluya este merge, AMBOS modos
  del EXPERIMENTAL, con la página 2 del cap. 373 — y ahora también: abrir la fila de ajustes
  del lector de tira → «Diagnóstico S1» ON → leer la página → «Compartir diagnóstico S1» y
  pegar el texto compartido en el chat (esa línea `decode route=…` y las de colocación
  RESPONDEN el [I] sin PC).
