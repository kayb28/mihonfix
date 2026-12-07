# INFORME_CONTINUIDAD_CODIGO.md — Parte G: continuidad del código entre sesiones (ventana acotada)

> **Orden:** code(61), sello `[USUARIO | 2026-12-06 | Parte G acotada — continuidad del código
> entre fork.41 y la punta; informe + push docs-only; prohibido corregir código]`.
> **Objeto:** `kayb28/mihonfix`, clon fresco de solo lectura + API autenticada (token solo en
> memoria, nunca a disco nuevo ni impreso). Sin fixes, sin ramas de código, sin merges.
> **Leyenda:** **[V]** verificado contra fuente accesible (clon/git/API/ejecución) · **[I]**
> inferencia razonada, declarada · **[N]** no recuperable — vacío documentado. Un vacío
> documentado vale más que una reconstrucción inventada.
> Scripts del análisis: `scripts/` del sandbox (g1_intencion_vs_diff.py, g2_releases.py,
> g3_alcance_modo.py; reproducibles sobre cualquier clon — ver G5).

---

## §0 Resumen ejecutivo

- **El síntoma del usuario («builds con líneas perdidas o agregadas entre sesiones») se
  cuantifica como 3 eventos de pérdida TRANSITORIA en 61 unidades de auditoría (~5 %), todos
  recuperados antes de llegar a la punta de main** [V]. La punta final de main contiene TODO lo
  declarado: 0 ficheros de código no declarados, 0 declaraciones de código ausentes, y las 20
  releases de la ventana verificadas una a una (tag == asset APK == commit del bump) [V].
- **La pérdida vive en la capa rama/sesión, no en main:** un fix-up commiteado en la rama
  equivocada por «un checkout ausente» (gemelo `b8b84a1ee`/`3a383800a`, ambos en main vía
  merges distintos) [V]; un push que no llevó todo lo previsto (citas exactas de P6/P7 solo en
  el chat previo — [N] en el repo) [V de la huella]; y la entrega docs del PR #69 escrita por
  la sesión SIGUIENTE porque la 2-de-2 «cerró por límite de contexto justo tras el merge» [V].
- **Causa infraestructural documentada 3 veces:** «el sandbox del agente amaneció restaurado a
  un punto pre-fork.50 — el clon local se RESINCRONIZÓ con el remoto» (REGISTRO.md:2157/2185/
  2209/2264) [V]. El sandbox pierde estado; el remoto no; la pérdida ocurre al re-derivar.
