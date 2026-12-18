# AGENTS.md — guía para agentes en este repositorio

_Fork de Mihon («MihonFix», repo kayb28/mihonfix). Última actualización de esta guía: 2026-12-09 (fase 2 de limpieza docs: §§3–4 al estado vigente)._
_La fuente de la verdad para estado y CI es GitHub (convenciones en `docs/REGISTRO.md`)._

<!-- build-state: versionCode=87 versionName=0.21.3 applicationId=app.mihonfix -->

## 1. Qué es este proyecto

- Fork operativo del lector de manga **Mihon** (Android, Kotlin, Gradle, Jetpack Compose),
  mantenido como **MihonFix** (paquete `app.mihonfix`, firma estable `CN=MihonFix`).
- Incluye en el mismo repo dos extensiones propias con build en CI:
  `extension-emperorscan/` y `extension-mhscans/`.
- Estructura principal: `app/` (UI), `core/` (red, common…), `data/`, `domain/`,
  `presentation-*`, `i18n/`, `docs/`.
- Documentación interna (leer antes de tocar nada):
  - `docs/REGISTRO.md` — diario operativo: todo cambio con fecha/hora UTC, motivo,
    build y estado (pendiente confirmar → confirmado → superado).
  - `docs/TRASPASO.md` — detalle técnico extenso.
  - `docs/HISTORIA.md` — narrativa consolidada y mapa de documentos/ramas.
  - `CHANGELOG.md` — changelog formal por build.
  - `README.md` — banner de fork al inicio; el resto es el README de upstream.

## 2. Cómo compilar y probar

- Requisitos: Android SDK + JDK (versión fijada por `actions/setup-java` en
  `.github/workflows/`); build con el wrapper `./gradlew`. CI usa Gradle 9.9.3 y
  Kotlin 2.5.0 (sync del catálogo con upstream, 2026-12-10).
- Comandos relevantes (los que corre CI):
  - `./gradlew :core:common:compileReleaseKotlin` — compila el módulo del fallback WebView.
  - `./gradlew assembleDebug` / `assembleRelease` — APK (CI entrega arm64 como
    `MihonFix-0.21.3-build-<timestamp>-arm64.apk`, donde `<timestamp>` = `<sha>-<yyyymmdd-hhmm UTC>`).
  - `./gradlew :core:common:testDebugUnitTest` — tests JVM de `core:common`.
- CI (GitHub Actions), dos workflows (verificados el 2026-11-26; comportamiento de
  «Build APK» actualizado por T-15.3 el 2026-11-29):
  - **Build APK** (`.github/workflows/build_apk.yml`) — en cada push a cualquier rama
    **que no sea solo-documentación** corre primero el job **«Spotless & Unit Tests»**
    (`spotlessCheck` + `testDebugUnitTest` con reporte de tests; solo un disparo manual
    `workflow_dispatch` con `skip_tests: true` puede saltárselo), y después los jobs de
    build: Build Release APK, builds de las dos extensiones, Detect extension changes.
    Reglas de disparo (T-15.3, 2026-11-29): un push que solo toque `**.md` o `docs/**`
    **no dispara el workflow** (ni APKs — ~342 MB de artefactos que nadie instala — ni
    «Spotless & Unit Tests»; misma política que «Build & Test» aplica a los PRs, y el
    escape es `workflow_dispatch`, que siempre construye). El job **Build Unminified APK
    (No R8)** solo corre en `main` o con el input `upload_unminified` de un
    `workflow_dispatch` (su artefacto `NO-INSTALAR-` es ayuda de depuración con la mitad
    del coste de almacenamiento; en ramas casi nadie lo descarga).
  - **Ajuste D (CHAT_EQUIPO.md / PROMPT 14-A, 2026-11-29): los jobs de build de la app
    dependen de «Spotless & Unit Tests»** — `Build Release APK` y `Build Unminified APK`
    solo corren con checks verdes (o «skipped» por un dispatch manual con `skip_tests`).
    Una run con tests rojos no compila APKs ni publica `INSTALAR-<sha>`: antes había
    artefactos instalables de commits rojos. Los jobs de extensiones quedan como estaban
    (restricción del encargo T-15.3: «no tocar los jobs de extensiones ni su detección»).
  - **Build & Test** (`.github/workflows/build.yml`) — en PRs y en cada push a `main`:
    Dependency Review (solo en PRs; requiere Dependency graph activado en settings del
    repo), `spotlessCheck`, `testDebugUnitTest` y **`verifySqlDelightMigration`** (este
    workflow es el único que verifica las migraciones de SQLDelight).
  - **Ojo al leer un rojo (2026-12-18)**: el paso de tests de ambos workflows corre
    `./gradlew testDebugUnitTest`, que compila la app antes de correr ningún test:
    un rojo en el paso «Run unit tests» (Build & Test, job «Build & Test App») o
    «Unit tests» (Build APK, job «Spotless & Unit Tests») puede ser de COMPILACIÓN,
    con cero tests fallidos. Antes de concluir, buscar en el registro las líneas
    `e: archivo:línea` del compilador. (Caso real: la actualización de la rama de
    la PR #196 cayó así el 2026-12-18 — `:app:compileDebugKotlin`, declaraciones
    en conflicto en una pantalla fusionada; el primer diagnóstico por el nombre
    del paso dijo «tests» y era compilación.)
