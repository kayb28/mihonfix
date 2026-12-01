# INFORME_FALLO_F_CICLO2 — tira comprimida persistente en EXPERIMENTAL paginado (fork.41)

- **Orden:** «BUG: páginas largas COMPRIMIDAS persisten en EXPERIMENTAL (fork.41) — fix + build», firmada
  `[USUARIO | 2026-12-02 UTC | fallo F persistente: fix + build fork.42]`.
- **Build verificada por el usuario:** `MihonFix-0.21.3-build-1888789-…` (release `v0.21.3-fork.41`, sha256
  `8f65446b…e527` — verificado por el usuario contra la release). Caso real: LectorTaurus, capítulo de 5
  páginas, la 1/5 es la tira; comprimida entera SOLO en EXPERIMENTAL paginado; 2/5 normales correctas.
- **Rama:** `fix/fallo-f-ciclo2` (desde `main` `6ace1da9`), PR → merge por commit de merge → bump 41→42 en
  `main` + marcadores `build-state` en el MISMO commit (Regla 1) → push → release `v0.21.3-fork.42`.

## 1. Diagnóstico (§1.1 a–d, verificado sobre el árbol y los diffs reales)

**(a) El fit viejo `min(sw/fw, sh/fh)` NO sigue mandando en el camino paginado.** `pageToTileQuads` (el único
camino de la página única) delega en `LongStripFitPolicy.place` desde `1162a24d8` (F1, PR #21); el grep del
min() viejo solo queda en un comentario del KDoc y en el visor HQ legado (ruta distinta).

**(b) El wiring F2 llegó COMPLETO a la build.** Doble verificación: (1) el árbol del visor en la punta de #21
(`6cf8cadfa`) es IDÉNTICO al de la build `1888789b4` en todo `viewer/webgpu/` (diff 0 ficheros; los únicos
cambios del tren #22–#43 en el lector son `ViewerPagePresentationController/StateMachine`, +21 líneas de
reintentos). (2) La build se llama por el sha del checkout de CI (`1888789`) y el usuario verificó el sha256
del APK contra la release — el binario ES el del commit, y el commit contiene el wiring. La polémica de
`INFORME_FALLO_F.md` fue solo docs; el lado código está intacto.

**(c) El modo CONTINUO del experimental ventanea la tira — por código.** `AndroidxWebGpuContinuousViewer
.drawVisible` coloca cada página a su altura completa al ancho de la tira (`scaleY = alturaAlAncho/viewport > 1`);
el scroll es la ventana. El usuario NO probó el continuo (solo paginado); queda pendiente de ronda.

**(d) El síntoma reportado NO puede salir de la ruta paginada auditada.** La matemática es concluyente: la ruta
coloca cualquier página cuyo alto-al-ancho supera el viewport a fit-ancho con ventana arriba
(`LongStripFitPolicy.place`, tallPage ⇔ `fh·sw/fw > sh` ⇔ el aspecto de la página supera el de la pantalla —
toda tira real lo supera). El test nuevo (`PagedPagePlacementTest`, §2) camina la ruta REAL (fit + plan REAL
de teselas + un quad por tesela) y lo verifica: unión exacta, ventana arriba, fondo más allá del viewport,
sin escala global <1. Por tanto, el dibujo que vio el usuario en fork.41 solo puede venir de:
- **(i) una sesión degradada en silencio** — el escalafón T5 (EXPERIMENTAL→HQ→STOCK) NO tiene ningún aviso: el
  pager HQ/estándar que la recibe ajusta la tira ENTERA, visualmente idéntico a la compresión reportada, y las
  páginas normales quedan bien (compatible con todo el reporte); o
- **(ii) una tira cuyo alto-al-ancho NO supera el viewport** — la ruta la ajusta entera POR DISEÑO (E3:
  páginas que caben conservan el aspect-fit), lo que se ve como «comprimida entera para caber» si se espera
  ventaneo HQ. El aspecto umbral en un 1080×2340 es ≈2,17 (alto/ancho de la pantalla).

Ambas necesitarían UN dato de dispositivo (qué visor dibujó realmente / los píxeles de la tira). El instrumento
para conseguirlo va en ESTE ciclo (§2, ciclo2-5).

**Hallazgos colaterales reales de la auditoría de la ruta** (arreglados aquí): el presupuesto de cuads
(`PARAMS_SLOTS=12`) truncaba en silencio planes de teselas mayores (una página «renderizaba» sin su parte
inferior); y el fallback al fallar `getLimits()` era el valor PEDIDO (16384), no uno garantizado — en un
device de 8192 con la lectura de límites rota, cada página alta reventaría `createTexture`, dispararía el
breaker (3 fallos consecutivos) y **degradaría la sesión en silencio al pager HQ — la cadena exacta de (i)**.

## 2. Qué se implementó (un cambio por commit, rojo→verde donde hubo rojo)

| Commit | Contenido |
|---|---|
| `5cd74e7` | **La ruta real extraída a política pura** `PagedPagePlacement` + test de caracterización JVM (el caso de la orden §1.2: página más alta que el viewport → fit-ancho + ventana + sin escala global <1; unión de teselas exacta en orden de lectura; E3 bit a bit; tira que cabe al ancho → entera por diseño; pan clamp = `panRangePx`). Refactor puro: cero cambio de comportamiento. |
| `ebc68c6` → `6ed1c9e` | **Rojo→verde por comportamiento**: un plan de teselas sobre el presupuesto de cuads (800×110000 al techo seguro = 14 > 12) exige `IllegalArgumentException` accionable; hoy se truncaba en silencio. Verde: `require` en el seam puro + el mismo chequeo en `createFromImage` (la página falla con su overlay de error, no con un dibujo truncado). La ruta continua no se toca (presupuesto compartido = límite conocido, fuera de alcance). |
| `f3484e7` | **Techo seguro de spec** cuando `getLimits()` excepciona: fallback a `SPEC_DEFAULT_TEXTURE_DIMENSION_2D` (8192, suelo que toda implementación WebGPU debe soportar) en vez del 16384 pedido. Cierra la cadena (i) del diagnóstico: sin oversize posible, sin createTexture por página fallando, sin breaker por sorpresa. La clase tira del usuario (800×50000 → 7 teselas) sigue en presupuesto (test). |
| `9e9e7bc` | **Hardening de precedencia**: `setPage` limpia `placedPages` (placedPages gana sobre currentPage en el frame; una lista rancia sombrearía la página del paginado). Cero cambio esperado. |
| `aafc620` | **La degradación de sesión se AVISA** (toast): «El visor experimental no puede dibujar en esta sesión; usando HQ». El instrumento decisivo: tira comprimida + aviso = fallo por página que disparó el breaker (leer «viewer backend degraded» en logcat); SIN aviso = la ruta de colocación misma. |

Verificación: checker verde tras cada commit; verificación numérica de las 6 expectativas del test documentada
en el REGISTRO (sandbox sin JDK con compilador — mismo precedente que R1–R4); la CI de la rama corre los tests
JVM (rojo reproducido ANTES del verde por diseño del ciclo).

## 3. Propuesta de alcance (§3 de la orden — la raíz que NO es el código auditado)

La ruta paginada quedó probada correcta por test y el wiring llegó íntegro a la build, así que el síntoma de
fork.41 exige un hecho de dispositivo que este ciclo NO puede ver: si sale de una sesión degradada (i), el fix
siguiente es el fallo por página que disparó el breaker (el aviso nuevo + el logcat lo identificarán: probe,
bring-up o createTexture); si sale de una tira que cabe al ancho (ii), la decisión de producto es si esas tiras
deben ventanearse igual que HQ (un cambio de umbral en `LongStripFitPolicy`, un ciclo corto con test) o
quedar enteras por diseño (E3). Propongo decidirlo con la ronda de dispositivo sobre fork.42 (checklist §4) y
no ampliar el alcance antes.

## 4. Checklist de la próxima ronda (fork.42, ~5 min)

1. Abrir el mismo capítulo de LectorTaurus en **EXPERIMENTAL paginado**: ¿la tira se lee al ancho con
   ventana, o sigue comprimida entera?
2. Si sale comprimida: ¿apareció **el aviso «El visor experimental no puede dibujar…»**? Con aviso = sesión
   degradada (apuntar qué página la disparó); sin aviso = ruta de colocación (escalarlo con esta evidencia).
3. Probar el **modo continuo** EXPERIMENTAL con la misma tira (pendiente de (c)).
4. Opcional (decide (ii)): los píxeles de la tira (alto/ancho) — si caben en el aspecto de la pantalla
   (≈2,17), el ajuste-entero es por diseño y la decisión es de producto (§3).
