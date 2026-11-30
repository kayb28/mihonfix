# INFORME_RECONCILIACION.md — reconciliación errores↔código + build corregida + Ronda 3 ajustada

> **SNAPSHOT CONGELADO** (compactación documental, orden del usuario 2026-12-02): este
> informe se publicó una vez y NO se actualiza. Correcciones: nota fechada nueva al final
> (append-only) o informe v2 nuevo. Novedades y estado vigente: `docs/REGISTRO.md`.


> Orden del usuario «reconciliación errores↔código + build corregida + Ronda 3 ajustada», firmada
> `[USUARIO | 2026-12-02 UTC | reconciliación errores↔código + build corregida + Ronda 3]`.
> Regla nueva del usuario que motiva este informe: **NO se mantienen errores abiertos cuyo parche ya
> existe en el repo** — eso provoca arreglar lo ya cubierto y builds sucesivas para el mismo problema;
> consolidar en UNA fila canónica por problema, con los reintentos anotados como historia. PROBLEMAS.md y
> REGISTRO son append-only: se cierra/anota, nunca se borra historia; el ESTADO debe ser exacto.
>
> Datos de build (shas de merge, runs de CI, sha256/tamaño del APK): ver §2.3 — se anotan al
> publicar la release. Los placeholders `<…>` de este informe se rellenan con datos verificados por API.

## 1. Tarea 1 — tabla de reconciliación «error → parche → commit/PR/build → veredicto»

### 1.1 Los PRs de código #20–#26 (los 6 abiertos; #24 ya mergeado)