- **Control G3 superado:** el método de alcance-por-modo detecta fork.53 (constante uniforme
  `ROUTE_KILLED_RUTA_B`, ciega al modo) como positivo conocido y ve su revertido por modo
  (fork.55, `routeKilled(mode)`) [V]. En la ventana, la clase fork.53 tiene UN solo miembro
  real (el propio fork.53, PR #63); el resto de decisiones «ciegas» son de ámbito legítimo
  (geometría/dispositivo) [V].
- **G4 (evidencia estática, no cierre):** los 3 síntomas de dispositivo tienen cadenas de
  activación exigentes y silenciosas — el flag hi-res nace **OFF por defecto**, el «overlay
  del paginado» ES el overlay hi-res (sin él no pinta nada, ni marco), y el botón S1DIAG
  comparte vacío mientras el observatorio esté OFF (no-op por diseño) [V estático; hipótesis
  [I] para cada ciclo correctivo propio].

---

## §1 Ventana y unidad declaradas

- **Ventana:** `1888789b4` (punta de `v0.21.3-fork.41`, 2026-11-30 20:03 UTC) → `5fa9184fd`
  (punta de main al evaluarse; push 2026-12-06 16:43:37 UTC, verificado por API; el remoto no
  se movió durante la auditoría) [V].
- **Unidad de auditoría:** merge-commits y pushes directos a main (línea first-parent):
  **61 unidades = 26 merges + 35 directos** (30 docs-only + 5 bumps/`chore`) [V: git log
  --first-parent; los 26 merges re-contados uno a uno]. Las ~1000 runs de CI NO son la unidad
  y no se enumeran (§3 de la orden).
- **Método G1:** diff REAL de cada unidad contra su primer padre (`git diff sha^1 sha`),
  separando hunks de docs (`.md`) de hunks de código (`.kt/.kts/.gradle/.yml`), comparado con
  lo DECLARADO (mensaje de merge/commit completo + tramo de REGISTRO + CHANGELOG de la
  entrega). Script persistido y reproducible.

---

## §2 G1 — Intención vs diferencial (ventana fork.41 → punta)

### G1.1 Recuento total por tipo (el dato que cuantifica el síntoma)

| Clasificación | Unidades | Recuento |
|---|---|---:|
| **(iii) coherente** — el diff de código corresponde a lo declarado (mensaje + REGISTRO + comentarios in-code citando orden/PR) | 58 de 61 | **95 %** |
| **(i) código NO declarado en la punta** («líneas de más») | 0 | **0** |
| **(ii) declarado ausente** («líneas de menos») — recuperado antes de la punta | 3 eventos (ver G2) | — |
| **(iv) no evaluable** — declaración solo en chat de sesión previa | 2 citas exactas | [N] |

Detalle [V]:
- Las 30 unidades docs-only y los 5 bumps (`251b7cf51`, `b5306cef6`, `46fecb0c1`,
  `9346258c8`, `13ad254e7`) tocan exactamente lo que declaran (bump + marcadores en el mismo
  commit, Regla 1; el Gradle del bump se declara por convención).
- De los 26 merges, 25 llevan mensaje propio exhaustivo (ficheros, política, serie roja,
  fix-ups, bump, fila de PROBLEMAS) y su diff coincide; **1 merge** (`4a11db30b`, PR #45)
  usa el mensaje por defecto de GitHub («Merge pull request #45 from…»), sin declaración
  propia — la declaración vive en el título del PR, el tramo de REGISTRO y los comentarios
  in-code («Fallo F ciclo 2 (orden del usuario 2026-12-02, §1.1)…» en el propio diff) [V].
  Clasificado (iii) con esa nota: la anomalía es de declaración, no de código.
- Los ficheros que el heurístico marcó como «no mencionados» (p. ej. `ReaderActivity.kt`,
  `AndroidxWebGpuSurfaceRenderer.kt` en PR #45; `HttpPageLoader.kt` en PR #57) se revisaron
  hunk a hunk: **todos** llevan comentario citando la orden/ciclo que los declara (PR #57:
  «R2b FIX B (orden 2026-12-02 + enmienda v2)» dentro del propio diff) [V].
- Los tokens declarados ausentes del heurístico eran ruido (palabras del español); los
  símbolos reales declarados aparecen todos en los diffs de sus merges [V].

### G1.2 Tabla por unidad (resumen; ancla = sha o archivo:línea)

| Unidad | Tipo | n.º ficheros código | Clasif. | Ancla / nota |
|---|---|---:|---|---|
| `6ace1da9b` | docs | 0 | (iii) | docs cierre orden 12-02 |
| `4a11db30b` PR #45 | merge | 5 | (iii) nota | mensaje GitHub por defecto; declaración en PR/REGISTRO/comentarios in-code [V] |
| `251b7cf51` | bump | 1 | (iii) | bump 41→42, Regla 1 |
| `670895647`…`33a964a53` | docs ×6 | 0 | (iii) | entregas/cierres docs |
| `b8a989b09` PR #46 | merge | 1 | (iii) | portadas A′ + bump 42→43 dentro |
| `214866df4` PR #48 | merge | 8 | (iii) | 0-gap + R1 viewport-culling; nuevos `Continuous*Policy` con cabecera «Regresiones visor R2 (orden 2026-12-02)» |
| `e3314af82`–`415881494` PR #47/#49/#50/#51 | merges | 0 (solo .kt nuevos vía rama: 4–7) | (iii) | A1/A3/A4/traspaso; ficheros nuevos = la feature declarada |
| `b5306cef6`/`46fecb0c1`/`9346258c8` | bumps | 1 | (iii) | Regla 1 |
| `ae5451d03` PR #52 | merge | 7 | (iii) | Fallo D recovery policy nueva |
| `1ad7e0bd7` PR #53 | merge | 13 | (iii) | migración 3 policies a fork-core («3 escaladas con alcance») |
| `54b3c80ff` | chore | 0 (quita .pyc) | (iii) | «add -A los arrastró» — declarado y revertido |
| `b82d3b747` PR #57 | merge | 5 | (iii) | R2b; `HttpPageLoader` = «R2b FIX B» in-code |
| `788515ec6` PR #58 | merge | 5 | (iii) | S1 observatorio; `FrameDecodeTrust`/`ImageHeaderDimensions` nuevas = el diagnóstico S1 declarado en el tramo |
| `66a84894a` PR #59 → `0676e0e14` PR #71 | merges (12) | 1–11 | (iii) | S1 ciclos 2–5, RUTA B, P2–P8, Fallo A zoom, doble piso; todos con mensaje exhaustivo |
| `3a383800a` (en rama P6) / `b8b84a1ee` (en rama P7) | branch | 2 / 1 | **(i)/(ii) gemelo** | el MISMO mensaje con parches distintos; «el fix-up anterior quedó en la rama equivocada por un checkout ausente» (mensaje de ambos) [V] |
| `21d6c7bed` | docs | 0 | **(ii) deuda** | ENTREGA TARDÍA PR #69: «la sesión … cerró por límite de contexto justo tras el merge … su commit de entrega nunca se escribió» [V] |

**Lectura G1:** la disciplina de declaración es excepcional (95 % coherente con
autodeclaración in-code); los «líneas de más/menos» del usuario NO son código colado en main
— son **trabajo duplicado/retrasado en la capa rama/sesión**, siempre documentado, siempre
recuperado [V].

---

## §3 G2 — Ventanas sospechosas (sistemático dentro de la ventana)

### G2.1 Las cuatro anclas conocidas, auditadas

**(a) fork.53 agregado / fork.55 revertido [V].** El kill-switch UNIFORME entra por el merge
PR #63 `f2c09ccf8` (rama `fix/s1-ruta-b`): el diff añade `val ROUTE_KILLED_RUTA_B = true` en
`RegionDecodePolicy.kt` («never planned, on any device» — ciega al modo). El revertido por
modo entra por PR #65 `494814cb2` (commit de rama `48b66f594`): `routeKilled(mode)` /
`singleTileGuaranteed(mode)`, «la constante uniforme ROUTE_KILLED_RUTA_B muere», y el cable
`decodeAndUpload` lee el MODO «que viaja CON el visor desde el toViewer (inmutable por vida
del visor)». La cita del usuario («el kill-switch uniforme degradó el horizontal sin querer»)
vive en el tramo P2 del REGISTRO: REGISTRO.md:2264, etiquetada `[V usuario]`, entregada por
`bf977d86e`. El SHA final de main contiene lo que la documentación dice [V: diff actual +
KDoc `TallPageHiResPolicy.kt:17-19`].

**(b) fix-up P6 «no llegó al remoto» / cherry-pick P7 «pipe a tail enmascaró el exit» [V la
huella, N la cita].** Las frases exactas NO existen en ningún documento del repo (grep en
REGISTRO/CHAT_EQUIPO/mensajes de merge/entrega: 0 coincidencias) — viven solo en el chat de
sesiones previas [N]. Sus HUELLAS sí están y se verifican:
- **Gemelo checkout-ausente:** `b8b84a1ee` (padre `7fc431b025`, rama P7) y `3a383800a`
  (padre `a5662e122`, rama P6), ambos 2026-12-06 06:40, con el MISMO mensaje — «los dos
  imports … y el bloque de SourcePagingSource.kt … (el fix-up anterior quedó en la rama
  equivocada por un checkout ausente — documentado)». Los parches NO son iguales
  (patch-id distinto): `b8b84a1ee` solo `SourceRepositoryImpl.kt`; `3a383800a` ese cambio +
  `SourcePagingSource.kt` — el segundo REHACE el trabajo del primero en la rama correcta.
  Ambos son ancestros de main (P7 llegó vía `748c2fc98`, P6 vía `65ea838ec`): el cambio vive
  DUPLICADO en la historia y el coste fue trabajo doble [V].
- **Cherry-pick documentado:** `50542d7ea` (en main, PR #56 v2) lleva el trailer «(cherry
  picked from commit `347a2d1e`…)» y `347a2d1e` NO está en main — es la punta de la rama
  `infra/checker-regla2-endurecida` (v1), superada por v2 con el contenido conservado [V].
- **Sandbox restaurado 3×:** «el sandbox del agente amaneció restaurado a un punto
  pre-fork.50 — el clon local se RESINCRONIZÓ con el remoto antes de tocar nada» en
  REGISTRO.md:2157, 2185, 2209 y 2264 («TERCERA vez»); la regla de reanudación vive en
  CHAT_EQUIPO.md:347 [V]. El remoto nunca estuvo afectado.

**(c) sesión PR #69 cerró antes de su commit de entrega [V].** REGISTRO.md:2366-2369 y el
commit `21d6c7bed`: «la sesión de agente 2 de 2 (bloque P2→P8) cerró por límite de contexto
justo tras el merge 748c2fc98 + release v0.21.3-fork.59: su commit de entrega … nunca se
escribió. Este commit la salda.» El merge y la release SÍ estaban (el push del merge llevó el
bump + release); lo perdido fue solo la entrega docs, saldada 6 horas después [V].

**(d) harness kotlinc (I2) e informe del primer chat [V de la ausencia, N del artefacto].**
- Harness: el correctivo I2 documenta «el harness se perdió con el sandbox»
  (INFORME_CORRECTIVO.md:50); su commit `de651e7b` (2026-11-30 16:40) es PRE-ventana (la
  ventana abre 20:03) → fila de fuera-de-ventana para el código; la documentación del vacío
  está [V].
- Informe del primer chat: «1b = C+: informe perdido del primer chat — no reconstruir, nota
  honesta» (CHAT_EQUIPO.md:30) [V documentado, artefacto [N]].

### G2.2 Patrones gemelos buscados en toda la ventana

- Mensajes con «re-push / cherry-pick / conflicto / pipe / exit / checkout ausente /
  rama equivocada»: 3 unidades con señal real — el gemelo (arriba), el cherry-pick
  `50542d7ea`, y «conflictos de append resueltos conservando TODAS las entradas
  (resolver_append head_first)» en el merge PR #67 `5ba087abb` (conflictos de MERGE
  declarados y resueltos — normal) [V].
- **Ramas cuya punta NO está en main:** 35 ramas fuera; de ellas, 28 son `evidence/*`
  (NUNCA se mergean por diseño) y 6 son pre-ventana (fila §8). In-ventana y relevantes:
  `infra/checker-regla2-endurecida` (v1, contenido conservado vía cherry-pick) y
  `correctivo/compactacion-docs` (PR #44, SIN MERGE por diseño hasta orden del usuario) [V].
- **Trabajo documentado en REGISTRO sin merge correspondiente:** único caso in-ventana =
  el PR #44 (compactación, abierto a propósito); todo lo demás del bloque P2→P8 está
  mergeado [V].
- **Releases vs BUILD-INFO (API, 20/20):** para cada `v0.21.3-fork.42`…`fork.61`: el sha del
  tag == sha del asset APK (`MihonFix-…-build-<sha7>-…`) == commit de main que porta
  `versionCode = N` (verificado contra `app/build.gradle.kts` del sha) — 20 OK, 0 fallos;
  ninguna release sin `BUILD-INFO.txt` [V: script g2_releases.py + API]. Tabla completa en
  la salida del script.

---

## §4 G3 — Alcance por modo (clase fork.53) + CONTROL obligatorio

### G4.3.1 CONTROL (resultado: método VÁLIDO a nivel de decisión)

- **Granularidad de commit: INSUFICIENTE — se declara.** El heurístico por-commit marcó
  `f2c09ccf8` como «✓» (falso positivo: el merge trae tests y ficheros con palabras de modo
  que enmascaran la decisión). La orden exige declararlo si el método no detecta fork.53, y
  a ese nivel NO lo detecta [V honesto].
- **Granularidad por DECISIÓN (constante/función añadida en ficheros de visor): SÍ
  detecta ambos positivos conocidos** [V]:
  - fork.53 (`f2c09ccf8`): «✗ CIEGA (sin modo) — constante bool ROUTE_KILLED_RUTA_B
    [RegionDecodePolicy.kt]» + «✗ CIEGA — fun fallbackStartSample(…) [SingleTileFramePolicy.kt]».
  - fork.55 (`494814cb2`): «✓ mode-aware — fun routeKilled(mode: ReadingMode)» y
    «✓ mode-aware — fun singleTileGuaranteed(mode: ReadingMode)».

### G3.2 Inventario de la ventana (16 decisiones de degradación/activación en visores)

16 decisiones detectadas: 7 mode-aware, 9 «ciegas». Clasificación final de las 9:

| Decisión ciega | Unidad | Veredicto |
|---|---|---|
| `ROUTE_KILLED_RUTA_B` (constante uniforme) | PR #63 `f2c09ccf8` | **✗ REAL — la clase fork.53** (agregado fuera de alcance; revertido por fork.55) [V] |
| `fallbackStartSample(bounds…)` | PR #63 `f2c09ccf8` | ✗ miembro de la misma clase (sus guardas se condicionaron al modo en fork.55) [V] |
| `decodeFullFrame` / `storeDecoded` | PR #58 `788515ec6` | ✓ legítimo: pipeline de decode global (sin semántica de modo) [I justificada] |
| `firstSampleFittingBudget(width,height,maxPixels)` | PR #59 `66a84894a` | ✓ legítimo: presupuesto de píxeles global [I] |
| `createPageFromTiles` / `releaseRegionTiles` / `tilesFor` | PR #60 `6955ec371` | ✓ legítimo: geometría de la ruta por regiones (el GATE de modo vive en `routeKilled(mode)` del call-site) [V] |
| `shouldDegrade(openDevices, threshold)` | PR #64 `8c21813ed` | ✓ legítimo: ámbito DISPOSITIVO (fuga de GPU), no modo [V: GpuDeviceLeakPolicy] |

Unidades de visor de la ventana: 16 de 61 (PR #45, #48, #51, #53, #57, #58–#65, #70, #71).
El eje de modo viaja con el visor: `AndroidxWebGpuBaseViewer.kt:138`
(`singleTileGuarantee = RegionDecodePolicy.singleTileGuaranteed(navigation)` — el modo se
fija en `toViewer` y es inmutable por vida del visor) [V]. **Conclusión G3: en la ventana, la
clase fork.53 tiene exactamente un miembro real (el propio fork.53), ya revertido; ninguna
nueva decisión de modo-relevante ciega al modo entró después** [V].

---

## §5 G4 — Evidencia estática para los 3 síntomas de dispositivo (adjunta; NO cierra)

> Cada sección alimenta su ciclo correctivo propio. Hipótesis [I] con anclas; nada se arregla
> aquí.

### G4.1 «Interruptor de páginas altas sin efecto en la tira»

Cadena de activación estática completa [V]:
1. Flag `pref_androidx_webgpu_tall_page_hi_res_key` — **default `false`**
   (BasePreferences.kt:105-108; switch en SettingsAdvancedScreen.kt:370).
2. Eje de modo: la tira (webtoon/continuo/vertical) SÍ está en alcance —
   `singleTileGuaranteed(mode) = !isHorizontalPager(mode)` (RegionDecodePolicy.kt:63-66) →
   `enabled(flagOn, singleTileGuarantee)` (TallPageHiResPolicy.kt:51-52) da true en tira
   CON el flag ON. El interruptor NO está descableado de la tira.
3. El visor continuo captura requests (AndroidxWebGpuContinuousViewer.kt:933-957, dibujo del
   overlay en :953-956) y sobrescribe zoom (:146) y requests (:148) [V].

Hipótesis de «sin efecto» para el ciclo propio [I], ordenadas por verosimilitud:
- **(H1) El flag estaba OFF** (default): sin opt-in no hay ningún efecto — la primera
  comprobación del ciclo es el estado real del switch en el dispositivo [I].
- **(H2) La página cabe en UNA textura** (BaseViewer.kt:230: `fitsOneTexture` → `continue`):
  páginas altas que caben no ganan re-render («bit for bit today») — el interruptor solo
  cambia las que NO caben [V el código; I la acusación].
- **(H3) Zoom > 1 al soltar**: `settled()` exige 350 ms de quietud (`REST_SETTLE_MS`,
  TallPageHiResPolicy.kt:41) Y `zoom <= 1f` (TallPageHiResPolicy.kt:60-62; zoom del continuo
  en :146) — tras un pellizco el estado queda «piso solo» POR DISEÑO [V].
- **(H4) Fallo silencioso del decode de la región**: «degradar AL FALLAR, no por defecto»
  (BaseViewer.kt:251-261) — solo deja un WARN en logcat y una línea S1Diag «falló»; el
  usuario no ve nada. El ciclo correctivo debería pedir el volcado S1DIAG de una sesión con
  el flag ON y una tira larga: las líneas «hi-res región … -> textura ok (doble piso)» o
  «falló» discriminan H2/H4 al instante [I→protocolo].

### G4.2 «Paginado sin espacio vacío / no pinta ni el marco»

Cadena estática [V]:
- El «overlay del paginado» del PR #71 ES el overlay hi-res: `renderCurrentPage` llama
  `imageBackend.setPagedOverlay(page?.let { hiResOverlayFor(it) })`
  (AndroidxWebGpuViewer.kt:216, con el comentario «null (or a stale wrapper) draws exactly
  today's frame»); `setPagedOverlay` solo fija la textura y pide render
  (AndroidxWebGpuSurfaceRenderer.kt:373-376). **NO existe ningún código que pinte un
  «marco»**: el overlay es la tesela hi-res dibujada en la MISMA transform de la página
  (orden pintor en el continuo: AndroidxWebGpuContinuousViewer.kt:950-956).
- Por tanto `setPagedOverlay(null)` — que es el estado SIEMPRE que el piso hi-res no se
  aplicó (flag OFF/defecto, no asentado, página que cabe, región degenerada, decode
  fallido) — dibuja exactamente el frame de hoy: nada nuevo, ni marco ni márgenes [V].

Hipótesis para el ciclo propio [I]: el síntoma «no pinta ni el marco» es el comportamiento
ESPERADO del cable actual cuando el piso hi-res no corre (H1–H4 de G4.1 se aplican igual);
y «sin espacio vacío» — la presentación paginada con espacio reservado que el usuario
espera NO está implementada como feature: el overlay comparte la transform de la página y
no añade padding. El ciclo correctivo debe decidir si el «marco/espacio» es una
característica a AÑADIR (orden nueva) o una expectativa a cerrar con evidencia [I].

### G4.3 «Botón S1DIAG inerte»

Cadena estática [V]:
- El botón «Compartir diagnóstico S1» SIEMPRE dispara el chooser
  (WebGpuViewerSettings.kt:137-149) con `S1Diag.dump()`; si el volcado está vacío comparte
  el texto de ayuda «s1diag: nothing recorded yet — open a chapter with a long page and the
  switch on» (WebGpuViewerSettings.kt:139-141).
- `S1Diag.record` es **no-op total mientras la preferencia está OFF**
  (S1Diag.kt:59-61: «no log line, no file write»), y la preferencia `s1_long_strip_diag`
  nace **`false`** (ReaderPreferences.kt:132); `dump()` devuelve «» sin registros
  (S1Diag.kt:73-76); el sink se conecta al traer el visor (`attach`, S1Diag.kt:47).

Hipótesis [I]: el botón no está roto — produce un share VACÍO (con el texto de ayuda) cuando
el observatorio no estuvo ON durante la lectura. Requisitos para datos reales: (1) activar
«Diagnóstico S1», (2) abrir un capítulo con páginas largas (la preferencia se relee en vivo
en cada `record`), (3) entonces compartir. Si con esos pasos el volcado sigue vacío, el
ciclo correctivo debe auditar `attach` (si algún visor no lo llama, `enabledProvider` queda
null y `record` no-op) — verificado aquí: los visores androidx lo llaman al bring-up
(S1Diag.kt:43-46 lo documentan; grep de call-sites lo confirma en ambos visores) [V].

---

## §6 G5 — Infraestructura de código fuera del repo

| Artefacto | ¿En el repo? | ¿Citado en AGENTS/handoff? | Qué se pierde si el sandbox muere | Recomendación |
|---|---|---|---|---|
| `scripts/` del repo (check_docs_consistency, check_ci_estado, verify_apk_signature, verify_build_output, archive_branch + tests) | SÍ [V] | SÍ (AGENTS.md:331, ESTADO.md:22, §6) | nada | mantener |
| `scripts/medir_duplicacion_docs.py` (métrica del PR #44) | SOLO rama `correctivo/compactacion-docs` [V] | SÍ (cuerpo del PR) | nada mientras exista la rama | entra a main con el merge del PR #44 |
| Scripts de sesión previos (`bump_*`, `docs_*`, `merge_*`, `resolver_append.py`, `gh_api.sh`) | NO [N] | Declarados EFÍMEROS (AGENTS.md:71-89); «resolver_append head_first» citado en `5ba087abb` | ya perdidos entre sesiones | [N] vacío; política de archivo (G6-iv) |
| Harness kotlinc (I2) | NO — perdido [N] | Documentada la pérdida (INFORME_CORRECTIVO.md:50) | ya perdido | descartado (decisión I2 documentada) |
| Analistas de las órdenes A–F y G (`analisis_continuidad.py`, `analisis_f_refinado.py`, `verificar_citas.py`, `g1_intencion_vs_diff.py`, `g2_releases.py`, `g3_alcance_modo.py` + salidas) | NO — sandbox actual [V] | Citados por INFORME_CONTINUIDAD.md §límites (rutas del sandbox) | **las citas de los dos informes dejan de ser reproducibles** | archivo en `scripts/` del repo (orden de código posterior; el push de esta orden es docs-only) [I] |
| Volcados S1DIAG del dispositivo (V9–V14) | NO — viven en el teléfono [N] | citados (REGISTRO.md:2264, etc.) | nada (los citados ya están transcritos) | seguir transcribiendo los que decidan ciclos |

---

## §7 G6 — Prevención (solo recomendación, priorizada)

1. **P0 — Check de post-push** (ataca G2-b directamente): tras cada `git push`, verificar
   `git ls-remote origin <rama> == git rev-parse <rama>` y listar los commits
   `origin/<rama>..<rama>` (debe ser vacío). 5 líneas de shell; lo exige el patrón
   «pipe enmascaró el exit» y el gemelo checkout-ausente. Documentarlo en AGENTS §6
   (junto a «workspace EFÍMERO»). [I]
2. **P0 — Disciplina de checkout**: `git status`/`git branch --show-current` ANTES de cada
   commit de fix-up (el gemelo nació de «un checkout ausente»); ya está como lección en
   WORKFLOW.md («`git commit` sin revisar qué se stagea») — elevarla a checklist de cierre. [I]
3. **P1 — Job de CI «diff declarado vs real» acotado a código**: un paso del workflow que,
   por cada PR, compare los ficheros de código del diff contra los nombrados en el cuerpo
   del PR y marque los no declarados (el heurístico de g1_intencion_vs_diff.py es el
   prototipo; con granularidad por hunk y tolerancia a declaraciones conceptuales). Cero
   costo runtime (<5 s, sin red). [I]
4. **P1 — Checklist de alcance por modo para merges de visor**: la pregunta «¿cada condición
   de degradación/activación nueva es mode-aware o justifica su ámbito?» con los DOS
   positivos conocidos (fork.53 ✗ / fork.55 ✓) como fixtures del checklist; el método por
   decisión de g3_alcance_modo.py ya los detecta. [I]
5. **P2 — Política de archivo de scripts de sesión**: los scripts de análisis/verificación
   que los informes citan deben commitearse (p. ej. `scripts/auditoria/`) en la misma orden
   que los cita o una posterior; si no, marcar la cita como [N]. Evita que la
   reproducibilidad muera con el sandbox (G5). [I]
6. **P2 — Observabilidad del doble piso**: cuando el observatorio S1DIAG esté ON, registrar
   también los MOTIVOS DE SILENCIO del piso hi-res (flag off / no asentado / cabe-en-una-
   textura / región degenerada) — hoy solo se registran éxito y fallo del decode
   (BaseViewer.kt:244-257); los síntomas de G4.1/G4.2 se diagnosticarían solos. Respeta la
   regla «cero ruido con el observatorio OFF». [I]

---

## §8 Fuera de ventana, no auditado

| Ítem | Motivo | Estado conocido |
|---|---|---|
| Harness kotlinc (correctivo I2) | commit `de651e7b` 2026-11-30 16:40, pre-ventana (abre 20:03) | perdido, documentado (INFORME_CORRECTIVO.md:50) |
| Informe del primer chat («1b = C+») | pre-repo | perdido, nota honesta (CHAT_EQUIPO.md:30) |
| Historia pre-fork.41 (fases F/G/P0-P10, PROMPT 13, correctivo I1–I15, tren 12-02) | fuera de ventana | cubierto por INFORME_CONTINUIDAD.md (orden code(60)) |
| Ramas pre-ventana fuera de main: `consolidacion/g-f`, `viewer-refactor-t1-t7`, `feat/reader-page-state-wiring`, `kayb28-patch-1`, `release/test` | puntas pre-ventana | no auditadas aquí |
| Cita exacta «pipe a tail enmascaró el exit» y «no llegó al remoto» (P6/P7) | viven solo en chat previo | [N] vacío documentado (huellas verificadas en §3.1-b) |
| Experimento `mihonfix-rs` | otro repo, no creado | [N] |

---

## §9 Límites de esta evaluación

- **Solo lectura sobre el código** [V]: sin fixes, sin ramas, sin merges; el único push es el
  docs-only del §2.3 de la orden (ver REGISTRO). Token solo en memoria, nunca a disco nuevo
  ni impreso; sin force-push.
- **[N] Verificación física de releases:** los sha256/tamaños citados son los documentados
  (triple verificación del agente en REGISTRO); esta orden verificó tag == asset == commit
  por API pero NO descargó los 20 APK para re-hashear (fuera de alcance).
- **[N] Pushes vs commits:** git no registra límites de push; «un push = 1 release» se
  verificó por los bumps/releases, y los eventos de pérdida transitoria (gemelo, cherry-pick,
  entrega tardía) por sus huellas. La reconstrucción exacta de QUÉ contenía cada push es
  [N] — no inventada.
- **[I] G1:** la comparación declarado-vs-real es semi-automática (heurístico + revisión
  manual hunk a hunk de todos los flaggeados); «coherente» significa «declaración suficiente
  y diff correspondiente», no garantía de corrección funcional (eso es territorio de los
  tests/CI, que están verdes).
- **[I] G4:** hipótesis estáticas — ninguna se cierra sin el dispositivo del usuario; para
  eso abren sus ciclos correctivos propios.
- Métrica F del informe A–F no se repite aquí; ambas órdenes se citan mutuamente.

---

## §10 Índice de continuidad — qué queda abierto (para que nada se pierda)

| # | Ítem abierto | Tipo | Dónde vive | Próximo paso |
|---|---|---|---|---|
| 1 | Falla de dispositivo: interruptor de páginas altas sin efecto en tira | **ACTUALIZADO (code(62) CICLO 1)** — fila D1 en `docs/PROBLEMAS.md` + protocolo V16bis en `docs/VALIDACION_DISPOSITIVO.md` (sha del cierre documental: el push docs-only de la orden code(62)) | §G4.1 (H1–H4) | dispositivo: sesión con flag ON + tira larga + volcado S1DIAG (V16bis) — decide H2/H3/H4 (H1 ya DESCARTADA por el usuario: flag ON verificado) |
| 2 | Falla de dispositivo: paginado sin espacio vacío / sin marco | **ACTUALIZADO (code(62) CICLO 2)** — fila D2 en `docs/PROBLEMAS.md` + protocolo V17 en `docs/VALIDACION_DISPOSITIVO.md` (mismo push) | §G4.2 | dispositivo: repro L2R/R2L + volcado S1DIAG (V17) → DECISIÓN del usuario A (feature marco) vs B (fallo visible, recomendada) |
| 3 | Falla de dispositivo: botón S1DIAG «inerte» | **ACTUALIZADO (code(62) CICLO 3)** — fila D3 en `docs/PROBLEMAS.md` + 3 pasos en el checklist V16 (mismo push); hallazgo nuevo: la fila del botón SOLO existe en webtoon/continuo | §G4.3 | dispositivo: protocolo de 3 pasos (modo tira + Diagnóstico S1 ON + leer capítulo largo → compartir) — decide share-vacío esperado vs bug de UI |
| 4 | [N] citas P6 «no llegó al remoto» / P7 «pipe a tail» | vacío documentado | §3.1-b, §8 | solo el usuario puede aportar el texto original del chat |
| 5 | [N] harness kotlinc, informe del primer chat | perdidos, documentados | §6 G5, §8 | cerrados como historia (I2/1b=C+) |
| 6 | PR #44 (compactación docs) SIN MERGE | decisión del usuario | PR abierto | orden expresa de merge (sus 4 decisiones abiertas) |
| 7 | Fuera de ventana (pre-fork.41) | no auditado | §8 | cubierto por INFORME_CONTINUIDAD.md |
| 8 | Scripts de auditoría citados por ambos informes | sandbox-only | §6 G5 | archivar en repo (orden de código posterior) |
| 9 | Sandbox restaurándose (3× documentado) | riesgo permanente | REGISTRO.md:2157/2185/2209/2264 | check de post-push G6-P0 en cada sesión |

---

*INFORME_CONTINUIDAD_CODIGO.md — Parte G de la orden code(61). Generado el 2026-12-07 UTC
sobre clon @ `5fa9184fd`. Verificación de citas: script de esta sesión (n.º OK/total en el
tramo de REGISTRO del push). Etiquetas [V]/[I]/[N] con fuente. Sin remediación ejecutada.*