- **Builds deterministas (T-15.6, 2026-11-29):** el job «Build Release APK» exporta
  `SOURCE_DATE_EPOCH` = timestamp del COMMIT (`git log -1 --pretty=%ct`) y el nombre del
  APK instalable se deriva de él — `MihonFix-0.21.3-build-<sha>-<yyyymmdd-hhmm>-arm64.apk`
  con `<yyyymmdd-hhmm>` = fecha UTC del commit: mismo commit → mismo nombre, dos
  compilaciones no pueden llamarse distinto. El job «APK Determinism Check» compila el
  mismo commit DOS veces (la 2.ª con `:app:clean --rerun-tasks --no-build-cache`) y
  compara el sha256 del APK arm64 — corre en `main`, en ramas `infra/*` y bajo
  `workflow_dispatch` (input `check_determinism`); falla si difieren y escribe ambos
  hashes y el veredicto en el job summary. Fuera del control del fork (documentado, no
  prometido): el empaquetado interno del APK lo hace AGP/zipflinger y la firma v2/v3
  puede llevar metadatos del firmante — el job MIDE la realidad por commit. Los ZIP de
  tareas Gradle nacen reproducibles (`preserveFileTimestamps=false` +
  `reproducibleFileOrder=true` en `build.gradle.kts` raíz — defensivo: hoy no hay tareas
  Zip propias; los artefactos de CI los comprime `upload-artifact`).
- ⚠️ El sandbox del agente NO tiene Android SDK ni Gradle: `./gradlew` no funciona aquí.
  Los harnesses JVM de encargos anteriores (protocolo de sesión, matchers de migración)
  vivían FUERA del repo, en el workspace del agente (`/home/z/my-project/scripts/…`):
  ese workspace es EFÍMERO — se recicla entre sesiones (documentado en la fase 5 de
  `docs/HISTORIA.md`) y sus scripts NO están garantizados en una sesión nueva; cada
  harness se re-crea por sesión y su alcance exacto queda escrito en la entrada de
  REGISTRO o el informe que lo citó. La versión de kotlinc es la de ESA sesión y no es
  reproducible a posteriori: conviven citadas 2.0.21 (INFORME_VISOR_T1-T7) y 2.4.21
  (REGISTRO, harnesses de fetchsession/migración) — sesiones distintas; NO hay una
  única versión «real» del harness (correctivo I2, 2026-11-30: la cita única
  «kotlinc 2.4.21» que había aquí era una generalización indebida de un dato de
  sesión). IMPORTANTE: un harness compila SOLO los archivos que declara la entrada
  que lo citó — nunca `WebViewFetchFallbackInterceptor.kt` ni el resto del repo —;
  un commit no queda probado solo porque el harness pase; CI decide. El harness
  histórico queda SUPERADO por `./gradlew :core:common:testDebugUnitTest` (mismos
  tests, en CI — enmienda E1 del usuario, 2026-12-01: sus fuentes viven en el repo,
  `core/common/src/main/…/FetchSession.kt` +
  `core/common/src/test/…/FetchSessionProtocolTest.kt`; solo se perdió el script
  wrapper del sandbox, reconstruible pero redundante).

- **Regla de policies (T-15.5, ADR-001, ejecutada el 2026-12-02):** toda DECISIÓN del
  fork es una policy pura en `fork-core/` (Kotlin JVM, sin Android), testeable en JVM;
  los ficheros de upstream solo llevan la línea de cableado. Migradas: LongStripFitPolicy
  (`fork/core/reader/`), LibraryUpdateProgressPolicy (`fork/core/library/`),
  LibraryUpdateScope (con seam `FilterTriState`, `fork/core/library/` — 2026-12-10),
  RetryErrorsPolicy (`fork/core/library/errors/`), MigrationGuardPolicy (seam genérico de tracks +
  `ChapterReadFacts`, `fork/core/migration/` — 2026-12-10), DomainOverrideStore (rule-set con puerto load/save,
  `fork/core/network/DomainOverrideRuleStore` — 2026-12-10) + el piloto DomainOverride
  (helper+rule, `fork/core/network/`) — y, nacida ya bajo la regla, RepairFailureReasonPolicy
  (fila del reparador, `fork/core/repair/` — 2026-12-10). Las tres escaladas por su puerto (types del domain /
  PreferenceStore de upstream) ya están migradas — alcance
  propuesto en `docs/ADR-001-aislamiento-fork-core.md`.

