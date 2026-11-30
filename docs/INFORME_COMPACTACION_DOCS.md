# INFORME_COMPACTACION_DOCS.md — compactación del sistema documental (metodología A–E)

> **SNAPSHOT CONGELADO** (compactación documental, orden del usuario 2026-12-02): este
> informe se publicó una vez y NO se actualiza. Correcciones: nota fechada nueva al final
> (append-only) o informe v2 nuevo. Novedades y estado vigente: `docs/REGISTRO.md`.

- **Orden:** «compactación del sistema documental + cierre de pendientes de revisión»,
  firmada `[USUARIO | 2026-12-02 UTC | compactación documental + ratificaciones R1–R3]`.
- **Motivo del usuario (§0):** de I1–I15, 14 problemas fueron de docs/proceso y 1 de código;
  causa raíz = superficie de docs vivos enorme para el tamaño del proyecto, cruzada a mano
  por sesiones con memoria efímera → drift de versiones, fechas, atribuciones y convenciones.
  El código tenía barreras (tests, CI); los docs no hasta `check_docs_consistency.py`.
  Objetivo: reducir las superficies vivas donde nace el drift, sin perder trazabilidad.
- **Rama:** `correctivo/compactacion-docs` (desde `main` `6ace1da9b`), PR abierto contra `main`
  SIN MERGE hasta orden del usuario. Corre en paralelo con la Ronda 3 v2: no toca dispositivo ni la build
  vigente (`MihonFix-0.21.3-build-1888789-…-arm64.apk`, release `v0.21.3-fork.41`).

## A. Inventario medido (con `scripts/medir_duplicacion_docs.py`, reproducible)

Medición sobre `main` `6ace1da9b` (ANTES). «Duplicados que toca» = valores de datos duros
(shas completos + run ids de Actions) citados en >1 documento — la cuna del drift.

| Superficie | Para qué sirve | Quién la escribe | Datos duros citados | Duplicados que toca |
|---|---|---|---|---|
| `docs/REGISTRO.md` | diario operativo | toda sesión (agente) | 887… (shas, run ids, builds, fechas) | **88** (el certification point: casi todo se duplicó en otro lado) |
| `docs/ESTADO.md` | estado vigente | agente, por sesión | shas de build, run ids, versiones | **35** |
| `CHANGELOG.md` | cambios visibles por build | agente, por evento | run ids, shas, builds | **27** |
| `docs/INFORME_CORRECTIVO.md` | informe del correctivo | agente (se extendía §9/§10: vivo) | shas, run ids | **25** |
| `docs/INFORME_CONTINUIDAD_APK.md` | informe forense de builds | agente (vivo en su día) | shas de artefactos, run ids | **24** |
| `docs/PROBLEMAS.md` | filas de problemas | agente | anclas (commits, builds) | **12** |
| `docs/CHAT_EQUIPO.md` | coordinación | agente | run ids citados | **9** |
| `AGENTS.md` | reglas de proceso | agente | versionCode, puntas, PRs (¡reglas con estado!) | **8** |
| `docs/INFORME_REPARADOR_ENLACES_B1-B4.md` | informe del reparador | agente | shas, builds | **8** |
| `docs/INFORME_VISOR_T1-T7.md` / `INFORME_RECONCILIACION.md` | informes | agente | shas, run ids | 7 / 7 |
| `docs/INFORME_FALLO_F.md` / `FALLO_E` / `FALLO_G` | informes de fallo | agente | shas, run ids | 5 / 4 / 4 |
| Otros INFORME_* (×11) + ADOPCIONES/ADR/CAMBIOS_FORK/POLITICA/RESEARCH/TRASPASO/WEBGPU | snapshots de decisión/investigación | agente (algunos se actualizaban) | variables | 0–4 cada uno |
| `docs/VALIDACION_DISPOSITIVO.md` | checklist de dispositivo | usuario + agente | builds, sha256 | 4 |
| `docs/HISTORIA.md` / `README.md` | narrativa / portada | agente | versiones, builds | 3 / 2 |

**Métrica ANTES:** 32 `.md` (9 núcleo + 23 que en la práctica se mantenían actualizables —
16 `INFORME_*` vivos, p. ej. `INFORME_CORRECTIVO.md` creció con §9/§10); **1.325 valores de
datos duros citados (887 shas + 438 run ids); 115 duplicados en >1 documento**; top pares:
`INFORME_CONTINUIDAD_APK↔INFORME_CORRECTIVO` 20, `CHANGELOG↔REGISTRO` 13, `ESTADO↔REGISTRO` 8.

