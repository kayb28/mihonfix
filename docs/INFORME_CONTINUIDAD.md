# INFORME_CONTINUIDAD.md — evaluación de la cadena de continuidad entre sesiones

> **Orden:** code(60), sello `[USUARIO | 2026-12-06 | alcance único: evaluar la cadena de continuidad
> entre sesiones]`. Solo lectura — sin push, sin ramas, sin cambios al repo evaluado.
> **Objeto:** `kayb28/mihonfix` (público). **Evaluado sobre:** clon fresco de `main` @ `5fa9184fd`
> (push 2026-12-06 16:43:37 UTC, vía API) + API de GitHub autenticada (PRs, runs, releases).
> **Método:** revisión por partes A–F; cada hallazgo con ancla y cita `archivo:línea` del clon evaluado.
> **Leyenda de etiquetas:** **[V]** verificado contra fuente accesible (clon/git/API/ejecución) ·
> **[I]** inferencia razonada, declarada como tal · **[N]** no recuperable / vacío documentado.
> Un vacío documentado vale más que una reconstrucción inventada. **No se ejecuta remediación** (§9
> queda como plan para una orden posterior).

---

## §0 Resumen ejecutivo

- **La premisa del usuario se CONFIRMA con matices** [V]: desde la creación del repo (2026-10-28) el
  esfuerzo correctivo está dominado por la documentación, no por el código (§6: ≈ 4,6 ciclos por
  formato/docs por cada ciclo por comportamiento, más una orden correctiva completa de 15 puntos
  100 % documental). El matiz: el código no es la fuente del problema — la CI y los tests son verdes
  de forma sostenida; el bucle documental se auto-genera.
- **Los canarios vigentes no habrían detectado ninguno de los casos de pérdida hallados en A–C**
  [V]: `check_docs_consistency.py --check` ejecutado sobre el clon actual da **SIN ERRORES** con
  `ESTADO.md` estancado 6 días (dice versionCode 41 del 30/11; `main` está en 61 desde el 06/12).