## 3. Ramas

### Convención de higiene de ramas (T-15.4, 2026-11-29; herramienta `scripts/archive_branch.py`)

- Al mergear un PR, su rama se **borra** (el historial del código queda en `main` y en el PR). La excepción son las **líneas históricas** (`feature/webgpu-clean`, predecesoras documentadas como «archivo histórico» y las squash-mergeadas, cuyo contenido está en `main` pero el ancestro no lo detecta): se **archivan** bajo `archive/<nombre>` (push del ref como `archive/<nombre>` + borrado del original).
- Las ramas `evidence/*` (rojos intencionales) se borran **solo cuando su resultado está documentado en `docs/REGISTRO.md` y su encargo está cerrado**. PROTEGIDAS mientras su encargo siga abierto: `evidence/t-c-red` y `evidence/t-d-red` (Ajuste C de `docs/CHAT_EQUIPO.md`: son la prueba roja de T-C/T-D, PRs #25/#26).
- `main` y toda rama **no mergeada** (PRs abiertos, trabajo en curso de otros encargos) no se tocan nunca. `kayb28-patch-1` (datos forenses subidos a mano por el usuario) requiere decisión explícita del usuario.
- Herramienta: `python3 scripts/archive_branch.py` (por defecto `--dry-run`; `--apply` exige `--push-url` y solo actúa sobre ramas mergeadas — las `evidence/*` solo con `--include-evidence`). El inventario vigente y su aprobación viven en `docs/REGISTRO.md`: **el usuario aprueba antes de aplicar**.

(Estado verificado contra GitHub y el clon el 2026-12-09, tras el merge de la PR #80.)

(Estado verificado el 2026-12-09 UTC contra el clon de `origin` y la API de GitHub
autenticada (`/pulls?state=open`, `/issues?state=open`): nºs de PR y rama base
reales; pertenencia de cada rama a `main` con `git merge-base --is-ancestor`.)
- `main` — rama de distribución. Punta: `985c25fc` («Merge PR #120: P6-bis — cable del filtro de relevancia a la búsqueda global y de migración, re-aplicación -r2 de la #115», 11/12; antes `276d67e46`, merge PR #117, bump 71 → 72; antes `809104674`, merge PR #116, sync de versiones con upstream; antes `b8e53f3f6`, merge PR #109 P4). Integra los PRs **#15–#19** mergeados el 27/11 (`#15` T-E →
  `5145d3cb0`, `#16` T-REB → `f6638e8be`, `#17` T-B → `efa411fa6`, `#18` T-P8 →
  `2f4e0b8dc`, `#19` T-D1 → `8d7f056d3`), el tren de la orden 2026-12-02 (#20–#26 +
  #41–#43, bump 40 → 41 en `beafcf272`) y los merges #44–#79 hasta fork.69 (09/12),
  más la limpieza docs fase 1 (PR #80, solo docs, sin bump), la limpieza docs fases 2–3 y los cierres de filas (PR #81/#82, #87–#92), el tren 2026-12-10: PR #95 (auto-update) + PR #96 (dual unificado) + PR #97 (bump 69 → 70, release fork.70) y los merges 10–11/12: PR #109 (P4), PR #114 (bump 70 → 71, fork.71), PR #116 (sync de versiones con upstream: Kotlin 2.5.0 + catálogo) y PR #117 (bump 71 → 72, release fork.72).
  Las builds de `main` se instalan encima (firma estable, versionCode 87 — bump del 2026-12-16 tras las PR #181 (afinado de migrar uno: la descripción lidera y se fusiona con el título, piso de anclas con nombres, «Va N caps atrás» por último capítulo, migrar uno respetando el interruptor del filtro, «Ver opciones» fuera de las filas resueltas) y #182 (probador de estatus de fuentes con «Aplicar resultados» en los dos sentidos, respaldo WebView ampliado — 401, desafío servido con 200, detección por firma y por silueta — y segunda pasada tranquila con intento extra para los fallos de Cloudflare); antes 86, bump del 2026-12-15 tras las PR #169 (tres criterios en migrar varios: fuera las puertas de metadatos, regla única de 6 capítulos), #174 (rescate con el título crudo si una fuente devuelve cero), #175 (migrar uno con comparativa doble y diferencia al presentar), #176 (reparador sin revisión por autor/géneros y con preferencia de 6 capítulos) y #177 («Ver opciones» en filas resueltas); antes 85, PR #162 (consulta saliente sin puntuación), #163 (una consulta fallida no descarta la fuente), #164 (timeout de fichas de descripción a 20 s) y #165 («Error» solo si fallan todas las fuentes); antes 84, PR #156/#157/#158/#159; antes 83, PR #151/#153; antes 82, PR #145 contador de fuentes instaladas; antes 81, PR #142 correcciones de la prueba en dispositivo; antes 80, PR #139 detector de géneros de la biblioteca; antes 77, PR #131 trazabilidad de migración; antes 76, PR #128 pipeline de migración masiva (filtrar antes de calificar + preferencia de capítulos entre elegibles, merge `a5341c7cb`); antes 75, tren P6 «quórum+anclas+captcha» (PR #126).
  CI verde en la punta `276d67e46` (10–11/12): runs `48676254923`
  (Build & Test) / `48676255003` (Build APK) — ambas success; Publish publicó `v0.21.3-fork.72`.
- **Ramas MERGEADAS en `main` (verificado por `git merge-base --is-ancestor`, clon
  2026-12-09)**: `feat/p8-domain-override` (PR #18, `2f4e0b8d`), `fix/fallo-e-textura`
  (PR #15, `5145d3cb`), `feat/p5-reintentar-titulos-error` (PR #17, `efa411fa`),
  `docs/consolidacion-2026-11-27` (PR #19, `8d7f056d`). Quedan como archivo histórico.
  (Las #20–#26 y #41–#43 también están mergeadas desde el tren del 2026-12-02;
  la lista completa de merges vive en la historia de `main`.)
- **PRs abiertos (verificado por API 2026-12-11): 2** — #115 (P6-bis «búsqueda»: cable del
  filtro de relevancia a la búsqueda global y a la de migración, rama
  `fix/p6-filter-global-migration`, **SIN MERGE hasta orden explícita del usuario**
  — orden del 2026-12-11: va después, con su propia release) y #100
  (feat(library): warn when filter + smart restrictions empty the auto-update, rama
  `feature/auto-update-empty-pass-warning`).
  Issues abiertos: **0**.
- **Ramas de evidencia `evidence/*`** (`evidence/f-red`, `evidence/p8-red`,
  `evidence/t-c-red`, `evidence/t-d-red`): commits rojos intencionales; **nunca
  mergeados**.
- `feature/webgpu-clean` — línea del ciclo anterior; punta `736fa6baa` (= `v0.21.3-fork.1`),
  consolidada en `main`. Archivo histórico; no tocar.
- `feat/t6-page-state-machine-wiring` — MERGEADA en `main` (PR #13, `7d10926`).
  Su predecesora `feat/reader-page-state-wiring` queda como archivo histórico.
- `fix/migration-guard-fixes` — MERGEADA (`152027f`).
- `docs/coherencia-post-auditoria-reparador` — PR #8, MERGEADA (`b5a1323`).
- `fix/reparador-enlaces-tests` — PR #9, MERGEADA (`00f465d`).
- `fix/viewer-refactor-t1-t7` — T1–T7, squash `c8d2f52` en `main`.
- `ci/branch-checks` — job «Spotless & Unit Tests» por push (C6/C7), mergeada `ca86c55`.

## 4. Qué está verificado y qué no (corte: 2026-12-11)

Verificado:
- **Build vigente `v0.21.3-fork.72`** (main, 10–11/12): versionCode 71 → 72 (bump del
  merge PR #117, `276d67e46`, sobre el sync de toolchain PR #116 — Kotlin 2.5.0 + catálogo), firma ESTABLE, APK
  `MihonFix-0.21.3-build-276d67e-20261210-2350-arm64.apk`, sha256
  `68bdf719…f17795` (`68bdf719c1a2d877d3e8db2d036cefadaecbc68537d89f586ce636a105f17795`),
  35.404.684 bytes, runs `48676254923` (Build & Test) / `48676255003` (Build APK) —
  doble verde en main. Es la build vigente para instalar. Cadena A→B: fork.41
  (`1888789b4`, 30/11) → fork.69 (`5df3d32b3`, 09/12) → fork.70 (`6cfee2657`, 10/12) →
  fork.71 (`2d1031062`, 10/12) → fork.72 (`276d67e46`, 10/12).
- **Fallo E cerrado en código** por T-E: teselado GPU del visor WebGPU, merge
  `5145d3cb0` (PR #15, 27/11, en `main` — verificado por `git merge-base --is-ancestor`).
- Punta de `main` = `276d67e46` (10/12, merge PR #117: bump 71 → 72; antes `809104674`,
  merge PR #116: sync de toolchain), integra PRs #15–#19 (27/11),
  el tren 2026-12-02 (#20–#26 + #41–#43) y los merges
  #44–#117 hasta fork.72 (verificado en clon 11/12).
- PR #1 **mergeeado en `main`** el 2026-11-17 18:16 UTC, incluido el fix de compilación
  `UNSAFE_CALL` (`2222d6ca057494b49f183f3d9ddabe283b84737d`, «cuerpo nulo de la sesión
  del fallback WebView tratado como fallo controlado»). Rutas en `main`:
  `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/interceptor/WebViewFetchFallbackInterceptor.kt`,
  `…/FetchSession.kt` y `core/common/src/test/…/FetchSessionProtocolTest.kt` (17 tests,
  corren en CI vía `testDebugUnitTest`).
- Release `v0.21.3-fork.1` publicada (2026-11-19 03:13 UTC) con APK arm64 firmado con
  el cert estable; CI verde en `18dc37a` (runs 44449995174 / 44449995252).

Pendiente de dispositivo (bloquea el cierre):
- **Checklist de dispositivo sobre la build vigente `v0.21.3-fork.69`** (ronda «GLES»
  punto 3, V9/V15/V16 y checklist unificado §2 en `docs/VALIDACION_DISPOSITIVO.md`):
  gigantes VISIBLES siempre + región de lectura NÍTIDA en reposo y en scroll, sin
  mover la pantalla. Sin validación del usuario, no hay cierre.
- Las rutas reales de WebView (mundo de página, POST binario, puente legacy) siguen
  **sin validar en dispositivo**: verificadas solo por inspección, harness JS local y
  tests JVM del protocolo de sesión. «Confirmado» solo cuando el usuario lo valide en
  su teléfono.
- Cableado del lector T6a + fixes R1–R4 (`feat/t6-page-state-machine-wiring`): CI verde
  y 205 tests, pero **pendiente de validación en dispositivo** (checklist Ronda 2).

Pendiente de orden de merge / abierto:
- **Fallo D** (WebP truncado en visor STOCK/HQ): fix ruta (a) **MERGEADO** (PR #52 →
  fork.46, `ae5451d03`); sigue **ABIERTO** en `docs/PROBLEMAS.md` hasta uso diario
  del usuario; ruta (b) aplazada al rebase v0.21.4.
- PRs #20–#26: **MERGEADOS el 2026-12-02** (tren de la orden, bump 40 → 41 en
  `beafcf272`). PR abierta: **solo la #44** (compactación docs, SIN MERGE hasta
  orden explícita del usuario); issues abiertos: **0** (verificado por API 09/12).

No verificado o pendiente:
- ⚠️ Los harnesses JVM locales (fuera del repo, efímeros — véase §2) compilan SOLO los
  archivos que declara la entrada que los citó, nunca `WebViewFetchFallbackInterceptor.kt`
  ni el resto del repo — un commit no queda probado solo porque el harness pase; CI decide.
- Correctivo de auditoría P0/P1 (`fix/p10-auditoria-p0p1`, PROMPT 10): CI verde en el PR;
  P0 migración (replace=true) y fallback WebView (T-10.7/8/9) **pendientes de validación
  en dispositivo**; T-10.15 (P1-10) PARCIAL sin parche — ver `docs/INFORME_VERIFICACION_P0P1.md`.

## 5. Reglas obligatorias

1. **Un cambio por commit**: cada commit aborda exactamente un cambio (un fix, un doc,
   un test). No mezclar.
2. **Nada directo a `main`**: todo cambio entra por PR con CI. Sin push a `main`.
3. **Actualizar `docs/REGISTRO.md` antes de terminar cualquier tarea**: añadir entrada
   con fecha/hora UTC, motivo, qué se hizo, commit/build que lo produjo y estado, según
   las convenciones que el propio REGISTRO.md define en su cabecera.
   La entrada de `docs/REGISTRO.md` puede ir en un commit propio dentro de la misma rama:
   así el commit de código y el de registro siguen siendo un cambio cada uno.
4. **Qué build instalar** (regla del usuario, 2026-11-26): el entregable de TODO encargo
   termina con un bloque 📲 «BUILD PARA INSTALAR» — o su versión «Ninguna — encargo sin
   build nueva». Si el informe no marca build, no se instala nada. La build instalable es
   el APK arm64 del artefacto `INSTALAR-<sha>` del job «Build Release APK» (desde
   `ci/nomenclatura-builds` se llama `MihonFix-0.21.3-build-<sha>-<yyyymmdd-hhmm UTC>-arm64.apk`).
   Todo artefacto con prefijo `NO-INSTALAR-` (No-R8 `-nor8`, tests `-test`) es aid de
   depuración: no se instala. Los nombres históricos citados en docs antiguos siguen
   siendo válidos como historia.
5. **«Lo abierto vive en el repo»** (T-16.1, PROMPT 16 — regla del usuario, 2026-11-29):
   todo encargo o sesión de trabajo empieza leyendo `docs/PROBLEMAS.md` (entero); toda
   entrega incluye la sección «Abiertos conocidos» citando filas de `docs/PROBLEMAS.md`
   POR SU NOMBRE (el de la columna «Problema», tal cual); todo problema nuevo —descubierto
   o dejado abierto por el encargo— se registra como fila nueva en `docs/PROBLEMAS.md`
   ANTES de terminar el encargo, con estado + cómo se cierra + qué lo cierra.
   `docs/REGISTRO.md` certifica el commit que lo hizo (regla 3). Nadie —usuario,
   coordinación ni agente— tiene que acordarse de memoria de lo que queda abierto.

6. **Toda sesión de trabajo empieza leyendo `docs/CHAT_EQUIPO.md`** (chat compartido de
   coordinación del equipo GLM/OFFLINE/MIMO/USUARIO; PROMPT 14-A §1): el chat coordina,
   `docs/REGISTRO.md` certifica. Escribir solo al final, con firma
   `[autor | fecha UTC | tarea]` y máximo 5 líneas.

   Desde T-15.7 (2026-11-29) cada push a `main` publica además una **GitHub Release**
   permanente con el APK arm64 firmado y el `BUILD-INFO.txt` (job «Publish GitHub
   Release»), etiquetada `v0.21.3-fork.<versionCode>` — el archivo que no caduca (los
   artefactos de Actions expiran a 30 días). La release NO sustituye al bloque 📲: el
   bloque sigue mandando qué instalar; la release es el archivo permanente con el sha256
   verificado por la CI. El canal de pruebas es la rama `release/test` (tag `-test`,
   prerelease).

7. **Árbol limpio antes de cada commit (correctivo I8, 2026-11-30):** antes de commitear,
   `git status` limpio (nada ajeno al cambio en curso) y `git diff --name-only` (staged
   y unstaged) contra los archivos que declara el mensaje del commit — un commit no
   arrastra cambios de otro encargo (histórico de arrastres: el informe T-REB colado en
   `fix/fallo-e-textura` y retirado en `3dda04b10`; el wiring T-E colado en
   `feat/p8-domain-override` y retirado en `0553e9a4e`; un `*/` de KDoc duplicado que
   corrigieron `7aa0a8200` y `4163e7da8`, uno por PR). Lo ajeno se separa en commit
   propio o en stash antes de commitear. Un check de CI que compare el diff del commit
   contra lo declarado en su mensaje queda descartado por coste/beneficio: exigiría
   parsear mensajes de commit y tocar `.github/workflows/*` (superficie sensible).

8. **Formato de las entradas futuras del CHANGELOG (correctivo I14, 2026-11-30):** toda
   entrada nueva del fork lleva encabezado de nivel 2 con el patrón
   `## [Mihon Fix — <tarea>: <resumen corto>] - <YYYY-MM-DD>` y se añade al INICIO de la
   zona del fork (tras la cabecera `# Changelog` y sus bullets), nunca al final tras
   los enlaces de upstream ni con niveles dispares (`#`/`###`). Las entradas pasadas no
   se reescriben (append-only): el desorden histórico (encabezados «build X» /
   «CONSOLIDACIÓN PROMPT 16-C» / una entrada P7 duplicada en niveles dispares, la zona
   del rename al final del archivo) queda como historia fechada.

9. **Estrategia de integración (decisión del usuario, 2026-12-01, orden §6.3 del PROMPT
   CORRECTIVO):** todo lo que se integra a `main` lo hace por **commit de merge** —
   merge-commit como estrategia ÚNICA por defecto; sin squash ni cherry-pick salvo orden
   explícita del usuario. `docs/POLITICA_MERGES.md` queda como PROPUESTA no adoptada.

## 6. Operativa del entorno del agente

- `gh` no está instalado: push con token y PR/checks vía API REST. El workspace del
  agente es EFÍMERO (se recicla entre sesiones): los scripts de referencia que vivían
  en él (`create_pr.py`, `verify_pr.py`, `ci_diag.py`) NO están garantizados en una
  sesión nueva. Desde el correctivo I15 (2026-11-30) el repo trae
  `scripts/check_ci_estado.py`: PRs, checks y runs de CI verificados contra la API
  autenticada leyendo el token de la variable de entorno `GITHUB_TOKEN` (o `GH_TOKEN`)
  — nunca del repo, nunca en disco. Nació del hueco del encargo de coherencia
  documental (REGISTRO, 2026-11-29: «No verificado… API de GitHub rate-limited sin
  autenticación»).
- El token va en la variable `GIT_TOKEN` del proceso: nunca en disco, ni en
  `.git/config`, ni en logs; el usuario lo rota tras cada uso.
- Los logs de CI se descargan en dos pasos: la API responde 302 hacia el blob firmado;
  el `Authorization` NO debe reenviarse a ese host.
- El workspace del agente vive FUERA del repo (`/home/z/my-project/`): `scripts/`
  (harness y automatización), `download/` (entregables), `upload/` (entradas del
  usuario). Nada de eso se commitea al repo.
- **Atribución de commits (correctivo I7, 2026-11-30):** buena parte de la historia la
  escribieron sesiones de agente (GLM). La tabla «Identidades en el histórico» de
  `docs/HISTORIA.md` — con la anotación C3 del 24/11 — es la referencia de atribución:
  los commits firmados `kayb28` pueden ser sesiones de agente, no trabajo manual del
  usuario. La historia git NO se reescribe para corregir atribución; se anota ahí.

## 7. Regla crítica: la app debe poder actualizarse sin desinstalar

Desde `ef0ece3` (06/11/2026) cada build se instala encima de la anterior en el teléfono del usuario **sin desinstalar**. Ningún cambio aquí puede romper eso. Depende de tres invariantes:

### 1. Firma estable (no tocar)

- Los APKs `release` se firman con el keystore que la CI toma de los secretos de GitHub `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD`: el paso «Setup Signing Keystore» de `.github/workflows/build_apk.yml` los convierte en `MIHON_GITHUB_RELEASE`, `storeFile`, `storePassword`, `keyAlias` y `keyPassword`, que consume `app/build.gradle.kts`.
- **Prohibido**: quitar o alterar ese paso de CI, el bloque `signingConfigs` / `buildTypes.release.signingConfig` de `app/build.gradle.kts`, o cambiar de keystore. Un keystore distinto hace que Android obligue a desinstalar la app para instalar la nueva (con pérdida de biblioteca, progreso y ajustes).
- Si un log de CI dice «No custom keystore found in secrets. Falling back to debug signing.», **esa build NO se entrega al usuario**: cada runner firmaría con su keystore debug aleatorio y efímero. Restaurar los secretos y recompilar.

### 2. applicationId fijo (`app.mihonfix`)

- El id de la app en release es `app.mihonfix` (`app/build.gradle.kts`). No renombrarlo ni alterarlo: la biblioteca, el progreso de lectura y los ajustes del usuario viven bajo ese id, y un cambio de id es una app «nueva» que exige desinstalar la vieja.
- Los sufijos por buildType (`.dev`, `.foss`, `.debug`, `.benchmark`) existen para builds paralelas de desarrollo; no cambiarlos.

### 3. versionCode nunca baja

- `versionCode` (hoy **87**, bump del 2026-12-16 tras las PR #181 (afinado de migrar uno) y #182 (probador de fuentes, respaldo WebView ampliado y segunda pasada tranquila); antes 86, bump del 2026-12-15 tras las PR #169 (tres criterios en migrar varios), #174 (rescate con el título crudo), #175 (migrar uno con comparativa doble), #176 (reparador sin autor/géneros, preferencia de 6) y #177 («Ver opciones» en filas resueltas); antes 85, PR #162 (consulta saliente sin puntuación), #163 (una consulta fallida no descarta la fuente), #164 (timeout de fichas de descripción a 20 s) y #165 («Error» solo si fallan todas las fuentes); antes 84, PR #156 (hoja de opciones persistente), #157 (menú fusionado en «elige el destino»), #158 (pasada solo por descripción) y #159 (búsqueda automática en paralelo); antes 83, PR #151/#153; antes 82, PR #145 (contador de fuentes instaladas: instaladas/activas por idioma); antes 81, PR #142 (correcciones de la prueba en dispositivo); antes 80, PR #139 (pantalla de duplicados en la biblioteca); antes 78, PR #133 (trazabilidad de migración); antes 76, PR #128 (pipeline de migración masiva: filtro P6+rescate antes de calificar + preferencia de capítulos entre elegibles), `app/build.gradle.kts:40`) debe ser siempre **≥** al de cualquier build que el usuario tenga instalada. Al subir `versionName`, no reducir `versionCode`.

### Verificación antes de entregar una build (automática en CI desde T-15.1, 2026-11-29)

- El job **«Verify Build Output»** de `.github/workflows/build_apk.yml` (corre tras «Build Release APK», en `main` y en toda rama) verifica cada build en la propia CI: certificado ESTABLE (`scripts/verify_apk_signature.py`), `applicationId` exacto, `versionCode` ≥ y `versionName` = frente a `app/build.gradle.kts`, sha256/tamaño del APK arm64, y que el log del run NO contenga «No custom keystore found in secrets. Falling back to debug signing.» (la comprobación dura del secreto `KEYSTORE_BASE64` es la puerta; el grep del log es el respaldo). Un job rojo = build **no entregable**.
- El job publica el artefacto `BUILD-INFO-<sha>` (fichero `BUILD-INFO.txt`, 30 días) y vuelca en el job summary `package`, `versionName`, `sha256`, `size`, `certSha256` y `versionCode`: **el bloque 📲 «BUILD PARA INSTALAR» se copia del job summary**, sin descargar artefactos ni correr nada a mano.
- En local, el mismo verificador: `python3 scripts/verify_build_output.py <apk>` (stdlib puro; necesita un `aapt2` del SDK del runner o del caché de Gradle — el script lo busca y falla con mensaje claro si no lo encuentra; con `--aapt2 <ruta>` se puede señalar uno manual).
- Todo cambio que toque firma, identidad de la app o CI de build se anota en `docs/REGISTRO.md` y se comunica al usuario.

### Si se reporta que una build «no se instala encima»

Descartar la firma con evidencia antes de asumirla. Forense del 16/11: **todas** las builds de la CI del fork desde `ef0ece3` (ramas `main`, `feature/webgpu-clean`, PRs incluidos) comparten el certificado estable — un rechazo con builds recientes casi nunca es de firma. Checklist en orden:

1. **Firma**: descargar el artefacto de CI del run en cuestión y correr `python3 scripts/verify_apk_signature.py <apk>` → debe dar ESTABLE. Comparar también con la build que el usuario tiene instalada si se puede.
2. **versionCode**: el del APK nuevo debe ser ≥ al instalado (`versionCode` en `app/build.gradle.kts`).
3. **applicationId**: debe ser `app.mihonfix` sin sufijo (los APKs con sufijo `.dev`/`.foss`/`.debug`/`.benchmark` son apps distintas para Android y exigen desinstalar).
4. Si firma/id/versionCode coinciden, la causa está en el **archivo o en el teléfono**: (a) archivo equivocado — instalar el `.zip` del artefacto en vez del APK de dentro, ABI incorrecta (el POCO F6 es arm64-v8a) o descarga truncada (verificar el sha256 del APK entregado); (b) **Play Protect** bloqueando → «Más detalles → Instalar de todos modos»; (c) instalador MIUI/HyperOS → activar «Instalación vía USB» / desactivar «Optimización MIUI» en Opciones de desarrollador, o instalar aceptando el aviso de seguridad.
5. Si al final hay que desinstalar una vez: antes, copia de seguridad de Mihon (Ajustes → Copias de seguridad → Crear y exportar) para restaurar biblioteca, historial y ajustes tras reinstalar. El almacén de errores del reparador NO va en la copia: se reconstruye solo.

## 8. Estado vivo de la documentación (marcador `build-state`, T-15.2)

Los documentos que hablan del estado *vigente* — `AGENTS.md`, `docs/HISTORIA.md`, `docs/ESTADO.md`, `README.md` — llevan este marcador HTML (en `docs/ESTADO.md`, al final del fichero: su cabecera se reestructuró en el PR #27, mergeado el 29/11, y el bloque «Estado vigente» se actualizó en la limpieza docs fase 2 el 09/12):

```
<!-- build-state: versionCode=87 versionName=0.21.3 applicationId=app.mihonfix -->
```

- `scripts/check_docs_consistency.py` (stdlib puro) compara el marcador y las afirmaciones de `versionCode` **actual** de esos documentos contra `app/build.gradle.kts` (`--check` en CI, `--warn` por defecto en local; < 5 s, sin red ni Android SDK). También verifica con `git cat-file -e` los shas citados en líneas que hablen de `main`/`punta`/`tip`: en un clon completo (el del agente) un sha inexistente es error; en repos superficiales (la CI hace checkout depth=1) es AVISO, no fallo.
- La CI lo corre en ambos workflows: job «Spotless & Unit Tests» de `build_apk.yml` (hereda su condición: en `workflow_dispatch` con `skip_tests` se omite) y job «Build & Test App» de `build.yml`.
- Los documentos históricos (`docs/REGISTRO.md`, `CHANGELOG.md`, `docs/TRASPASO.md`, `docs/INFORME_*.md`) quedan fuera de la regla: sus entradas son fechadas y correctas por definición.
- Al cambiar `versionCode`/`versionName`/`applicationId` en el Gradle, actualizar el marcador de los documentos vivos **en el mismo commit**: la CI falla si se olvida. Un documento nuevo de estado vigente debe llevar el marcador (el script lo detecta en cualquier `.md` de la raíz o `docs/`).
