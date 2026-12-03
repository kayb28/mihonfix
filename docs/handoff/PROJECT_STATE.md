# PROJECT_STATE — Estado técnico del proyecto (paquete de continuidad, v2 auditada)
> Corte de la auditoría: **2026-12-03 20:41 UTC**, sobre el working copy real (main @ `9d6d82f03`, limpio).
> Etiquetas: [V] verificado en fuente accesible · [I] inferido · [N] no recuperable. La memoria de sesión
> NO es fuente: re-validar con el working copy al abrir la próxima sesión (ver NEXT_SESSION.md).
> Esta v2 corrige el paquete v1 de MiMo; cada corrección, con su evidencia, está en `AUDITORIA_INFORME.md`.

## Repositorio e identidad
- Repo: `kayb28/mihonfix` · rama principal `main` [V: `git remote -v`; push/fetch a github.com/kayb28/mihonfix].
- Base: mihonapp/mihon v0.21.3 + adiciones del fork (licencia Apache-2.0, decisión del usuario 2026-12-01) [V: fila de PROBLEMAS + CHANGELOG].
- App: `app.mihonfix` · versionName 0.21.3 · cert estable
  `DE7889F34D731EF961794F0837B78B86D025387F20E036F357C94742D1296AD0` (instala encima) [V: BUILD-INFO de releases + AGENTS.md §7].
- Historia importada: commit raíz `b69510e97` «Initial commit» 2015-09-24 (era Tachiyomi); 8936 commits en HEAD, ~8738 anteriores a 2026-11-29 [V: `git log --reverse` / `git rev-list --count`]. La cifra «8841» del paquete v1 estaba mal fraseada: ≈ tamaño del repo en la ventana fork.43 (8840@fork.43 · 8852@fork.44) [V: medido].