- **Cuatro raíces** (§8): pérdida estructural (sesiones que mueren por contexto), frescura sin
  canario de prosa, legibilidad (payload de arranque obligatorio ≈ 146 KB), duplicación (métricas
  del PR #44, consumidas sin repetirse en §5).

---

## §1 Parte A — Cadena de handoff

### A.1 Qué se ESCRIBE al cerrar una sesión [V]

| Artefacto | Qué contiene | Regla que lo exige | Ancla |
|---|---|---|---|
| `docs/REGISTRO.md` (entrada) | fecha/hora UTC, motivo, qué se hizo, commit/build, estado | AGENTS.md:203-207 (regla 3) | REGISTRO.md:5-12 (convenciones) |
| `docs/CHAT_EQUIPO.md` (entrada final) | firma `[autor \| fecha UTC \| tarea]`, «máximo 5 líneas» | AGENTS.md:225-228 (regla 6) | CHAT_EQUIPO.md:9-13 |
| `docs/PROBLEMAS.md` (fila nueva) | todo problema descubierto o dejado abierto, ANTES de terminar | AGENTS.md:216-223 (regla 5) | PROBLEMAS.md:6-7 |
| Bloque 📲 «BUILD PARA INSTALAR» | release vigente, sha256, tamaño, firma — copiado del job summary | AGENTS.md:208-215 (regla 4) | CHAT_EQUIPO.md:382/392/403 |
| Marcadores `build-state` + `open-issues` | versionCode/versionName/applicationId; nº de filas abiertas | AGENTS.md:323-334 (§8, «en el mismo commit») | ESTADO.md:291/293 |
| `CHANGELOG.md` (por release) | entrada nivel 2 al inicio de la zona del fork | AGENTS.md:249-256 (regla 8) | CHANGELOG.md:3 |
| `docs/VALIDACION_DISPOSITIVO.md` (sección Vn) | checklist binario para el dispositivo del usuario | práctica de rama | VALIDACION_DISPOSITIVO.md:237-386 |
| `docs/INFORME_*.md` (por encargo) | informe con anclas [V]/[I]/[N] | práctica de rama | p. ej. INFORME_CALIDAD_ALTA_DOBLE_PISO.md |
| Release + `BUILD-INFO.txt` (permanente) | APK arm64 firmado; sha256 verificado por CI | AGENTS.md:230-236 (T-15.7) | — |
| `docs/handoff/` (paquete de continuidad) | PROJECT_STATE, OPEN_ISSUES, DECISION_LOG, HISTORY, WORKFLOW, NEXT_SESSION, AUDITORIA | auditoría del 2026-12-03, commit único | REGISTRO.md:2063-2076 |

**Hallazgo A-1 [V]:** el paquete `docs/handoff/` — el único artefacto diseñado EXPLÍCITAMENTE para el
arranque frío («Cómo retomar el trabajo en una conversación nueva», NEXT_SESSION.md:1) — se commiteó
UNA sola vez (64bc34517, 2026-12-03 21:01) y **no vuelve a tocarse en las 13+ entregas posteriores**
(git log del directorio: última modificación = ese commit). Ningún commit de cierre de las sesiones
del 04–06/12 (P4–P8, Fallo A zoom, doble piso) lo actualiza. La carga de continuidad recayó
íntegramente en REGISTRO/CHAT/PROBLEMAS, que son diarios append-only, no arranques.

### A.2 Qué se LEE al abrir una sesión [V]

Dos protocolos de arranque COEXISTEN y no se referencian mutuamente de forma completa:

1. **AGENTS.md** (la guía del repo): leer `docs/PROBLEMAS.md` **entero** (regla 5, AGENTS.md:216-223)
   y `docs/CHAT_EQUIPO.md` **entero** (regla 6, AGENTS.md:225-228) + convenciones de REGISTRO.
   **AGENTS.md no menciona `docs/handoff/` en ninguna de sus 334 líneas** [V: grep «handoff» en
   AGENTS.md → 0].
2. **handoff/NEXT_SESSION.md:5-9**: leer PROJECT_STATE → OPEN_ISSUES → DECISION_LOG → HISTORY →
   WORKFLOW y «RE-VALIDAR con el working copy (la memoria — incluso este paquete — no es fuente)».
   Referenciado solo desde CHAT_EQUIPO.md:233 y REGISTRO.md:2076 («el arranque de la próxima sesión
   parte de docs/handoff/NEXT_SESSION.md»).

**Hallazgo A-2 [V]:** un agente frío que siga AGENTS.md no sabe que el paquete handoff existe; uno
que siga NEXT_SESSION.md parte de datos con corte 2026-12-03 (main `9d6d82f03`, 12 filas abiertas,
fork.48, «PR #44 única abierta», NEXT_SESSION.md:2/9) cuando la realidad es main `5fa9184fd`,
**19+1 filas** (§E-4), fork.61 y 13 merges después (git log: 13 merge-commits desde el corte). El paquete ya advierte «re-validar TODO»
(NEXT_SESSION.md:7), así que el daño es de **coste de arranque, no de corrección** — pero es
exactamente el trabajo repetido que el usuario percibe como pérdida.

### A.3 Simulación de sesión fría — datos necesarios que NO estarían [V]

| # | Dato necesario al abrir | ¿Está en el repo? | Evidencia |
|---|---|---|---|
| 1 | Punta real de `main` y versionCode real | **NO** en docs vivos: ESTADO.md:13-14 dice `1888789b4`/41; realidad `5fa9184fd`/61 (app/build.gradle.kts:40). Hay que re-derivarlo del clon/Gradle | [V] §2 |
| 2 | Qué PRs siguen abiertos | **CONTRADICTORIO**: AGENTS.md:126-130 dice «#20–#26 abiertos (verificado en clon 29/11)» — mergeados el 2026-12-02; ESTADO.md:16 sí lo dice. Un agente que lea AGENTS primero trabajaría con un mapa viejo de 8 días | [V] |
| 3 | Token de GitHub (para `check_ci_estado.py`) | **NO** — vive en variables de entorno del proceso, nunca en disco; rotación en manos del usuario, sin constancia desde 2026-12-03 | AGENTS.md:265-275; handoff/OPEN_ISSUES.md §C.5 [N] |
| 4 | Scripts del entorno del agente (`bump_*`, `docs_*`, `merge_*`, `resolver_append.py`, `gh_api.sh`…) | **NO** — el workspace es EFÍMERO; solo están en el repo 5 scripts. El harness kotlinc ya se perdió una vez (correctivo I2) | AGENTS.md:71-89; handoff/WORKFLOW.md («Qué funciona»); INFORME_CORRECTIVO.md:50 (I2) |
| 5 | Estado intermedio de una sesión que murió por límite de contexto antes de commitear | **NO** mientras la deuda no se salda: el PR #69 se entregó TARDE porque «la sesión cerró por contexto ANTES de su commit de entrega» | CHAT_EQUIPO.md:380; REGISTRO.md:2366 |
| 6 | Informes de conversaciones no commiteadas | **NO** (histórico): «1b = C+: informe perdido del primer chat — no reconstruir, nota honesta» | CHAT_EQUIPO.md:30 |
| 7 | Volcados S1DIAG del teléfono del usuario | **NO** — viven en el dispositivo/chat; en el repo solo hay citas | p. ej. DeviceTextureLimitPolicy.kt:16 (cita del volcado) |
| 8 | OK de validación del usuario aún no comunicado | **NO** por diseño: las filas quedan «Abierto» hasta su OK por uso diario | PROBLEMAS.md:19 (Fallo H cerrado solo tras el OK del 2026-12-05) |

**Hallazgo A-3 [I] (mecanismo de la pérdida):** el propio repo diagnostica la causa raíz —
«la memoria de sesión se pierde, el repo no» (handoff/WORKFLOW.md:22 [V]) — pero el protocolo exige
absorber archivos que ya no caben en una sesión (§4-D), de modo que la sesión gasta su contexto en
releer historia y muere antes de commitear la entrega (caso PR #69). La pérdida no es de
almacenamiento: todo lo commiteado sobrevive. Es de **contexto por sesión**: lo que no llegó a
commit no existe para la siguiente.

---

## §2 Parte B — Frescura: ESTADO.md vs realidad

### B.1 Comparativa [V]

| Afirmación de `docs/ESTADO.md` | Realidad (clon + API) | Ancla |
|---|---|---|
| «Estado vigente (actualizado **2026-11-30** UTC)» | main se movió al día siguiente (2026-12-01 17:10, Fallo F ciclo 2) y 60+ commits desde | ESTADO.md:3; git log |
| versionCode **41** (bump `beafcf272`) | **61** (`0676e0e14`, 2026-12-06 16:21 UTC) — 20 bumps intermedios | ESTADO.md:14; app/build.gradle.kts:40 |
| Punta de main **`1888789b4`** (30/11 20:03) | **`5fa9184fd`** (push 2026-12-06 16:43:37 UTC) | ESTADO.md:13; API |
| «Issues abiertos 0» (30/11) | 1 PR abierto (#44); 19+1 filas abiertas en PROBLEMAS | ESTADO.md:24; API; §E-4 |
| Marcador final `versionCode=61` | correcto — se actualiza MECÁNICAMENTE en cada bump (Regla 1, «en el mismo commit») | ESTADO.md:291 |
| Marcador `open-issues: 19` | cuenta 19 literales «Abierto»; hay **20** filas abiertas (la :49 dice «Abierta») | ESTADO.md:293; §E-4 |

La tabla «Estado vigente» se congeló en los commits `16f7b1c22`/`6ace1da9b` (2026-11-30)
[git log -S]; desde entonces, cada bump tocó el archivo SOLO para actualizar el marcador (Regla 1).
`AGENTS.md` presenta el mismo patrón en §3/§4: la línea de punta dice `c196c915` (27/11,
AGENTS.md:114) y §4 «corte 2026-11-29» repite «PRs abiertos #20–#26» (AGENTS.md:126-130), mientras
otras líneas del MISMO archivo ya dicen 61 (AGENTS.md:6/118/304) — frescura desigual dentro de un
mismo documento [V].

### B.2 ¿Habrían alertado los canarios? [V]

| Canario | ¿Alertaría? | Latencia | Evidencia |
|---|---|---|---|
| `build-state` (Regla 1, checker) | **NO** — el marcador está al día (61); la prosa no se vigila | ∞ para este caso | check_docs_consistency.py:10-15; ejecución local: 0 errores |
| Afirmaciones de versionCode (Regla 2) | **NO** — el «41 / «0.21.3» / app.mihonfix» de ESTADO.md:14 escapa al patrón `CLAIM_RE` (el número no está pegado a la palabra; `versionCode / versionName / applicationId | 41` intercala otras palabras) | ∞ | check_docs_consistency.py:70 (regex); ejecución: SIN ERRORES |
| Shas citados (Regla 3) | **NO** — `1888789b4` EXISTE en git; la regla comprueba existencia, no que sea la punta | ∞ | check_docs_consistency.py:24-29, 254-259 |
| `open-issues` (Regla 4) | Solo dispara si marcador ≠ conteo de literales «Abierto». Ya disparó una vez (fila «Abierta» vs «Abierto»: run 47669525322, fix `ccfba0230`) | siguiente push (minutos–horas) | check_docs_consistency.py:30-36, 183-206; REGISTRO (commit ccfba0230) |

**Veredicto B [V]:** el estancamiento acumulado es de **~6 días en punta** (desde 2026-12-01 17:10)
y **~4 días en versionCode** (desde el bump 41→42 del 2026-12-02 17:50), con **cero alertas**: los
canarios vigilan marcadores que el propio proceso de bump mantiene al día de forma mecánica, no la
prosa que lee una sesión nueva. Los canarios son correctos para lo que miden (drift de marcador,
conteo de filas) y ciegos para lo que el usuario percibe (un «Estado vigente» que miente).

---

## §3 Parte C — Cobertura: hechos sin fila y decisiones sin registro

### C.1 El «descuido» fork.53 — hecho conocido SIN fila propia [V]

- **No existe fila** en `docs/PROBLEMAS.md` cuyo campo Problema sea el descuido fork.53 (grep
  `fork\.53` sobre la tabla: 0 filas propias; solo menciones DENTRO de las celdas de estado de las
  filas :18 (S1), :20 (Fallo I) y :50 (Calidad total) [V].
- Dónde vive el hecho: `docs/REGISTRO.md` (entrada del merge PR #71, punto 2: «[N] sin fila propia
  del «descuido» en PROBLEMAS… vacío documentado en el INFORME», REGISTRO.md:2403),
  `docs/INFORME_CALIDAD_ALTA_DOBLE_PISO.md:15/20/61`, KDoc del código
  (`TallPageHiResPolicy.kt:17`, `RegionDecodePolicy.kt:47`) y `CHAT_EQUIPO.md` (cola del 06/12).
- El vacío está **documentado honestamente** (el informe lo declara [N]), pero el informe es una
  superficie congelada/no viva: el hecho sigue fuera de la única superficie que la regla 5 de
  AGENTS.md obliga a leer entera y mantener por fila. Con el cierre de la fila :50 por el OK de V16,
  el registro del descuido quedaría solo en historia [I].

### C.2 Botón S1DIAG — decisión con implementación localizable pero registro inaccesible [V]

- **Implementación (sí existe, localizable con grep del código):** `S1Diag.kt:31` (TAG «S1DIAG»),
  preferencia `ReaderPreferences.kt:128` («Diagnóstico S1», OFF por defecto) y
  `WebGpuViewerSettings.kt:130` (volcado a fichero + «Compartir diagnóstico S1»); ~10 archivos `.kt`
  la citan [V: grep recursivo].
- **Registro accesible desde el protocolo de arranque: NO.** `docs/handoff/PROJECT_STATE.md`: 0
  menciones de S1DIAG [V]. En `docs/PROBLEMAS.md` solo aparece dentro de celdas ajenas (filas S1/
  Fallo I). La ruta de UI vive en una entrada del chat (CHAT_EQUIPO.md:248) y en el checklist
  (VALIDACION_DISPOSITIVO.md:237); las rutas de ARCHIVO viven solo en KDoc y mensajes de commit.
- Consecuencia medida: una sesión previa no logró localizar la implementación (premisa de la
  orden) porque ninguna superficie de entrada la indexa; hoy re-localizarla cuesta un grep de código
  completo [I]. Confusión adicional documentada: coexisten DOS «diagnósticos» (la pantalla T-15.9,
  fila PROBLEMAS.md:24, y el observatorio S1DIAG del ciclo 3) sin documento que los distinga en una
  sola línea [I].

### C.3 Otros vacíos de cobertura verificados [V]

- **Textos de filas estancados:** la auditoría v2 ya los listó (filas D/S1/portadas/R2b/A1/A3/A4
  diciendo «PR (sin merge)» estando mergeadas) y siguen sin corregirse «solo con orden» —
  handoff/OPEN_ISSUES.md:32 [V].
- **El paquete `docs/handoff/` está fuera del inventario del PR #44** (§E-3): su rol no está
  decidido en el modelo 32→9 [V].
- **Rotación del token:** [N] desde 2026-12-03 (OPEN_ISSUES.md §C.5) — decisión del usuario sin
  constancia, correctamente no verificada por esta orden.

---

## §4 Parte D — Legibilidad

### D.1 Tabla de docs vivos (medidos sobre el clon) [V]

Umbral operativo usado (declarado): «legible entero en una sesión» = absorber el archivo completo
sin desplazar el grueso del presupuesto de contexto de la sesión (~50 KB / ~1.000 líneas).
«Imprescindible en primera lectura» según el protocolo vigente (AGENTS.md §5.5/§5.6 + handoff).

| Doc | Bytes | Líneas | ¿Entero en 1 sesión? | Imprescindible al abrir | Necesita |
|---|---:|---:|---|---|---|
| `docs/REGISTRO.md` | 443.711 | 2.409 | **NO** (9× el umbral) | Solo convenciones + cola | cabecera-resumen + tope/índice |
| `CHANGELOG.md` | 215.763 | 1.491 | **NO** | No (por release) | cabecera-resumen; ya Regla 5 (PR #44) |
| `docs/INFORME_CONTINUIDAD_APK.md` | 156.454 | 799 | **NO** | No | congelado (PR #44) |
| `docs/PROBLEMAS.md` | 74.941 | 50 | **NO** en la práctica: 50 líneas pero celdas medias de 1,5 KB y una de **14.721 caracteres** | **SÍ** (regla 5.5: «entero») | índice de 1 línea/fila + tope de celda |
| `docs/CHAT_EQUIPO.md` | 71.111 | 405 | **NO** | **SÍ** (regla 5.6: «LEE EL FICHERO ENTERO», CHAT_EQUIPO.md:9) | cabecera-resumen + archivo por bloques |
| `docs/TRASPASO.md` | 71.374 | 398 | NO | No | congelado (PR #44) |
| `docs/VALIDACION_DISPOSITIVO.md` | 49.168 | 389 | Al límite | Sí (checklists V1–V16) | cabecera-resumen (el título sigue siendo «T6» y la build citada es `c2de25f` del 25/11) [V] |
| `docs/INFORME_CORRECTIVO.md` | 50.322 | 524 | Al límite | No | congelado |
| `docs/ESTADO.md` | 24.992 | 294 | Sí | Sí | tabla «vigente» regenerable (§9 P0) |
| `AGENTS.md` | 28.277 | 334 | Sí | **Sí** (guía) | su propia línea 3 dice «última actualización 2026-11-27» y ya miente [V] |
| `docs/HISTORIA.md` | 20.731 | 160 | Sí | No | con rol acotado (PR #44) |
| `README.md` | 7.325 | 117 | Sí | No (portada) | — |
| `docs/handoff/` (7 ficheros) | 36.615 | 284 | Sí | NEXT_SESSION sí (si se sabe que existe, §A-2) | canario de corte (§9) |

### D.2 Hallazgos de legibilidad [V]

- **Payload de arranque obligatorio**: PROBLEMAS (74,9 KB) + CHAT_EQUIPO (71,1 KB) «enteros» +
  REGISTRO (convenciones + cola) + ESTADO + AGENTS ≈ **146 KB solo de lectura obligatoria antes de
  trabajar** (≈ 37.000 tokens), sin contar el re-derivar la punta real (§A-3.1). Es la causa
  estructural de que las sesiones mueran por contexto (caso PR #69) [I: mecanismo; V: tamaños].
- **Protocolo vs realidad en CHAT_EQUIPO:** la regla dice «máximo 5 líneas» por entrada
  (CHAT_EQUIPO.md:11); las últimas entradas ocupan 8–12 líneas cada una con el bloque 📲 dentro
  (CHAT_EQUIPO.md:380-405) [V].
- **PROBLEMAS.md:** una fila de 14,7 KB es ilegible como fila; la tabla es a la vez índice y
  detalle, y por eso ninguna herramienta ni agente la puede absorber como tabla [V].
- **Ningún doc vivo tiene cabecera-resumen fresca** (fecha de corte + 5–10 líneas + punteros):
  ESTADO.md:3 y AGENTS.md:3 llevan fechas que ya no corresponden; VALIDACION_DISPOSITIVO.md:1-3
  conserva el título «T6» y una build del 25/11 [V].

---

## §5 Parte E — Duplicación y detectores

Métricas del PR #44 (abierto, SIN MERGE) consumidas sin repetirlas: medición A–E reproducible con
`scripts/medir_duplicacion_docs.py`, 32 superficies, 1.325 datos duros citados, 115 duplicados,
plan 32→9 vivos con rol acotado y 23 congelados, cuna única de datos de build = REGISTRO, Reglas
nuevas 5 y 6 + zonas `<!-- frozen -->` [V: cuerpo del PR #44 + docs/INFORME_COMPACTACION_DOCS.md
de la rama `correctivo/compactacion-docs`, :127-134].

### E.1 ¿Detectarían los checkers actuales los casos de pérdida de A–C? [V]

**No — ninguno.** Prueba ejecutada: `python3 scripts/check_docs_consistency.py --check` sobre el
clon actual → **«4 documentos vivos comprobados · 0 errores · 0 avisos» (exit 0)** con:
- A: handoff/NEXT_SESSION con corte 12-03 y AGENTS sin referencia al paquete — sin regla que lo
  cubra [V];
- B: ESTADO.md diciendo 41/`1888789b4` con Gradle en 61 — sin error (§B.2) [V];
- C: fork.53 sin fila (y 20 filas abiertas reales vs marcador 19) — sin error [V].

Las Reglas 1–4 vigilan **marcadores y conteos** (cosas que el proceso de bump mantiene mecánicamente
al día); las 5–6 del PR #44 vigilarán **dónde pueden nacer datos duros** (duplicación). Ninguna
familia vigila **frescura de prosa, punta real, cobertura de hechos ni existencia del paquete de
continuidad** — exactamente las cuatro clases de pérdida halladas.

### E.2 Hallazgo E-4 [V]: el contador `open-issues` tiene hoy un ciego activo

La fila PROBLEMAS.md:49 («Descargas de capítulos lentas en HQ», PARADA R8) está escrita
«**Abierta**» y el contador exige el literal «Abierto» (check_docs_consistency.py:203,
`cells[1].startswith("Abierto")`). Resultado medido: **19 filas «Abierto» + 1 fila «Abierta» = 20
abiertas reales, marcador 19, checker en verde** [V: conteo ejecutado]. Es la misma clase de
fragilidad que ya mordió una vez (fix `ccfba0230`: «la fila estaba como “Abierta”», run 47669525322
cayó en «Docs consistency check») y la fila cerrada del PROBLEMAS.md:28 («Regla 2 del checker
frágil») no cubría este caso.

### E.3 Hallazgo E-5 [V]: el PR #44 no conoce `docs/handoff/`

El inventario del PR se midió sobre `main` `6ace1da9b` (2026-11-30, INFORME_COMPACTACION_DOCS.md:20)
y el paquete `docs/handoff/` se commiteó DESPUÉS (2026-12-03). Grep «handoff» en el informe del PR:
**0 coincidencias** [V]. Si el PR se mergeara hoy tal cual, los 7 ficheros quedarían como superficies
sin rol asignado en el modelo 32→9 y sin cobertura de checker — un séptimo «doc vivo» invisible al
plan de compactación.

### E.4 Reglas que faltan (respuesta a la pregunta de la orden) [I — propuestas]

1. **Canario de frescura de prosa** (ataca B): en CI (hay red), edad del «actualizado <fecha>» de
   los docs vivos ≤ N pushes a main; o la regeneración de ESTADO por API/script que el PR #44 dejó
   como «decisión pendiente» descartándola solo para el modo local stdlib sin red
   (INFORME_COMPACTACION_DOCS.md:101-104: «regenerar ESTADO desde la API (necesita red+token;
   queda como regla de proceso/decisión pendiente)»). La objeción «necesita red» es débil en CI: el
   checker local puede mantenerse stdlib y el canario vivir como job.
2. **Punta-es-punta** (ataca B): el sha citado en una línea con «punta de main» debe SER el HEAD de
   origin/main (no solo existir) — en CI contra el sha del checkout, en local contra origin/main.
3. **Cobertura de filas** (ataca C): todo merge cuyo mensaje/documentación diga «fila NUEVA» debe
   dejar una fila en PROBLEMAS cased por nombre; y el contador debe aceptar «Abierto|Abierta» o
   normalizar el género (ataca E-4). Coste: 1 línea de regex + 1 aserción.
4. **Canario del paquete de continuidad** (ataca A): si `docs/handoff/NEXT_SESSION.md` existe, su
   «Corte:» no puede superar N días/pushes de antigüedad — o el paquete se declara congelado.

---

## §6 Parte F — Cuantificación: ciclos correctivos por documentación vs por comportamiento

### F.1 Métrica principal — runs rojas documentadas en REGISTRO [V]

Conteo sobre las 66 filas «❌ failure» de las tablas de `docs/REGISTRO.md` + menciones de fix-up en
prosa (método reproducible: script `analisis_continuidad.py` / `analisis_f_refinado.py`, grep sobre
el texto del REGISTRO; la atribución de causa es la que el propio REGISTRO documenta):

| Causa documentada | Ciclos | Notas |
|---|---:|---|
| **Formato (Spotless/ktlint)** | **22** (+2 runs de fix-up de formato citadas en prosa: 47212805319, 47213007489) | p. ej. REGISTRO.md:33 (T6-R3 «POR FORMATO, no cuenta»), :64-66 (serie de formato de M1), :1440, :2095 |
| **Checker de docs (Regla 2 / Docs consistency)** | **4** eventos | falso positivo tras #29 (run 46316511918 → fix 20ddc64e5, REGISTRO.md:1320/1336); fragilidad de la regex (PR #56, REGISTRO.md:1956); fila al literal «Abierto» (run 47669525322 → ccfba0230); falso positivo de #29 (fila PROBLEMAS.md:27) |
| **Commits docs() que rompieron la CI** | **6** | era temprana, antes del paths-ignore de T-15.3 |
| **Compilación** | 7 (+8 menciones en prosa) | p. ej. REGISTRO.md:1386, :1421, :1818 |
| **Comportamiento (tests rojos)** | **7** (tabla) — de las cuales varias son rojos INTENCIONALES de series red→green de `evidence/*` | p. ej. REGISTRO.md:27-34 (T6 R1/R3, disciplina red→green), :1422 |
| Sin etiqueta de causa (era temprana webgpu-clean) | 30 | mezcla de código/formato sin convención de etiquetado |

**Proporción (método explícito, causadas por documentación/formato vs por comportamiento):**
(22 formato + 4 checker + 6 docs-commits) : 7 comportamiento ≈ **4,6 : 1** [V]. Incluso contando
las 30 sin etiqueta como todas de código, la proporción seguiría ≥ 1,5:1 a favor de la
documentación; y excluyendo los fix-ups «baratos» (formato de 1 línea) el saldo sigue dominado por
el lado documental porque suma **una orden correctiva completa dedicada** (F.2).

### F.2 Trabajo correctivo DOCUMENTAL dedicado (no puntual) [V]

- **PROMPT CORRECTIVO (2026-11-30): 15 inconsistencias I1–I15**, todas del proceso/documentación —
  «Correctivo 100 % documental (+ una herramienta de verificación en scripts/, sin código de app)»
  (INFORME_CORRECTIVO.md:13; tabla I1–I15 en :49-63: licencias mal citadas, typos de repo, KDoc
  duplicado, colados de commits ajenos, atribución, convenciones de CHANGELOG, checker de CI…).
- **PROMPT 13** (coherencia documental, REGISTRO.md:840), **auditoría de continuidad del 2026-12-03**
  (14 correcciones E1–E14 al paquete v1 de MiMo, AUDITORIA_INFORME.md), **compactación (PR #44)**.
- **2 filas de PROBLEMAS puramente documentales** (PROBLEMAS.md:27 y :28) frente a 0 órdenes
  equivalentes de comportamiento.
- Commits de la era fork (823): **156 solo-docs (19 %)**; 50 subjects mencionan «fix-up»
  (≈15–18 por formato/compilación, ≈5 por tests) [V: git log].

### F.3 Veredicto sobre la premisa del usuario [V]

**CONFIRMADA**: desde la creación del repo (2026-10-28) ha habido más ciclos correctivos por
documentación que por comportamiento (≈ 4,6:1 en runs etiquetadas, más una orden correctiva entera
de 15 puntos 100 % documental, más coherencia/auditoría/compactación como encargos dedicados).
**Matiz obligatorio:** el código no es la causa — CI verde sostenida, 20 releases consecutivas con
doble verde y Determinism success [V: REGISTRO, cola]. El bucle documental se auto-alimenta:
append-only + 115 datos duplicados (PR #44) + convenciones en expansión + docs vivos que se
estancan (§2) generan trabajo correctivo nuevo, que a su vez genera más documentación.

---

## §7 Tabla consolidada de hallazgos

| # | Hallazgo | Parte | Etiqueta | Evidencia (archivo:línea / ejecución) |
|---|---|---|---|---|
| H1 | Paquete handoff commiteado una sola vez; no se actualiza por sesión | A | [V] | git log docs/handoff/ (único: 64bc34517, 12-03); REGISTRO.md:2063 |
| H2 | Dos protocolos de arranque sin referencia mutua completa (AGENTS no cita handoff) | A | [V] | AGENTS.md (grep handoff: 0); CHAT_EQUIPO.md:233 |
| H3 | Datos de arranque ausentes: punta/versionCode reales, PRs abiertos, token, scripts efímeros, entregas pre-commit | A | [V]/[N] | ESTADO.md:13-14; AGENTS.md:126-130; AGENTS.md:71-89; OPEN_ISSUES §C.5 |
| H4 | Pérdida por límite de contexto: sesión cerró ANTES de su commit de entrega (PR #69) | A | [V] | CHAT_EQUIPO.md:380; REGISTRO.md:2366 |
| H5 | Informe del primer chat perdido (histórico, honesto) | A | [V] | CHAT_EQUIPO.md:30 |
| H6 | ESTADO «vigente» congelado 30/11: 41 vs 61, punta 1888789b4 vs 5fa9184fd | B | [V] | ESTADO.md:3/13/14; app/build.gradle.kts:40; API |
| H7 | Canarios verdes sobre el estado caducado (ejecutado: 0 errores) | B/E | [V] | check_docs_consistency.py --check (exit 0); §B.2 |
| H8 | AGENTS §3/§4 con frescura desigual (punta 27/11 y PRs «abiertos» mergeados el 02/12) | B | [V] | AGENTS.md:114/126-130/154 frente a ESTADO.md:16 |
| H9 | fork.53 sin fila propia; vive en REGISTRO/KDoc/informe congelado | C | [V] | PROBLEMAS.md (grep filas: 0); REGISTRO.md:2403; INFORME_CALIDAD_ALTA_DOBLE_PISO.md:20 |
| H10 | S1DIAG: implementación localizable solo por grep de código; 0 menciones en handoff | C | [V] | S1Diag.kt:31; ReaderPreferences.kt:128; PROJECT_STATE.md (grep: 0) |
| H11 | Textos de filas estancados listados por la auditoría y sin corregir | C | [V] | handoff/OPEN_ISSUES.md:32 |
| H12 | REGISTRO 443 KB / PROBLEMAS celdas de 14,7 KB / CHAT 71 KB «entero» obligatorio | D | [V] | §D.1 (medido) |
| H13 | Ningún doc vivo con cabecera-resumen fresca (fechas que mienten) | D | [V] | ESTADO.md:3; AGENTS.md:3; VALIDACION_DISPOSITIVO.md:1-3 |
| H14 | Protocolo «máx. 5 líneas» del chat incumplido en la práctica | D | [V] | CHAT_EQUIPO.md:11 vs :380-405 |
| H15 | Contador open-issues ciego al género: 20 abiertas reales vs marcador 19, checker verde | E | [V] | PROBLEMAS.md:49; ESTADO.md:293; check_docs_consistency.py:203 |
| H16 | PR #44 (compactación) no conoce docs/handoff/ (inventario del 30/11) | E | [V] | INFORME_COMPACTACION_DOCS.md:20 (rama del PR); grep handoff: 0 |
| H17 | Reglas descartadas del PR #44 son justo las que cubrirían B («regenerar ESTADO por API») | E | [V] | INFORME_COMPACTACION_DOCS.md:101-104 |
| H18 | Proporción de ciclos correctivos docs vs comportamiento ≈ 4,6:1 (+ orden I1–I15 100 % documental) | F | [V] | §F.1-F.2 (script reproducible) |
| H19 | Premisa del usuario confirmada con matiz (CI/code verdes sostenidos) | F | [V]/[I] | §F.3 |

---

## §8 Clasificación de raíces

1. **PÉRDIDA (estructural, no de almacenamiento).** Todo lo commiteado sobrevive; lo que no llega
   a commit no existe para la sesión siguiente. Fuentes: workspace efímero (AGENTS.md:71-89),
   sesiones que mueren por contexto antes del commit de entrega (H4), y decisiones/volcados que solo
   viven en el chat o el teléfono. Indicador: la carga de continuidad se movió a diarios append-only
   (REGISTRO/CHAT) que crecen sin tope (H12). [V]
2. **FRESCURA sin canario de prosa.** Los canarios vigilan marcadores y conteos, que el proceso
   mecánico del bump mantiene al día; la prosa de ESTADO/AGENTS se estanca sin alarma (H6-H8) y el
   paquete handoff caduca en silencio (H1). El «re-validar TODO» es la red de seguridad — y también
   el costo repetido que el usuario percibe como pérdida. [V]
3. **LEGIBILIDAD.** El protocolo exige leer enteros archivos que ya no caben (H12); PROBLEMAS
   mezcla índice y detalle en celdas kilométricas (H9, H15); ninguna cabecera-resumen orienta antes
   de leer (H13). Esta raíz alimenta la raíz 1 (muerte por contexto). [V]
4. **DUPLICACIÓN (consumida del PR #44, no re-medida).** 115 datos duros duplicados y 32 superficies
   donde nacía el drift; el PR #44 ataca esta raíz — pero no las otras tres (§E.1), y no conoce
   handoff/ (H16). [V]

---

## §9 Plan PRIORIZADO de remediación (para una orden posterior — NO ejecutado aquí)

**Respuesta a la pregunta explícita de la orden («¿qué se arregla primero y qué queda fusionado con
el PR #44?»):**

**P0 — lo primero, fuera del PR #44, barato y desbloquea todo el arranque (frescura):**
1. **Tabla «Estado vigente» de ESTADO.md regenerable por script** (máquina + anclas; decide la
   pregunta abierta nº 1 del PR #44 a favor de «regenerable») o, mínimo, **canario de CI de edad de
   cabecera** («actualizado <fecha>» ≤ N pushes). Ataca H6-H8, la causa de que cada sesión fría
   parta de datos falsos. [I propuesta]
2. **Fix del contador open-issues** («Abierto|Abierta», y opcional tope de celda en PROBLEMAS):
   1 línea de regex del checker; cierra H15 y endurece la regla 4. [I propuesta]

**P1 — fusionado con el PR #44 (misma rama, misma orden de merge, NO otra superficie):**
3. Rol decidido para `docs/handoff/` dentro del modelo 32→9 (viva con canario de corte o
   congelada) — el PR es el vehículo natural porque ya reparte roles y congela 23 superficies
   (H16). [I]
4. Reglas «punta-es-punta» y «cobertura de filas nuevas por merge» como Reglas 7/8 del checker,
   junto a las 5/6 que el PR ya añade (H7, H9). La regla «regenerar ESTADO por API» descartada
   (H17) puede reabrirse como job de CI (red disponible), dejando el modo local stdlib. [I]

**P2 — aligerado de lectura (después del PR, encargo propio):**
5. Cabecera-resumen ejecutiva (corte + 5–10 líneas + punteros) en REGISTRO/CHAT/PROBLEMAS/
   VALIDACION/CHANGELOG; índice de 1 línea por fila en PROBLEMAS con el detalle enlazado; hacer
   cumplir las «máximo 5 líneas» del chat moviendo el 📲 a su única cuna (REGISTRO) — hoy el chat
   duplica 7 bloques 📲 por bloque de entregas (H12-H14). [I]
6. Decidir la 4.ª pregunta del PR #44 (merge del propio PR) — sigue SIN MERGE a la espera de orden
   expresa del usuario; su rama está detrás de main y su inventario necesita el rebase mental del
   punto 3. [V estado; I recomendación]

**Qué NO hacer primero:** no reordenar ni reescribir REGISTRO/CHANGELOG (append-only es la regla y
la trazabilidad es el activo más sano del repo); no mergear el PR #44 solo por higiene — conviene
resolver antes su H16 (handoff) para no dejar una superficie viva sin dueño.

---

## §10 Límites de esta evaluación (vacíos documentados)

- **[N] Rotación del token del usuario:** no verificado ni tocado (decisión suya; OPEN_ISSUES §C.5).
  Esta orden usó el token solo en memoria (variable de proceso) para la API; nunca se copió a
  disco nuevo ni se imprime aquí.
- **[N] Verificación física de releases:** los sha256/tamaños de APK citados son los documentados
  por el repo (BUILD-INFO/triple verificación del agente); esta orden NO descargó los APK para
  re-verificarlos (fuera de alcance: solo lectura diagnóstica).
- **[N] Logs completos de CI:** las runs se citan por su documentación en REGISTRO/commit messages,
  no re-descargadas de la API de logs.
- **[I] Métrica F:** la atribución de causa de las 66 runs rojas es la que el propio REGISTRO
  etiqueta; 30 filas de la era temprana carecen de etiqueta y se reportan como bloque aparte. Los
  scripts de conteo quedan en `/home/z/my-project/scripts/analisis_continuidad.py` y
  `analisis_f_refinado.py` (reproducibles sobre cualquier clon).
- **[I] Umbral de legibilidad de §D:** 50 KB / 1.000 líneas es una convención operativa declarada
  por esta orden, no una norma del repo.
- No se ejecutó remediación alguna: sin push, sin ramas, sin commits, sin merges. El clon de
  trabajo vive en `/home/z/my-project/repos/mihonfix` (local, efímero fuera de este sandbox).