## B. Mi propuesta (diseñada desde el dolor de estas sesiones)

Redactada desde la experiencia directa del drift que yo mismo produje/suí entre sesiones
(los 5 errores de claims de versionCode en un bump; los marcadores `open-issues` en 3 commits
del tren; `INFORME_FALLO_F.md` duplicado entre dos ramas; REGISTRO vs CHANGELOG contando lo
dos veces; informes que había que mantener vivos):

1. **Un solo dueño por tipo de hecho.** Cada dato duro (sha, run id, versión, fecha, recuento)
   vive en UN documento-fuente y los demás **enlazan**: REGISTRO = eventos (builds, merges,
   runs, bloques 📲 de entrega); Gradle+ESTADO = versión actual; BUILD-INFO de la release =
   datos del APK. Nada de copiar entre ellos.
2. **El estado es máquina o no es estado.** ESTADO reducido a marcadores + tabla de anclas
   hacia REGISTRO (cero narrativa nueva); lo no verificable sin red/git no es regla, es deseo.
3. **El checker es a los docs lo que los tests al código**: extenderlo SOLO con reglas
   verificables sin red ni historia (regex sobre texto); lo que necesite git/API queda como
   regla de proceso (AGENTS), no regla máquina — la lección de I8 (check de commits, frágil
   en checkout depth=1).
4. **Informes = snapshots.** Publicados una vez; corrección = nota fechada append. Un informe
   vivo es una segunda copia de la verdad esperando a divergir.
5. **El historial no se toca.** Append-only en todas partes: la compactación cambia hacia
   quién irán las NUEVAS entradas, no reescribe las viejas.

## C. Comparación con la propuesta del usuario (§3 de la orden)

Su propuesta es **válida y correcta en el núcleo** — y converge con la mía porque parte del
mismo diagnóstico (fuente única, informes congelados, AGENTS sin datos, checker extendido).
Criterios:

| Criterio | Su propuesta (§3) | La mía (B) | Síntesis adoptada |
|---|---|---|---|
| Menos superficies vivas | ✓ roles nítidos por doc | ✓ igual + congela también los 7 no-INFORME que su lista no nombra (ADOPCIONES, ADR-001, CAMBIOS_FORK, POLITICA_MERGES, RESEARCH, TRASPASO, WEBGPU_PROGRESS) | Congelados los 23 (16 INFORME_* + 7) con nota en cabecera |
| Cero duplicación de datos duros | ✓ «un hecho vive en UN documento» | ✓ igual + el matiz de que el 📲 y la tabla de ESTADO **enlacen** en vez de copiar | REGISTRO = única cuna de datos de build; CHANGELOG sin sha/run ids (Regla 5); AGENTS sin run ids/shas (Regla 6) |
| Trazabilidad intacta | ✓ pasado intacto | ✓ igual (append-only) | Nada se reescribe; notas de congelación + enlaces |
| Coste por sesión | ✓ una superficie por tipo de evento | ✓ igual + reglas de checker gratis (<5 s, local) | Ídem + Reglas 5/6 en CI |

Divergencias resueltas: (1) su «ESTADO regenerable desde scripts» lo implemento como
«estado verificado por máquina + tabla de anclas» — regenerar al 100 % exigiría API/git en
cada sesión (coste) y el checker es stdlib sin red; queda como decisión pendiente (ver bloque
final). (2) Su «CHANGELOG generado resumiendo REGISTRO»: el resumen se escribe a mano (sin
script nuevo) pero SIN datos duros y con ancla al tramo de REGISTRO — un resumen con sha/run
ids sería duplicación por diseño. (3) Los marcadores `build-state` en los 4 docs vivos se
mantienen: es duplicación deliberada ya verificada por el checker (Regla 1), no drift.

## D. Decisión

**Síntesis: se adopta la propuesta del usuario íntegra (es válida) + los tres matices de la
mía** (congelar también los 7 no-INFORME; 📲 y tabla de ESTADO enlazan en vez de copiar;
marcadores build-state se quedan por ser duplicación verificada) + la extensión del checker
con las reglas máquina que son robustas sin red ni historia:

- **Regla 5** — CHANGELOG solo-releases desde la fecha de corte 2026-12-02: encabezados con
  fecha; entradas post-corte citan su tag `v...-fork.N` y no contienen run ids ni shas
  completos. `## [Unreleased]` de upstream exento (convención suya, intocable).
- **Regla 6** — AGENTS sin run ids ni shas completos fuera de vallas y zonas congeladas.
- **Zonas `<!-- frozen -->`** — sintaxis de congelación local: pares balanceados (exigido) y
  su contenido queda fuera de las Reglas 2/3/6 (historia).
