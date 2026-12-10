# ADR-001 — Aislamiento del fork frente a upstream (módulo `fork-core`)

> Estado: **ACEPTADO (propuesta)** — T-15.10, PROMPT 15, 2026-11-29. La ejecución
> completa es T-15.5 y está **bloqueada por la Enmienda A** (bugfix + merge de #20–#26
> primero). Este ADR decide la ARQUITECTURA; el piloto que la valida está en la rama
> `infra/t15-10-fork-core-pilot` (nunca mergeada sin orden del usuario).

## Contexto — medido contra upstream (merge-base `e588e0435`)

Diff del fork contra la base upstream (API compare, corte 2026-11-29, `main` c196c915):
**382 commits, 175 ficheros**. Reparto de la superficie que el rebase anual de upstream
tendrá que reconciliar:

| Zona | Ficheros | Observación |
|---|---|---|
| `app/` | **102** | El grueso: reparador de enlaces (RepairLinksViewModel 689 + MetadataMatcher 667 + tests 1487), visor WebGPU (~2500), botón Reintentar, pantalla de filtros |
| `core/common/` | **13** (2012 líneas) | 9 ficheros AÑADIDOS por el fork (WebViewFetchFallbackInterceptor 844, WebViewFallbackPolicy 151, FetchSession 149, DomainOverride 136 + interceptor 36 + tests 628) y **5 upstream MODIFICADOS**: NetworkHelper +18, WebViewInterceptor +28/−1, NetworkPreferences +15, Constants +1, build.gradle.kts +5 → **67 líneas de modificación de ficheros de upstream en este módulo** |
| `docs/`+raíz+`.github/`+`i18n/`+`extension-*` | 60 | Documentación, CI, extensiones embebidas |

**El problema:** las decisiones del fork viven entremezcladas con ficheros de upstream.
Cada rebase (v0.21.4 traerá el refactor del lector #4191–#4193) reconcilia 175 ficheros;
un conflicto en un fichero compartido (NetworkHelper, WebViewInterceptor) rompe el rebase
aunque la DECISIÓN del fork no haya cambiado.

## Decisión

**Módulo propio `fork-core/` (Kotlin JVM puro) + cableado mínimo** — la alternativa B
abajo, ejecutada de forma incremental (T-15.5): toda decisión del fork es una policy pura
en `fork-core`, testeable en JVM sin Android; los ficheros de upstream solo llevan la
línea de cableado. AGENTS.md recogerá la regla: «toda decisión del fork es una policy
pura en fork-core, testeable en JVM, sin Android».

## Alternativas consideradas

1. **Patch directo (seguir como hoy).** Cero coste inmediato; coste recurrente: 175
   ficheros en cada rebase, y los 5 ficheros upstream-modificados de core/common rompen
   por conflictos semánticos (no textuales) que ninguna herramienta detecta. Descartada:
   es el estado que motivó el encargo.
2. **Módulo `fork-core` (JVM puro).** Las decisiones se mudan fichero a fichero; upstream
   solo ve import + cableado. Coste: la migración inicial (hacerla sin romper los PRs
   abiertos, ver mapa de colisiones) y el mantenimiento de un módulo. Elegida: reduce el
   diff contra upstream exactamente donde más duele (decisiones) y deja el rebase anual
   casi mecánico. El piloto la valida (abajo).
3. **Plugin de Gradle / build-logic.** Sirve para convenciones de build (la raíz ya lleva
   las ZIPs-reproducibles de T-15.6 así), no para runtime: las decisiones del fork no son
   configuración de build. Descartada para runtime; complementaria para build.
4. **Fork permanente sin rebase.** Elimina el rebase pero renuncia a v0.21.4 (PR #3786
   WebP, refactor del lector, parches de seguridad) — la decisión documentada del repo
   («no rebasar hasta v0.21.4», no «nunca»). Descartada.

## Mapa de colisiones medido (por qué la Enmienda A manda)

Ficheros de las policies de T-15.5 ↔ PRs de bugfix ABIERTOS (verificado por API el
2026-11-29 — cada policy ya está siendo modificada por un bugfix sin mergear):

| Policy (T-15.5) | La toca el PR | Estado de ese PR |
|---|---|---|
| DomainOverride (+tests) | **#22** | Abierto (auditoría del PR #18) |
| DomainOverrideInterceptor, WebViewFallbackPolicy (+tests), WebViewFetchFallbackInterceptor | **#23** | Abierto (P10 P0/P1) |
| MigrationGuardPolicy | **#23** | Abierto |
| LongStripFitPolicy | **#21** | Abierto (Fallo F) |
| RetryErrorsPolicy | **#25** | Abierto (T-C) |
| LibraryUpdateScope + LibraryUpdateProgressPolicy | **#26** | Abierto (T-D) |

⇒ **Migrar antes de que esos PRs se fusionen duplicaría el conflicto en vez de
reducirlo.** La Enmienda A (bugfix → merge → migración) no es prudencia burocrática: es la
lectura correcta del mapa. Cada migración de T-15.5 se hace SOBRE el post-merge de su
bugfix (rebase de la rama de migración incluido).

## PILOTO — DomainOverride a `fork-core` (esta rama)

**Qué se movió (cero cambio de semántica):** `DomainOverrideRule` (validación D4) y
`DomainOverrideHelper` (reescritura D2–D7) a `fork-core/src/main/kotlin/fork/core/network/`
— Kotlin JVM puro, sin plugin Android, única dependencia okhttp (JVM puro). La única
adaptación exigida por el encargo («si algo no compila fuera de Android, adaptar con
interfaz mínima»): el helper toma la búsqueda de reglas como función
(`(String) -> String?`) en vez del store — el `DomainOverrideStore` (persistencia con
PreferenceStore) queda en core/common y NetworkHelper lo conecta con UNA línea
(`DomainOverrideHelper(domainOverrideStore::targetFor)`).

**Tests:** 9 de los 12 de `DomainOverrideTest` se movieron VERBATIM a fork-core (aserciones
iguales; la única literalidad adaptada: el `map` del puerto en vez del store); los 2 de
store (D1) quedan en core/common. `:fork-core:test` corre en CI (testDebugUnitTest de raíz
lo cubre al ser módulo JVM del proyecto).

**Medición (antes → después, diff contra upstream `e588e0435`, compare API contra la
punta de esta rama):**

| Métrica | Antes (main) | Después (piloto) |
|---|---|---|
| `DomainOverride.kt` bajo `core/common` | 136 líneas | **49** (solo store + cableado) |
| `DomainOverrideTest.kt` bajo `core/common` | 190 líneas | **48** (solo tests de store, D1) |
| `NetworkHelper.kt` (upstream-modificado) | +18 líneas | **+21** (coste del cableado: +3) |
| Decisiones + tests de decisión | bajo `core/common` | **`fork-core/`: 123+152 líneas, zona sin conflicto con upstream** |
| `core/common` total (diff contra upstream) | 2012 líneas / 13 ficheros | **1788 líneas / 13 ficheros** |

⇒ La huella de la característica bajo el árbol de upstream baja de **344 a 118 líneas
(−66 %)**; lo que sale (decisiones + tests) vive en `fork-core`, donde upstream nunca
escribe. El coste medido del cableado: 3 líneas en UN fichero upstream-modificado y una
línea en `settings.gradle.kts`.

**Conflicto conocido y asumido:** esta rama modifica `DomainOverride.kt`, que el PR #22
también modifica. NO es un error del diseño: ES la medida del coste de migrar antes de
timepo que este ADR documenta — esta rama queda abierta hasta que #22 se fusione (orden
Enmienda A), igual que haría T-15.5.