## Working copy (estado al corte)
- Rama `main` @ `9d6d82f03` («docs: entrega del merge PR #58 — …»), sin cambios locales; `docs/handoff/` no existía (lo crea esta auditoría, SIN commit) [V: `git status`].
- 25 ramas locales; remoto único `origin` (sin espejo); sin bundles en el árbol [V: `git branch`/`find`].
- Tags: locales hasta `v0.21.3-fork.46`; remotos hasta `v0.21.3-fork.48` + `pre-fix-build-green-20261031` (pre-fork, distinto del pre-corrective) + `archive/*` (ramas pre-fork archivadas como tags) [V: `git tag -l` + `ls-remote --tags`].

## Último commit / build vigente
- Release **v0.21.3-fork.48** (Latest, 2026-12-03 19:53 UTC), commit `13ad254e7` (bump), merge `788515ec6`,
  APK `MihonFix-0.21.3-build-13ad254-20261203-1940-arm64.apk`,
  sha256 `f11de365277c62159189b13c7ca0b039d5d56dce739a114aabbf457ddd8d665c`, 35.292.626 B (~33,7 MiB) [V: releases/tag/v0.21.3-fork.48 + verificación independiente del APK descargado = BUILD-INFO, `verify_release_apk.py` 9/9].
- HEAD de main = `9d6d82f03` (docs post-release del merge #58, push verde) [V: `git log`].

## Releases fork.40 → fork.48 (todas con cert estable, instalables encima) [V: tags resueltos + `merged_at` de cada PR]
| Release | commit | fecha (UTC) | PRs mergeadas / contenido |
|---|---|---|---|
| fork.40 | 72e5d30 | 11-30 00:28 | CONSOLIDACIÓN PROMPT 16-C: 13 merges (era T-15.x/T-16.x) [V: CHANGELOG] |
| fork.41 | 1888789 | 11-30 20:16 | #21 — Fallo F v1: LongStripFitPolicy (fit-ancho+ventana) [V]; sin entrada propia en CHANGELOG (citada en la de fork.42) |
| fork.42 | 251b7cf | 12-01 17:50 | #45 (9 commits) — Fallo F ciclo 2 [V] |
| fork.43 | b8a989b | 12-01 22:22 | #46 — portadas A′ (CoverRefreshPolicy) [V] |
| fork.44 | 214866d | 12-02 17:20 | #48 (10 commits) — gap FIX 0 + hardening R1 + restore R2 (enmienda v2) [V] |
| fork.45 | b5306ce | 12-03 00:26 | #47 + #49 + #50 + #51 — traspaso tramo 1: A1 atajos · A3 trackers · A4 barra + docs exploración [V: CHANGELOG «TRASPASO tramo 1» + REGISTRO] |
| fork.46 | 46fecb0 | 12-03 02:31 | TABLERO: #52 Fallo D · #53 T-15.5 (3/6) · #55 G verificado + casa (borrado pack pre-corrective) · #56 checker Regla 2 [V]; #54 = v1 del checker cerrada SIN merge [V: API] |
| fork.47 | 9346258 | 12-03 18:39 | #57 — R2b (ancla de carga + prioridad down-first) [V] |
| fork.48 | 13ad254 | 12-03 19:53 | #58 — S1 (observatorio de dimensiones + re-decode proporcional) [V] |

## PRs (estado verificado contra la API)
- Mergeadas relevantes: #20–#26, #31–#39, #41–#43, #45–#48, #49–#53, #55–#58 [V: `merged_at`].
- **Abiertas: 1 — #44 «docs: compactación del sistema documental (A–E)»** (vestigio: la rama `correctivo/compactacion-docs` quedó behind 117; el sistema compactado ya vive en main) [V: `/pulls?state=open`].
- PRs #52–#56 (tablero) identificadas: #52 D · #53 T-15.5 (3/6, resto escalado) · #54 cerrada sin merge · #55 G/casa/dispatch · #56 checker Regla 2 [V: API + commits].

## Estado funcional (con la build donde llegó cada cosa) [V: filas de PROBLEMAS + CHANGELOG + código]
- Visor EXPERIMENTAL: fit-ancho+ventana (F, fork.41/42), gap que respeta el ajuste (V1, fork.44), restore de entrada (V2, fork.44), selección de teselas al viewport + fail-loud (V3/V4, fork.44), ancla de carga + orden down-first (R2b, fork.47), observatorio de 3 valores + re-decode proporcional (S1, fork.48). Políticas puras con tests en cada una.
- Fallo D (fork.46): `TruncatedImageRecoveryPolicy` — degradación limpia (UNA re-descarga por página) en STOCK/HQ; ruta (b) (respaldo al decoder ca.mpreg) aplazada al rebase v0.21.4 [V: fila + PR #52].
- T-15.5 (fork.46): migración **3/6** con tests VERBATIM (LongStripFitPolicy, LibraryUpdateProgressPolicy, RetryErrorsPolicy → `fork/core/…`); escaladas por puerto mayor: LibraryUpdateScope, MigrationGuardPolicy, DomainOverrideStore (propuesta en `docs/ADR-001-aislamiento-fork-core.md`); **la fila SIGUE ABIERTA** (desbloqueada por Enmienda A tras el tren de merges #20–#26) [V: fila + título del PR #53].
- Checker Regla 2 endurecida (fork.46, PR #56; #54 fue la v1 sin merge) [V].
- Fallo G: VERIFICADO ÍNTEGRO en main (nada que restaurar: «Editar dominio» existe, G1/G2 con anclas en `docs/INFORME_FALLO_G.md`); **fila abierta a uso diario** [V: fila + PR #55].
- Portadas A′ (fork.43): CoverRefreshPolicy — opción apagada = sin re-descarga; fila abierta a validación [V: fila].
- Traspaso tramo 1 (fork.45): A1 atajos de launcher, A3 refresco de trackers por lotes (anti-ráfaga), A4 barra inferior configurable; filas abiertas a validación [V: filas].
- T-15.9 (pre-fork, PR #38): pantalla de diagnóstico verificada por CI/tests, **NO validada en dispositivo**; fila abierta [V: fila — omitida en el paquete v1].
- Validación pendiente (cierre por uso diario del usuario, sobre fork.48): **V5+5b (R2b)** y **V6/6b (S1)** + rondas A1/A3/A4, portadas y T-15.9 sin veredicto registrado [V: VALIDACION_DISPOSITIVO.md + filas].

## Tests / CI / herramientas
- Tests JVM (JUnit 5) por rama; en main: doble verde + Determinism IDENTICAL + release automática por merge (T-15.7) [V: check-runs + workflow].
- Series rojas por comportamiento en `evidence/*` (nunca se mergean): r2b-red (run 47150885834: 399 tests, 4 fallan) y s1-red (run 47171834189: 404, 11) [V: REGISTRO:2021/2049 + commits de las ramas]; ramas remotas evidence/*: f-red, p8-red, portadas-red, r1r2-red, r2b-red, s1-red, t-c-red, t-d-red, t15-1-*, t15-3-* [V: ls-remote].
- Scripts **del repo** (`scripts/`): `archive_branch.py`, `check_ci_estado.py`, `check_docs_consistency.py` (+ `tests/test_check_docs_consistency.py`), `verify_apk_signature.py`, `verify_build_output.py` [V: ls]. Los de `bump_*`/`docs_*`/`merge_*`/`fetch_*`, `gh_api.sh`, `gitfix.sh`, `resolver_append.py`, `verify_release_apk.py`… son del **entorno del agente** (fuera del repo) — el paquete v1 los mezclaba.
- `run_torture_suite.py`: no aparece ni en el repo ni citado en docs actuales [I: probable herramienta efímera del entorno].

## Salvaguardas y repos externos
- Pack pre-corrective (espejo remoto + tag `pre-corrective-20261130` + bundle 79,8 MB): **BORRADO con OK explícito del usuario** (tablero §5 «casa», REGISTRO:1966-1970; espejo remoto → GET 404 verificado) [V].
- Fuera de ese OK y aún presentes: `backups/tips-refs-precorrective-20261130.txt` (5,2 KB) y `backups/mihonfix-mirror.git` (clone espejo de trabajo) [V: ls + REGISTRO:1970].
- `kayb28/mihonfix-rs` (experimento Rust): **NO existe** (GET 404) [V: API].
- Rotación del token de GitHub: sin constancia en el repo; queda en manos del usuario [N — no verificar ni tocar].