- **Descartadas CON porqué:** validar tags de CHANGELOG contra `git tag` (checkout depth=1
  en CI: mismo fallo que I8, no robusto); verificar que los INFORME_* no cambian tras
  publicarse (necesita historia de git, el checker corre en un snapshot); regenerar ESTADO
  desde la API (necesita red+token; queda como regla de proceso/decisión pendiente).

## E. Qué se implementó (commits de `correctivo/compactacion-docs`; el PR de esa rama contra `main`)

| Commit | Contenido |
|---|---|
| `027aeaa` | (A) `scripts/medir_duplicacion_docs.py` — métrica reproducible |
| `dc520d2` | R1: regla formal fix-forward (CI roja en trenes pusheados) en el checklist de cierre |
| `c2a9658` | R2: redacción definitiva §6.5a «UN bump + release por PUSH a main» (fila de PROBLEMAS + checklist) |
| `a98218f` | R3: convención de fechas orden vs commit/CI (manda GitHub) en las convenciones de REGISTRO |
| `d34f5bb` | AGENTS §9 «Sistema documental compactado» (regla de fuente única + roles) + §3/§4 congeladas (`<!-- frozen -->`) |
| `4989359` | CHANGELOG: nota de cabecera releases-only (corte 2026-12-02) |
| `b25b6c5` | ESTADO: nota de cabecera — SOLO estado máquina + tabla de anclas |
| `a300552` | PROBLEMAS: nota de cabecera — SOLO filas, diagnósticos en REGISTRO/INFORME |
| `b891f9e` | 16 `INFORME_*`: nota «SNAPSHOT CONGELADO» |
| `8b7adc5` | 7 no-INFORME (ADOPCIONES, ADR-001, CAMBIOS_FORK, POLITICA_MERGES, RESEARCH, TRASPASO, WEBGPU): «SNAPSHOT CONGELADO» |
| `46afc7b` | Notas de ROL: HISTORIA, CHAT_EQUIPO, VALIDACION_DISPOSITIVO (checklist viva, excepción funcional), README |
| `2097674` | REGISTRO: nota de ROL (único diario + única cuna de datos duros de build) + convención TRASPASO/CHANGELOG |
| `8fef0a5` | Checker: Reglas 5 y 6 + zonas frozen (rojo→verde demostrado con mutaciones revertidas) |
| (este) | Este informe (A–E) |

**Métrica final (antes → después):**

- Superficies vivas: **32 actualizables en la práctica → 9 con rol acotado** (REGISTRO por
  evento; CHANGELOG solo por release; ESTADO solo máquina; PROBLEMAS solo filas; AGENTS solo
  reglas; CHAT coordinación; VALIDACION checklist; HISTORIA solo consolidaciones mayores;
  README portada) + 23 snapshots congelados (solo admiten nota fechada append).
- Superficies donde pueden nacer datos duros de build: **32 → 1** (`docs/REGISTRO.md`; el
  BUILD-INFO de cada release es la fuente primaria externa).
- Duplicaciones de datos duros existentes: **115** — se conservan intactas (append-only:
  son historia; reescribirlas es justo lo que esta orden prohíbe). Las NUEVAS quedan
  bloqueadas por las Reglas 5/6 (CHANGELOG sin sha/run ids post-corte; AGENTS sin run
  ids/shas) + la regla de proceso de anclas en ESTADO (verificado localmente:
  `check_docs_consistency.py --check` SIN ERRORES tras cada commit).
- Verificación: checker con 6 reglas (4 existentes + 5/6 nuevas), < 5 s, stdlib, corre en CI
  en ambos workflows.

## Decisiones que requieren al usuario

1. **ESTADO «regenerable desde scripts»:** implementado como «verificado por máquina +
   tabla de anclas». Si quiere regeneración 100 % automática (script con API/git que
   reconstruya la tabla cada sesión), es un encargo aparte (coste: red+token por sesión).
2. **Entrada de CHANGELOG por release = resumen SIN sha256/run ids + ancla al tramo de
   REGISTRO** (síntesis de D.2): si prefiere el resumen CON los datos duros de build, la
   Regla 5 se relaja y vuelve la duplicación.
3. **Marcadores `build-state` en los 4 docs vivos:** se mantienen (duplicación verificada
   por la Regla 1, no drift). Si prefiere reducirlos a solo ESTADO, es un cambio de checker
   + 3 docs, aparte.
4. **Merge del PR de la rama:** todo listo (checker verde en la rama); SIN MERGE hasta su orden.