## Plan por fases (ejecución T-15.5, tras Enmienda A)

1. `fork-core` ya existe (este piloto) — sube el módulo a main junto con el PR que el
   usuario apruebe.
2. Migrar UNA POR UNA (un commit cada una), cada una SOBRE el post-merge de su bugfix:
   LongStripFitPolicy (#21) → LibraryUpdateScope + ProgressPolicy (#26) →
   MigrationGuardPolicy (#23) → RetryErrorsPolicy (#25) → DomainOverride completo (#22:
   mover también el store requiere decidir su persistencia — PreferenceStore es
   upstream: adapter igual al del piloto).
3. Las zonas `app/` (reparador de enlaces, visor WebGPU) NO van a fork-core en esta fase:
   son UI/runtime; se aíslan por paquete (`mihon/feature/...`) y con policies puras
   extraíbles, no por módulo.
4. Coste de conflicto esperado por migración = el de esta rama del piloto (1 fichero
   compartido + tests movidos + 2 líneas de cableado).

**Verificación de cero cambio de comportamiento:** (1) tests de cada policy movidos sin
cambiar aserciones (como el piloto); (2) checklist de dispositivo por feature (los
reparador/visor ya los tienen en sus informes); (3) la CI verde de doble workflow; (4) el
diff de cableado revisado por el usuario en cada PR — cada migración es un PR propio.

## Consecuencias

- El rebase anual reconcilia cableados de 1–3 líneas por fichero en vez de 175 ficheros
  mezclados (la meta); `app/` sigue siendo la zona mayor y se gestiona con policies.
- `fork-core` no puede depender de Android ni de módulos no puros — cada candidato exige
  el análisis de puerto que hizo el piloto.
- AGENTS.md §2 recogerá la regla de policies al ejecutarse T-15.5 (no antes: el borrador
  de regla no modifica proceso, como T-15.8).


## Nota de ejecución (2026-12-02, T-15.5 fase 2)

Desbloqueada la Enmienda A (los PRs #20–#26 ya mergeados), se ejecutó la migración de las
policies JVM-puras con tests VERBATIM (solo cambia la línea `package`; cableado = 8 líneas de
import en app/): LongStripFitPolicy → `fork/core/reader/`, LibraryUpdateProgressPolicy →
`fork/core/library/`, RetryErrorsPolicy → `fork/core/library/errors/`.

**Escaladas (mayores de lo previsto — quedan para orden aparte):** LibraryUpdateScope
(importa `TriState`/`applyFilter` de tachiyomi.core/domain), MigrationGuardPolicy (importa
`Chapter`/`Track` del domain) y el `DomainOverrideStore` (`PreferenceStore` de upstream).
Su migración exige un puerto de tipos que viven en módulos no puros: moverlos hoy significa
duplicar esos modelos o inyectar adapters por cada firma pública y reescribir sus tests
(no verbatim). **Alcance propuesto:** para cada una, definir en fork-core una interfaz mínima
con las operaciones que la policy usa (como el piloto hizo con `(String) -> String?`), mover
policy + tests con ese seam y dejar el adapter de UNA línea en el módulo que ya tiene los
tipos — tres PRs pequeñas, una por policy, cada una con su verificación de cero cambio de
comportamiento. Las zonas `app/` del reparador/visor NO van a fork-core en esta fase (punto 3
del plan de arriba, sin cambios).

## Nota de ejecución (2026-12-10, T-15.5 escaladas — LibraryUpdateScope)

Ejecutada la primera de las tres escaladas, con el seam previsto aquí:
LibraryUpdateScope → `fork/core/library/` con `FilterTriState` (espejo del
TriState de upstream y su `applyFilter`, que viven en módulos no puros);
ScopeTransport (T-X7) y ManualStart (T-X8) viajan verbatim. El lado app queda
como PUERTO: `LibraryUpdateFilters` sigue siendo la data class app-side con el
TriState de upstream (la conversión ocurre en las delegaciones), typealiases
para los tipos puros y `entries()` — el aplanado que lee los modelos del
domain. Los 3 call sites (LibraryViewModel, LibraryUpdateWorker,
SettingsLibraryScreen) no cambian ni una línea. Tests: los puros en fork-core
con aserciones verbatim (solo cambia la ortografía del TriState); el puerto
conserva los de entries + 2 del seam. Quedan: MigrationGuardPolicy y
DomainOverrideStore.

## Nota de ejecución (2026-12-10, T-15.5 escaladas — MigrationGuardPolicy)

Ejecutada la segunda de las tres escaladas, con el seam previsto aquí:
MigrationGuardPolicy → `fork/core/migration/`. El puerto son DOS piezas: las
funciones de tracks pasan a ser genéricas en `<T>` (la policy solo mueve
tracks entre outcomes, nunca los lee — el use case sigue llamando con Track)
y `ChapterReadFacts` lleva los tres hechos que P0-5 lee de un Chapter
(read / isRecognizedNumber / chapterNumber); el use case aplana su lista con
UN map. Tests: aserciones verbatim en fork-core; los fixtures Track/Chapter
pasan a ser `FakeTrack` y el ChapterReadFacts con la regla `>= 0` de
upstream. `MigrateMangaUseCase` cambia un map y dos imports; la policy y su
test salen de app. Quedan: DomainOverrideStore (y, ya en órbita del ADR
pero fuera de sus escaladas, la fila del reparador sigue la misma regla de
policy pura — ver `fork/core/repair/` en su propia PR).

## Nota de ejecución (2026-12-10, T-15.5 escaladas — DomainOverrideStore)

Ejecutada la tercera y última de las escaladas: el rule-set del
DomainOverrideStore → `fork/core/network/DomainOverrideRuleStore.kt`. El
puerto son dos funciones (`loadRules`/`saveRules`) — el mismo patrón de
función del piloto (`(String) -> String?`): fork-core decide QUÉ es una
regla y qué hace upsert/delete/lookup (P8-fix2 verbatim), core/common
sigue siendo DÓNDE se guarda (preferencia JSON vía PreferenceStore). El
`DomainOverrideStore` de core/common queda como adaptador de una lectura +
una escritura; su API pública no cambia y su test end-to-end con
InMemoryPreferenceStore queda como está (certifica el adaptador
completo). Los contratos D1/P8-fix2 viven además en fork-core, manejados
por un puerto en memoria. Con esta, las TRES escaladas del plan quedan
ejecutadas en PRs propias (LibraryUpdateScope, MigrationGuardPolicy,
DomainOverrideStore).
