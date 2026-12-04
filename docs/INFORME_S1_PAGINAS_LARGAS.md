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