Ninguno de los seis tiene su fix en `main` por otra vía (sus ramas nunca se mergearon y ningún otro
PR/commit trae el mismo arreglo — verificado contra el árbol post-#39 `c94c5c71b`): los seis son
**SIN PARCHE en main → se integran** (era el plan de la Enmienda A: bugfix → merge → T-15.5).

| Error / PR | Qué arregla | Veredicto | Parche (ancla) |
|---|---|---|---|
| Fallo F — imágenes largas COMPRIMIDAS en EXPERIMENTAL | **#21** `fix/fallo-f-calidad` — `LongStripFitPolicy`: fit-ancho + ventana + pan acotado (mecanismo del HQ) | SIN PARCHE en main → **INTEGRADO** | merge `<sha7-21>` + release `v0.21.3-fork.41` |
| Fallo G — «Editar dominio» no descubrible | **#20** `fix/p8-descubribilidad` — sección «Editar dominio» en detalles de la extensión (G1/G2, `DomainRuleUi`) | SIN PARCHE en main → **INTEGRADO** | merge `<sha7-20>` + release `v0.21.3-fork.41` |
| P8-fixes — 3 bordes de la auditoría del PR #18 | **#22** `feat/p8-fixes` — snackbars de guardar/borrar, variante www. automática (par exacto+www.), diálogo no colgado | SIN PARCHE en main → **INTEGRADO** (con re-reparto post-#39, orden §2.2a) | merge `4d5f5af` + release `v0.21.3-fork.41` |
| P10 — correctivo de auditoría P0/P1 (migración, red, visor) | **#23** `fix/p10-auditoria-p0p1` — guardas de migración (T-10.1..5), red/visor (T-10.6..14), verdicts V1–V5 | SIN PARCHE en main → **INTEGRADO** | merge `<sha7-23>` + release `v0.21.3-fork.41` |
| T-C — reintento sin efecto visible | **#25** `fix/t-c-reintento-sin-efecto` — lote sobre la lista visible + aviso «N reintentados: M bien, K siguen fallando» | SIN PARCHE en main → **INTEGRADO** | merge `<sha7-25>` + release `v0.21.3-fork.41` |
| T-D — actualizar según filtros + recuento en notificación | **#26** `feat/t-d-actualizar-segun-filtros` — `LibraryUpdateScope`/`LibraryUpdateProgressPolicy`, «X de Y títulos» | SIN PARCHE en main → **INTEGRADO** | merge `<sha7-26>` + release `v0.21.3-fork.41` |

### 1.2 La auditoría de los «9 bugs (3 altos) en los diffs de #20–#26»

**Nota de método (honestidad):** la enumeración de aquella auditoría externa (PROMPT 15/16) NO vive en
el repo (fue material de sesión, no versionado) — el REGISTRO la cita como fila de PROBLEMAS sin
desglose. Esta orden (§1) manda reconciliar auditando los diffs REALES: se re-auditó el 100 % del
código de los 6 diffs (~2.600 líneas añadidas: políticas puras, wiring, tests) contra el árbol
post-#39. Hallazgos:

| # | Hallazgo | Severidad | Veredicto | Parche (ancla) |
|---|---|---|---|---|
| 1 | **Frontera de `ScopeTransport.transportFor` off-by-overhead** (PR #26): dejaba pasar como `Data` hasta 1280 ids (1280×8 = 10.240 = límite exacto), pero el payload serializado real incluye la clave (`writeUTF ≈ 11 B`), el byte de tipo y el contador de 4 B → un lote de **1279–1280 ids lanza `IllegalStateException` en el enqueue** — exactamente el crash de biblioteca grande que T-X7 existía para prevenir (el KDoc propio decía «~1.270 títulos») | **ALTA** (crash) | SIN PARCHE → **ARREGLADO** | commit `be9a315` (rama de #26, incluido en el merge `<sha7-26>`) |
| 2 | KDoc de `LongStripFitPolicy.panRangePx` con párrafo «RED state» obsoleto (PR #21): describía el estado rojo intermedio de T-X3 («el visor duplica la fórmula SIN zoom») como vigente — el visor YA delega con zoom desde `b0b9961d` | BAJA (doc engañosa) | SIN PARCHE → **ARREGLADO** | commit `6cf8cad` (rama de #21, incluido en el merge `<sha7-21>`) |
| 3 | KDoc de `MigrationGuardPolicy.trackMigrationPlan` con el mismo patrón «RED state» obsoleto (PR #23) — el overload SÍ distingue los dos null desde T-X2 verde | BAJA (doc engañosa) | SIN PARCHE → **ARREGLADO** | commit `9a608ae` (rama de #23, incluido en el merge `<sha7-23>`) |
| 4 | KDoc de clase de `WebViewFallbackPolicy`: la enumeración «{403,405,406,409,425,429} + 5xx» omitía los **404/410 que el set SÍ incluye** (decisión D-A: muros soft-404 sirven página a navegadores) | BAJA (doc ≠ código) | SIN PARCHE → **ARREGLADO** | commit `9a608ae` (rama de #23, incluido en el merge `<sha7-23>`) |

**Sobre los 9 originales:** los diffs YA incorporan los correctivos de las auditorías anteriores
empotrados en las ramas — T-X1..T-X8 (PROMPT 14: el recuento ok/still-failing del T-C, la identidad
del aviso, el botón visible por scope, el rango de pan con zoom del Fallo F, los tracks no migrados,
el transporte de scope, el arranque veraz) y D-A/D-B/E2/R6 (auditoría pre-merge del #23: 404/410 en
el set, locks fuera del LRU, R6 de tracks, upserts parciales recuperables) — es decir, buena parte de
lo que aquella auditoría pudo ver está **YA PARCHEADO dentro de los propios diffs**. Del resto de
candidatos evaluados en esta re-auditoría, se desestimaron como no-bugs (decisiones de diseño
documentadas): la expulsión LRU de enfriamientos a 128 hosts (trade-off del tope de memoria, sin
invariante — los locks sí quedaron fuera del LRU por E2), la nota de refresco de la sección
«Editar dominio» al re-entrar (limitación documentada por el autor), y el recuento en el TÍTULO vs
TEXTO de la notificación (el porcentaje queda en el título — se acompañan, no se reemplazan).
La fila «9 bugs (3 altos)» se CIERRA con este encargo de bugfix + la orden de merge (su condición de
cierre original), con la salvedad de método: 4 hallazgos reales (1 alto) arreglados en las ramas, los
demás cubiertos por los correctivos ya empotrados o desestimados con justificación.

### 1.3 Filas de PROBLEMAS.md (estado tras el tren)

| Fila (estado en main pre-tren) | Veredicto | Estado tras esta orden |
|---|---|---|
| Reparador: rutas WebView sin validar en dispositivo (F4) | SIN PARCHE — solo la ejecuta el usuario | **ABIERTA** (Ronda 3 v2, W4 + confirmación puntual W1/W2; W1/W2 validados por uso real según el usuario) |
| Reparador: pasada en calma sin validación en dispositivo (F4) | SIN PARCHE — solo la ejecuta el usuario | **ABIERTA** (Ronda 3 v2, opcional b; difiere si no procede) |
| Fallo D — DecodeException: Truncated WebP en STOCK/HQ | SIN PARCHE — ruta (a) aprobada para Bloque B pero NUNCA implementada; ruta (b) aplazada al rebase v0.21.4 (upstream PR #3786) | **ABIERTA** — excluida del mínimo de esta build por el usuario (su lista mínima no la incluye) |
| Fallo F — imágenes largas COMPRIMIDAS en EXPERIMENTAL | SIN PARCHE en main (la build df543f9 NO incluía el PR #21 — nota del usuario §3) → **INTEGRADO** por el tren | **ABIERTA hasta validación en dispositivo** (Ronda 3 v2: tira larga en EXPERIMENTAL, continuo y paginado) |
| Fallo G — «Editar dominio» no descubrible | SIN PARCHE en main → **INTEGRADO** por el tren (fila nueva añadida en el merge de #20 con el marcador en el mismo commit) | **ABIERTA hasta validación en dispositivo** (Ronda 3 v2: la entrada nueva de W4 usa la sección de la extensión) |
| 9 bugs (3 altos) en los diffs de #20–#26 | Encargo de bugfix + orden de merge (condición de cierre original) | **CERRADA** — anclas: `be9a315`/`6cf8cad`/`9a608ae` + merges del tren + release `v0.21.3-fork.41` |
| T-15.5 migración de policies a fork-core | SIN PARCHE — fases NO ordenadas en esta orden | **ABIERTA — DESBLOQUEADA** (el tren era su bloqueo; ejecutarla exige encargo aparte) |
| Validación en dispositivo de T-15.9 (pantalla de diagnóstico) | SIN PARCHE — dispositivo | **ABIERTA** |
| Dispatch de determinismo (solo medido en infra/* y un dispatch) | Vigilancia — SIN PARCHE (no es error) | **ABIERTA** — nueva medición en main: el job Determinism del push final (run `46502031689`, success = IDENTICAL por diseño del check) mide main por primera vez |
| Release por merge: tag derivado del versionCode congelado | Decisión §6.5a del 2026-12-01 | **CERRADA** al publicarse `v0.21.3-fork.41` por el push del bump (fila ya cerrada en la rama de #43 con el plan) |
| Regla 2 del checker frágil | SIN PARCHE (el fix de endurecimiento no está encargado aquí) | **ABIERTA** |

Marcador `open-issues`: 9 → **9** tras esta orden (cierran «9 bugs» y «release por merge» — 11 en el pico del tren con Fallo F/G nuevas — y abren Fallo F/G como filas de validación en dispositivo).

### 1.4 Ítems «pendiente confirmar» del REGISTRO

Los «pendiente confirmar» vivos en el REGISTRO son entradas HISTÓRICAS de fases rehechas después
(migración con matchers fases 1–2 y auditoría de 8 modelos, selector de visor, remedio de backup):
sus flujos fueron reemplazados (reparador de enlaces B1–B4, P10, selector STOCK/HQ/EXPERIMENTAL) o
son acciones de dispositivo del usuario que ninguna build posterior puede «confirmar» por él. La
superficie de confirmación vigente es la **Ronda 3 v2** (arriba) + los checklists de dispositivo de
los informes de los PRs integrados. No se reescriben (append-only): quedan como historia con su
estado.

### 1.5 Patrón de builds del CHANGELOG (regla del usuario)

Verificado: la cadena de builds 29/10–15/11 que reintentaban el mismo problema (Fallos A/B/E del
visor) queda como HISTORIA consolidada — cada problema tiene UNA fila canónica en PROBLEMAS con sus
reintentos anotados dentro (p. ej. Fallo B: `d3255b6` → regla estable `e3ade9c` → validada 26/11), y
los builds sucesivos de un mismo fallo se citan como reintentos, no como trabajo pendiente. Ninguna
fila abierta duplica un problema ya cubierto (verificado fila a fila en §1.3).

## 2. Tarea 2 — el tren de merges, bump y build corregida

### 2.1 Fixes previos (encargo §2.1) — ver §1.2, tabla de hallazgos: los 4 commits en las ramas de los PRs.

### 2.2 El tren (merge-commit por defecto, §6.3; conflictos de REGISTRO conservando TODAS las entradas)

| Paso | PR | Merge commit | CI |
|---|---|---|---|
| 1 (§2.2a re-reparto) | #22 | `4d5f5af` | **doble verde** en su propio push: Build & Test `46497242740` + Build APK `46497242768` |
| 2 | #26 | `828a059` | en el push del lote (ver abajo) |
| 3 | #21 | `697f2a8` | en el push del lote |
| 4 | #23 | `b9f61fb` | en el push del lote |
| 5 | #25 | `5cbe292` | en el push del lote |
| 6 | #20 | `58fa20a` | en el push del lote |
| 7 | #41 | `9b81d8a` | en el push del lote |
| 8 | #42 | `ab56de4` | en el push del lote |
| 9 | #43 | `a18a18a` | en el push del lote |
| 10 (§2.3) | bump 40→41 + marcadores (mismo commit) | `beafcf2` | lote: rojo (ver incidente) → fix `1888789` → verde `<run-final>` + release |

**Incidente del lote (causa raíz + fix, sin rollback)**: el primer push del lote (9 merges + bump,
`beafcf2`) quedó ROJO (runs `46500527035` / `46500528327`: `:app:compileDebugKotlin` —
`Unresolved reference 'DomainOverrideRule'` en `ExtensionDetailsViewModel.kt:152`). Causa raíz:
**colisión #20↔#39** — la misma clase de colisión que la #22↔#39 que el usuario ordenó resolver con
re-reparto, pero mordiendo a #20: el piloto T-15.10 (merge #39) movió `DomainOverrideRule` a
`fork.core.network`, y el FQN viejo `eu.kanade.tachiyomi.network.DomainOverrideRule` de #20 compilaba
en su rama (base pre-#39) pero no en el árbol fusionado. Git no la puede ver (FQN en código de otro
módulo, no el fichero movido). Fix mínimo como commit directo de integración (`1888789`, la misma
adaptación que el piloto aplicó a `SourcesViewModel`), verificado con grep (0 ocurrencias del FQN
viejo) y re-push. Cero relación con la auditoría (los 6 diffs usan el store inyectado, no el FQN).

Notas de resolución: `INFORME_FALLO_F.md` (add/add #20 vs #21) → gana la versión de #21 (la del
fix real, con T-X3; la de #20 era un borrador duplicado más corto); el CHANGELOG de #23/#25/#26 se
resuelve conservando todas las entradas en la zona del fork (regla §5.8, orden cronológico); el
AGENTS.md de #23 se resuelve contra el AGENTS vigente (renumeración §5, bullet P10 conservado) y
los claims de versionCode se sincronizan al 41 en el mismo commit del bump (Reglas 1/2 del checker).
Nota de higiene del proceso: el primer intento del merge #42 dejó un bloque de conflicto de
REGISTRO sin resolver (la cadena de shell se cortó por el exit 1 de `grep -c` en un conteo 0) —
detectado por verificación, el merge se rehízo limpio (`ab56de4`) ANTES de ningún push; el
incidente queda documentado aquí como historia, sin rastro en main.

### 2.3 Build corregida entregada

### 📲 BUILD PARA INSTALAR

- **Release: `v0.21.3-fork.41`** (job «Publish GitHub Release», run **46502031689**, commit `1888789b4` — doble verde: «Build & Test» `46502031491` + «Build APK» `46502031689`, todos los jobs success, incluido APK Determinism Check en main por primera vez: IDENTICAL).
- **APK: `MihonFix-0.21.3-build-1888789-20261130-2003-arm64.apk`** — 35.272.914 bytes — sha256 `8f65446bdcab533c86bb84cdddd27a2d44eb23c2cd8825a399f925d79e11e527` (triple verificado 3/3: BUILD-INFO de la release == digest del asset == sha256 de la descarga).
- **Firma: ESTABLE** — cert `DE7889F34D731EF961794F0837B78B86D025387F20E036F357C94742D1296AD0`, verificado con `scripts/verify_apk_signature.py`; **instala ENCIMA de `MihonFix-0.21.3-build-df543f9-20261130-0159-arm64.apk` sin desinstalar** (mismo certificado, versionCode 40 → 41 verificado en el binario por BUILD-INFO).
- Artefacto de CI: `INSTALAR-1888789b49a22ac239f5c93b7a4dcf3028b52f82` (30 días) — además del APK de la release.
- **Correcciones incluidas respecto a df543f9** (mínimo exigido por la orden §2.5, todo incluido y verificado por CI + tests): **Fallo F** — páginas altas a fit-ancho con ventana y pan, el mecanismo del HQ (`LongStripFitPolicy`, #21); **Fallo G** — sección «Editar dominio» descubrible en detalles de la extensión (#20); **T-C** — reintento sobre la lista visible + aviso «N reintentados: M bien, K siguen fallando» (#25); **T-D** — actualizar biblioteca según filtros + recuento «X de Y títulos» en la notificación (#26); **P8-fixes** — snackbars, variante www. automática (par exacto+www.), diálogo no colgado (#22, con re-reparto post-#39); **P10** — correctivo de auditoría P0/P1: guardas de migración (capítulos del target, favoriteAt, tracks no migrados con aborto del replace, maxChapterRead), red (sonda lazy, cliente fresco, timer cancelable, clave de sesión, FALLBACK_CODES deterministas, LRU 128, REUPLOAD≤2, Retry rehabilitado) (#23). Además: los 4 fixes de la auditoría de esta orden (frontera T-X7 + 3 de doc) y los fixes de las auditorías empotradas (T-X1..T-X8, D-A/D-B/E2/R6).

## 3. Tarea 3 — Ronda 3 ajustada

`docs/VALIDACION_DISPOSITIVO.md` — Ronda 3 v2 (sustituye a la del 2026-11-30): W1/W2 VALIDADOS POR
USO REAL (evidencia de campo del usuario) + confirmación puntual opcional; W4 con fuente «muerta»
via Editar dominio (`http://muerta-prueba.invalid`, sin modo avión — W3 exención deliberada);
prueba de tira larga en EXPERIMENTAL (continuo y paginado) — la build df543f9 NO traía el Fallo F,
esta sí; pasada en calma (opción b) con la misma fuente muerta — difiere si no procede, fila
abierta. Anclada a la build de §2.3.

## 4. Estado final y pendientes

- **Filas abiertas: 9** (dos F4 de dispositivo, Fallo D, Fallo F y Fallo G — validación en
  dispositivo con la Ronda 3 v2 —, T-15.5 DESBLOQUEADA, T-15.9, dispatch determinismo — con
  primera medición en main anotada, run `46502031689` IDENTICAL —, Regla 2 frágil).
- **PRs #20–#26: MERGEADOS** (los 6 abiertos; #24 lo estaba). **PRs del correctivo: MERGEADOS** (#41→#42→#43).
- **Rollback disponible**: tag `pre-corrective-20261130` + bundle `mihonfix-precorrective-20261130.bundle`
  (sha256 intacto) + espejo privado `kayb28/mihonfix-backup-precorrective` — se conservan hasta OK
  explícito de borrado.
- **Token de alcance ampliado**: rotación al cierre de este ciclo (usuario); nunca en disco del repo.
- Próximos pasos naturales (SIN orden): ejecutar la Ronda 3 v2 (usuario), T-15.5 (encargo aparte), T-15.9 (dispositivo), bugfix del Fallo D (Bloque B, encargo aparte).
