# ESTADO.md — estado del repositorio

## Estado vigente (actualizado 2026-12-27 UTC)

> Actualización 2027-01-02 (fork.97, versionCode 97): versión visual tanda 1 (spinners REALES + lector, informe visual): las 5 PR de carril v97-01, v97-02, v97-03, v97-04 y v97-06 (#330 y reaplicaciones -r2 #335-#338 tras los conflictos de docs); el carril v97-05 quedó local sin PR (V24.3 sin veredicto de confirmación). Este bump corta la release `v0.21.3-fork.97` sobre su merge.

> Actualización 2027-01-02 (fork.96): versión del área 29 (informe de Situs, 22/22 REAL): las 8 PR de carril a29-01…08 (#314 y reaplicaciones -r2 #322–#328 tras los conflictos de docs). Este bump corta la release `v0.21.3-fork.96` sobre su merge.

> Actualización 2027-01-02 (fork.95): versión de motores y basura (informe de sefos): las 6 PR de carril mb-01…mb-06 reaplicadas como -r2 #307–#312. Este bump corta la release `v0.21.3-fork.95` sobre su merge.

> Actualización 2027-01-02 (fork.94): versión de la auditoría consolidada de 20 áreas (aud20): las 10 PR de carril #277–#286 (reaplicadas como -r2/-r3 #296–#305 tras los conflictos de docs) más el arreglo del verificador de build de la PR #287 (merge `95e9bab`). Este bump corta la release `v0.21.3-fork.94` sobre su merge.

> Actualización 2027-01-02 (fork.93): versión correctiva ordenada por el presidente con la PR #275 (merge `f07f1c4b1`): los tres daños que la revalidación de los arreglos de la auditoría A–J + WebView encontró — validación de firma (ex-#249), estados de operación en Acerca de (ex-#242) y página 2 del Reparador + regla de la mitad en Rejected (ex-#251). Este bump corta la release `v0.21.3-fork.93` sobre su merge.

> Actualización 2026-12-31 (fork.92): versión unificada de la ronda 2 de auditoría (bloques K–R): consolidación de Korin en la PR #265 (merge `29ed135f4`) con las PR #261 (P+Q, gerencia), #262 (K+R, Situs), #263 (L+O, Korin) y #264 (M+N, sefos), el parche de workflows O11/O12 aplicado y la segunda pasada de K (`b06f3d011`). Este bump corta la release `v0.21.3-fork.92` sobre su merge.

> Actualización 2026-12-29 (fork.91): versión que cierra la auditoría A–J completa (208 hallazgos + 6 del respaldo WebView): los 11 frentes fusionados por orden del presidente (PR #235, #237, #239, #242, #243, #246, #249, #251, #252, #253, #254, #256 y #255) más la pasada única grafo + G-10 de gerencia (PR #257, merge `115c872ed`). Este bump corta la release `v0.21.3-fork.91` sobre su merge.

> Actualización 2026-12-27 (fork.90): versión correctiva ordenada por el presidente con los merges #227 (identidad WebView), #228 (crash ICU del botón de fuentes que no respondieron), #229 (P3), #230 (P4) y #231 (P5) — bloque G del respaldo WebView cerrado. Este bump corta la release `v0.21.3-fork.90` sobre su merge.
>
> Actualización 2026-12-26 (fork.88, versionCode 88): mergeadas la PR #209 (merge `fcabd180d` — rescate de 5xx pasajeros en la búsqueda global y entrega honesta del respaldo WebView), la PR #210 (merge `7511bd283` — timeouts genéricos rescatables en la pasada en calma), la PR #214 (merge `4bf7495e9` — registros que dicen la verdad: el 5xx del respaldo ya no se clasifica como error del fetch propio, KDoc de selección y sfr_3; reaplicación -r2 de la #211), la PR #215 (merge `ee4565915` — el HTTP 522 entra a la pasada en calma; reaplicación -r2 de la #212) y la PR #216 (merge `722ba17aa` — Nivel 1 restante de la auditoría de fork-core: sondeo impreso en el reporte del probador, código pelado que nombra contenido y géneros con Locale.ROOT como endurecimiento; reaplicación -r2 de la #213), más la pasada documental de cierre del tren (cierre de las filas del 522 y del sondeo; marcador open-issues 26→24), por orden del dueño del 2026-12-25. Este bump corta la release `v0.21.3-fork.88` sobre su merge.
>
> Actualización 2026-12-16 (fork.87): mergeadas la PR #181 (merge `7f7c6c81e` — afinado de migrar uno: la descripción lidera y se fusiona con el título, piso de anclas con nombres, «Va N caps atrás» por último capítulo, migrar uno respetando el interruptor del filtro, «Ver opciones» fuera de las filas resueltas y el arreglo del fetcher de fichas) y la PR #182 (merge `f10c7a5a7` — probador de estatus de fuentes con registro compartible y «Aplicar resultados» en los dos sentidos, respaldo WebView ampliado con 401, desafío servido con 200 y detección por firma y por silueta, y segunda pasada tranquila con intento extra para los fallos de Cloudflare), por orden del dueño del 2026-12-16, que hará las pruebas restantes sobre esta release. Este bump corta la release `v0.21.3-fork.87` sobre su merge.
>
> Actualización 2026-12-15 (fork.86): la migración quedó reducida a los tres criterios del dueño — título, descripción y diferencia de capítulos de máximo 6 — en todos los modos. Mergeadas: PR #169 (tres criterios en migrar varios; las puertas de metadatos ya no deciden), #174 (rescate con el título crudo si una fuente devuelve cero), #175 (migrar uno con comparativa doble y diferencia al presentar), #176 (reparador sin revisión por autor/géneros, con preferencia de 6) y #177 («Ver opciones» en filas resueltas); las #170/#171/#172/#173 originales se cerraron sin mergear y se re-aplicaron reconciliadas como #174–#177 (conflicto solo en REGISTRO/CHAT). Bump PR #178 (merge `bee4c4499`); la CI publica la release `v0.21.3-fork.86` sobre ese merge. Pendiente: validación del dueño en dispositivo.
>
> Actualización 2026-12-11 (merge PR #120 — P6-bis «búsqueda»: filtro de relevancia en la global y la migración, re-aplicación -r2 de la #115, #115 cerrada como reemplazada — y bump 72 → 73 para cortar la release `v0.21.3-fork.73`). Verificado contra **clon de
> `origin`** (`git log`, `app/build.gradle.kts`) y contra la **API de GitHub**
> (autenticada) el 2026-12-11: `/pulls?state=open` e `/issues?state=open`.
> Ningún dato estimado. Lo anterior a esta fecha vive en las secciones
> históricas de abajo y en `docs/REGISTRO.md`.

| Dato | Valor | Evidencia |
|---|---|---|
| Punta de `main` | `985c25fc` («Merge PR #120: P6-bis — cable del filtro de relevancia a la búsqueda global y de migración (re-aplicación -r2 de la #115)», 11/12; antes `276d67e46`, merge PR #117 bump 71 → 72; antes `809104674`, merge PR #116 sync de versiones con upstream (Kotlin 2.5.0 + catálogo); antes `b8e53f3f6`, merge PR #109 P4) | historia de `main` + API, 2026-12-11 |
| versionCode / versionName / applicationId | 73 / «0.21.3» / `app.mihonfix` | `app/build.gradle.kts:40`; `check_docs_consistency.py --check`: SIN ERRORES; BUILD-INFO de la release `v0.21.3-fork.73` pendiente de publicación al mergear la PR del bump |
| PRs mergeados 02–09/12 (35 merges) | #45 Fallo F ciclo 2 · #46 fork.43 · #48 fork.44 · #47/#49/#50/#51 fork.45 · #52/#53/#55/#56 fork.46 · #57 fork.47 · #58 fork.48 · #59 fork.49 · #60 fork.50 · #61 fork.51 · #62 fork.52 · #63 fork.53 · #64 fork.54 · #65 fork.55 · #66 fork.56 · #67 fork.57 · #68 fork.58 · #69 fork.59 · #70 fork.60 · #71 fork.61 · #72 fork.62 · #73 fork.63 · #74 fork.64 · #75 fork.65 · #76 fork.66 · #77+#78 fork.67/68 · #79 fork.69 · #80 docs, sin bump (salvo #54, cerrada sin merge) | historia de `main` + REGISTRO 02–09/12 |
| PRs mergeados 10/12 (7 merges) | #95 auto-update respeta filtros · #96 dual unificado HQ + experimental · #97 bump 69 → 70 (release fork.70) · #109 P4 persistencia del contador · #114 bump 70 → 71 (release fork.71) · #116 sync de versiones con upstream (Kotlin 2.5.0 + catálogo) · #117 bump 71 → 72 (release fork.72) | historia de `main` + REGISTRO 10–11/12 |
| PRs mergeados 11/12 (3 merges) | #118 docs(registro+chat): tramo del sync + bump 71 → 72 · #119 docs: cierre fork.72 (release verificada + estado vigente al día) · #120 P6-bis «búsqueda»: filtro de relevancia en global y migración (re-aplicación -r2 de la #115; #115 cerrada como reemplazada) | historia de `main` + API, 11/12 |
| CI de la punta `985c25fc` (main, merge PR #120) | **Doble verde**: «Build & Test» `48706379769` + «Build APK» `48706379757` (11/12) — Publish skippea («Release v0.21.3-fork.72 already exists — versionCode frozen»): la build instalable del P6-bis llega con fork.73. Doble verde también en la punta de la PR #120 (`6ec585b28`: «Build & Test» `48689967943` + «Build APK» `48689951508`) | API `/actions/runs?branch=main`, 11/12 |
| Build instalable vigente | pendiente de corte: al mergear la PR del bump (72 → 73) la CI publica la release **`v0.21.3-fork.73`**, primera build instalable con el fix P6-bis (PR #120, filtro de relevancia en la búsqueda global y de migración); fila a completar tras la publicación. Hasta entonces la instalable vigente sigue siendo `v0.21.3-fork.72` | merge PR #120 + pendiente |
| Fallo E | **Corregido en código** (T-E, merge `5145d3cb0`); pendiente de validación en dispositivo | `docs/PROBLEMAS.md` + merge en `main` |
| Fallo D | Abierto — fix ruta (a) MERGEADO (PR #52 → fork.46, `ae5451d03`); cierre por uso diario; ruta (b) aplazada al rebase v0.21.4 | `docs/PROBLEMAS.md` |
| PRs abiertos | 1: #100 (feat(library): warn when filter + smart restrictions empty the auto-update) — la #115 quedó cerrada como reemplazada por la #120 | API `/pulls?state=open`, 11/12 |
| Issues abiertos | 0 | API `/issues?state=open`, 11/12 |
| Verificación autenticada de CI/PRs (correctivo I15) | `scripts/check_ci_estado.py`: PRs abiertos, runs por rama/sha y checks de un PR contra la API autenticada; token SOLO del entorno (`GITHUB_TOKEN`), nunca del repo ni de disco | PR #42 + REGISTRO 30/11 |
| URLs pre-rename en docs históricos (correctivo I6) | 13 líneas con `github.com/kayb28/mihon/actions…`/`…mihon/releases…` viven en `CHANGELOG.md` y 3 informes; GitHub responde **301** y redirige a `kayb28/mihonfix` (verificado 30/11: funcionan, no canónicas). Nota de rename añadida al final de los 3 informes (PR #41); `CHANGELOG.md` no se toca (solo recibe cambios visibles en build, criterio del PR #27) — sus 4 líneas quedan cubiertas por esta fila | correctivo I6, 30/11 |

**Nota sobre la corrección de la cabecera histórica:** el diagnóstico de abajo decía
que este archivo estaba «sin commit — archivo nuevo sin seguimiento». Eso fue cierto el
27/11 (encargo PROMPT-D, solo lectura) pero dejó de serlo: hoy `docs/ESTADO.md` está
**versionado en git** (entró a `main` con la consolidación del 27/11). El texto original
se conserva íntegro a continuación, etiquetado como histórico.

## Cierre del correctivo (EJECUTADO 2026-12-02 — orden «reconciliación errores↔código + build corregida»)

> El checklist listo el 2026-12-01 (orden §6.1–§6.5) se EJECUTÓ con la orden del usuario del
> 2026-12-02 («reconciliación errores↔código + build corregida + Ronda 3 ajustada», §2.2), que
> liberó la secuencia completa: merges de #20–#26 + #41–#43 + bump. Cómo quedó cada punto:

1. **Merges por orden** (merge-commit, AGENTS.md §5.9): #22 primero (re-reparto post-#39,
   §2.2a) → #26 → #21 → #23 → #25 → #20 → #41 → #42 → #43. Merge shas en
   `docs/INFORME_RECONCILIACION.md` §2.2 e `docs/REGISTRO.md`.
2. **Conflictos de REGISTRO**: TODAS las entradas conservadas en cada merge (convención
   #15/#16/#18) — verificado marcadores 0 en cada resolución.
3. **versionCode**: UN bump 40 → 41 tras los merges (la orden §2.3 fija 40→41, no
   uno por merge) + marcadores `build-state` en los 4 documentos vivos + claims
   sincronizados, en el MISMO commit (`beafcf272`, Regla 1 del checker).
4. **Verificado tras el push**: doble verde en `1888789b4` («Build & Test» `46502031491` +
   «Build APK» `46502031689`, Determinism en main success = IDENTICAL), release
   **`v0.21.3-fork.41`** publicada (triple sha256 3/3), `check_docs_consistency.py
   --check` SIN ERRORES (marcador `open-issues` = **9** filas abiertas). Un incidente en
   el camino, con causa raíz y fix: primer push del lote rojo por la colisión #20↔#39
   (FQN viejo de `DomainOverrideRule`) → fix directo `1888789` → verde.
5. **Pendiente del usuario al cierre**: rotar el token de la sesión (alcance ampliado:
   admin del repo + creación de repos privados) y verificar que
   `scripts/check_ci_estado.py` funciona con el nuevo; el token nunca va a disco del
   repo. El bundle `mihonfix-precorrective-20261130.bundle`, el espejo privado
   `kayb28/mihonfix-backup-precorrective` y el tag `pre-corrective-20261130` NO se
   borran hasta el OK explícito del usuario.

---

## Instantánea del 27/11/2026 (histórico — diagnóstico solo lectura del encargo PROMPT-D)

> **Diagnóstico solo lectura, 2026-11-27 01:35 UTC (UTC).** Encargo PROMPT-D. Generado por el agente a
> petición del usuario: sin commits, sin push, sin merges, sin cambios de código. Único
> archivo escrito: este `docs/ESTADO.md` (sin commit — queda como archivo nuevo sin seguimiento).
> Fuente: `git` local (clon fresco de `origin` a fecha del diagnóstico) + API de GitHub
> (`/pulls?state=all`, `/actions/runs`, logs de jobs). Ningún dato es estimado.
> (Nota del 29/11: la punta de `main` que cita este snapshot — `7d1092685` — y los
> «abiertos: 0» describían el momento del diagnóstico; quedaron desactualizados por los
> merges #15–#19 del 27/11. Vale lo de arriba: Estado vigente.)

## 1) Ramas (todas, con tip sha)

| Rama | Tip | Tema |
|---|---|---|
| `main` (HEAD) | `7d1092685` | cierre de T6 (PR #13) |
| `ci/branch-checks` | `a6ba61507` | verificación de branch checks (revert final) |
| `ci/nomenclatura-builds` | `9bba91f72` | nomenclatura INSTALAR-/NO-INSTALAR- |
| `docs/coherencia-post-auditoria-reparador` | `509c1c656` | docs reparador |
| `docs/post-merge-auditoria-reparador` | `03d09fdf0` | docs reparador |
| `docs/registro-fallos-c-d` | `c39eece62` | Fallo C / Fallo D |
| `feat/p7-webview-fallback-all-failures` | `682889285` | **P7 en curso** — commit rojo (policy + tests) |
| `feat/reader-page-state-wiring` | `fd0f2d000` | checklist T6 |
| `feat/t6-page-state-machine-wiring` | `8926a5a28` | T6 (ya mergeada en main) |
| `feature/webgpu-clean` | `736fa6baa` | línea histórica del visor |
| `fix/migration-guard-fixes` | `e70f38316` | guards de migración |
| `fix/reparador-enlaces-tests` | `4c5f15155` | tests B1-B4 |
| `fix/viewer-refactor-t1-t7` | `fa91a3923` | visor T1-T7 |

## 2) Últimos 25 commits de `origin/main`

```
7d1092685 2026-11-26 merge: feat/t6-page-state-machine-wiring — cierre de T6 (PR #13)
8926a5a28 2026-11-26 docs(reader): cierre de T6 parte 3/3 — CHANGELOG
7f61edb6e 2026-11-26 docs(reader): cierre de T6 parte 2/3 — REGISTRO
c6e1e129b 2026-11-26 docs(reader): T6 cierre — informe + PROBLEMAS (T6-C1, 1/3)
d017b3f2c 2026-11-26 Merge PR #12: ci: nomenclatura de builds
9bba91f72 2026-11-26 docs: hora UTC real de la entrada de nomenclatura (04:55-04:58)
7a721207e 2026-11-26 docs: convención «Qué build instalar» en AGENTS.md §5.4
b0889e26a 2026-11-26 ci: nomenclatura de builds — INSTALAR-/NO-INSTALAR-
3d3b602c4 2026-11-26 docs: registro de los merges PR #10 y PR #11
127dfd54d 2026-11-26 Merge PR #11: docs: registro de Fallo C y Fallo D
3ac7f98a2 2026-11-26 Merge PR #10: docs: cierre post-merge auditoría reparador (F6)
03d09fdf0 2026-11-26 docs: CHANGELOG — merges PR #8 (F1/F2/F3) y PR #9 (F5)
e138a667c 2026-11-26 docs: informe B1-B4 regenerado con datos verificados
0eaa894e7 2026-11-26 docs: PROBLEMAS — B1 cerrado por decisión del usuario
c39eece62 2026-11-26 docs: registro de Fallo C y Fallo D
0c80777a3 2026-11-26 docs: cierre post-merge auditoría reparador (F6)
00f465d6c 2026-11-25 Merge PR #9: fix(reparador): tests B1-B4 (F4/F5)
b5a132331 2026-11-25 Merge PR #8: docs: coherencia post-auditoría reparador
4c5f15155 2026-11-25 docs: registro del encargo B1-B4
03fe7242c 2026-11-25 style(reparador): shorten budget-boundary lines
5eb655fa1 2026-11-25 style(reparador): ktlint format
6b7833657 2026-11-25 fix(reparador): qualify budget constant (compile fix)
8898fd579 2026-11-25 refactor(reparador): calm-pass pure policy (B3, F4)
fb4701201 2026-11-25 refactor(reparador): resolver outcome fold pure policy (B4, F5)
9b8be0de2 2026-11-25 style(reparador): ktlint format store tests
```

## 3) PRs (abiertos: 0; cerrados/mergeados: recientes)

| PR | Estado | Rama → destino | Merge sha | Cuándo (UTC) | Título |
|---|---|---|---|---|---|
| #13 | merged | `feat/t6-page-state-machine-wiring` → main | `7d1092685` | 2026-11-26 22:44 | cierre: T6 — máquina de estados cableada + fix |
| #12 | merged | `ci/nomenclatura-builds` → main | `d017b3f2c` | 2026-11-26 05:13 | nomenclatura de builds |
| #11 | merged | `docs/registro-fallos-c-d` → main | `127dfd54d` | 2026-11-26 04:42 | Fallo C y Fallo D |
| #10 | merged | `docs/post-merge-auditoria-reparador` → main | `3ac7f98a2` | 2026-11-26 04:40 | cierre post-merge auditoría (F6) |
| #9 | merged | `fix/reparador-enlaces-tests` → main | `00f465d6c` | 2026-11-26 00:07 | tests B1-B4 (F4/F5) |
| #8 | merged | `docs/coherencia-post-auditoria-reparador` → main | `b5a132331` | 2026-11-26 00:06 | coherencia post-auditoría |
| #7 | merged (11-17) | `fix/viewer-y-migracion` → feature/webgpu-clean | `bee9c6490` | — | selector único de visor + guards |
| #6 | closed sin merge | `fix/migration-guards` → feature/webgpu-clean | — | — | guards de migración |
| #5 | merged (11-17) | `fix/update-without-uninstall-docs` → feature/webgpu-clean | `98d02a6fa` | — | sin desinstalar |
| #4 | closed sin merge | `fix/webgpu-migration-metadata` | — | — | metadatos migración |
| #3 | closed sin merge | `fix/webgpu-viewer-modes` | — | — | visor webgpu |
| #2 | merged (11-17) | `docs/agents-md` → main | `b8ab1c52a` | — | AGENTS.md |
| #1 | merged (11-17) | `fix/webview-fetch-pr1` → main | `3b59c88b9` | — | WebView fetch fallback |

**No hay PRs abiertos a fecha del diagnóstico** (la rama P7 aún no tiene PR; el commit rojo
está pusheado pero el PR se abrirá con la serie completa según el encargo PROMPT 7).

## 4) CI runs de los últimos 3 días (2026-11-24 → 2026-11-27)

Resumen: **100 runs** (Build & Test + Build APK). Verdes en `main`: la punta `7d1092685`
tiene doble verde (22:44). Serie red-green visibles en T6 y reparador. La única run de la
rama P7 es la roja intencional del commit `682889285`.

| Run id | Fecha (UTC) | Workflow | Rama | Commit | Resultado |
|---|---|---|---|---|---|
| 45470833586 | 11-24 19:29 | Build & Test | main | e4dcc2e43 | success |
| 45470833364 | 11-24 19:29 | Build APK | main | e4dcc2e43 | success |
| 45472880853 | 11-24 19:41 | Build & Test | main | aada310bb | success |
| 45472880744 | 11-24 19:41 | Build APK | main | aada310bb | success |
| 45496314551 | 11-24 21:58 | Build APK | ci/branch-checks | 4c4bda34e | success |
| 45497174356 | 11-24 22:03 | Build APK | ci/branch-checks | 1f0925e8f | failure (spotless, intencional) |
| 45498398483 | 11-24 22:10 | Build APK | ci/branch-checks | a6ba61507 | success (revert) |
| 45498403676 | 11-24 22:10 | Build & Test | main | ca86c5540 | cancelled |
| 45498403597 | 11-24 22:10 | Build APK | main | ca86c5540 | cancelled |
| 45498453859 | 11-24 22:10 | Build APK | main | 4b0c11f29 | success |
| 45498453839 | 11-24 22:10 | Build & Test | main | 4b0c11f29 | success |
| 45501686573 | 11-24 22:31 | Build APK | main | 60ba74d9c | cancelled |
| 45501686282 | 11-24 22:31 | Build & Test | main | 60ba74d9c | cancelled |
| 45501735961 | 11-24 22:31 | Build & Test | main | cd49eb442 | success |
| 45501735941 | 11-24 22:31 | Build APK | main | cd49eb442 | success |
| 45503634506 | 11-24 22:43 | Build APK | main | 7a1fcdc96 | success |
| 45503634302 | 11-24 22:43 | Build & Test | main | 7a1fcdc96 | success |
| 45510187022 | 11-24 23:27 | Build APK | fix/migration-guard-fixes | 89e23a0af | failure |
| 45511405846 | 11-24 23:36 | Build APK | fix/migration-guard-fixes | 01bda2c0f | failure |
| 45512452677 | 11-24 23:44 | Build APK | fix/migration-guard-fixes | 924f41e3b | failure |
| 45513628621 | 11-24 23:52 | Build APK | fix/migration-guard-fixes | 339019d8d | failure |
| 45514750075 | 11-25 00:01 | Build APK | fix/migration-guard-fixes | c04bd69d0 | failure |
| 45515895797 | 11-25 00:09 | Build APK | fix/migration-guard-fixes | 800c2c9fc | failure |
| 45517009845 | 11-25 00:18 | Build APK | fix/migration-guard-fixes | b9ea139a5 | success |
| 45518171941 | 11-25 00:27 | Build APK | fix/migration-guard-fixes | c3818df3e | failure |
| 45519304514 | 11-25 00:35 | Build APK | fix/migration-guard-fixes | a53d7c473 | failure |
| 45520386869 | 11-25 00:44 | Build APK | fix/migration-guard-fixes | 6f58a5e26 | failure |
| 45521510619 | 11-25 00:52 | Build APK | fix/migration-guard-fixes | e734e1c94 | success |
| 45526075412 | 11-25 01:29 | Build APK | fix/migration-guard-fixes | 8ff2e5d19 | failure |
| 45527137743 | 11-25 01:37 | Build APK | fix/migration-guard-fixes | b1001ded0 | failure |
| 45530795651 | 11-25 02:08 | Build APK | fix/migration-guard-fixes | ca6978b6d | cancelled |
| 45530892364 | 11-25 02:09 | Build APK | fix/migration-guard-fixes | 23b421d10 | failure |
| 45531902795 | 11-25 02:17 | Build APK | fix/migration-guard-fixes | e49247347 | failure |
| 45532973243 | 11-25 02:26 | Build APK | fix/migration-guard-fixes | 78a5cbc3d | failure |
| 45533995656 | 11-25 02:35 | Build APK | fix/migration-guard-fixes | 2660276f6 | failure |
| 45535017470 | 11-25 02:43 | Build APK | fix/migration-guard-fixes | eb57b9b69 | failure |
| 45536071798 | 11-25 02:52 | Build APK | fix/migration-guard-fixes | e106b71fc | success |
| 45539797392 | 11-25 03:24 | Build APK | fix/migration-guard-fixes | f94c94263 | failure |
| 45540772436 | 11-25 03:33 | Build APK | fix/migration-guard-fixes | 8cbe04c02 | success |
| 45541788099 | 11-25 03:42 | Build APK | fix/migration-guard-fixes | e70f38316 | success |
| 45542703056 | 11-25 03:50 | Build & Test | main | 152027f99 | success |
| 45542702890 | 11-25 03:50 | Build APK | main | 152027f99 | success |
| 45544710660 | 11-25 04:08 | Build APK | feat/reader-page-state-wiring | 6e92a8685 | failure |
| 45545753032 | 11-25 04:17 | Build APK | feat/reader-page-state-wiring | 676008ee4 | failure |
| 45546708415 | 11-25 04:25 | Build APK | feat/reader-page-state-wiring | 45288c607 | failure |
| 45547657817 | 11-25 04:34 | Build APK | feat/reader-page-state-wiring | d48f488aa | failure |
| 45548592650 | 11-25 04:42 | Build APK | feat/reader-page-state-wiring | 1360c9562 | failure |
| 45549538159 | 11-25 04:50 | Build APK | feat/reader-page-state-wiring | ebe602bdb | failure |
| 45550672404 | 11-25 05:01 | Build APK | feat/reader-page-state-wiring | 58bf0a01f | failure |
| 45551691237 | 11-25 05:10 | Build APK | feat/reader-page-state-wiring | f520f7796 | success |
| 45552919057 | 11-25 05:20 | Build APK | feat/reader-page-state-wiring | fd0f2d000 | success |
| 45647679860 | 11-25 15:39 | Build APK | feat/t6-page-state-machine-wiring | c2de25f6e | success |
| 45649632312 | 11-25 15:54 | Build APK | feat/t6-page-state-machine-wiring | 0c394887b | success |
| 45667997696 | 11-25 17:44 | Build APK | feat/t6-page-state-machine-wiring | b44029d1b | failure (rojo R1 por comportamiento) |
| 45669472893 | 11-25 17:53 | Build APK | feat/t6-page-state-machine-wiring | 2f733e4bc | failure (rojo R1) |
| 45670956193 | 11-25 18:02 | Build APK | feat/t6-page-state-machine-wiring | d3255b6d5 | failure (rojo R1, alineación) |
| 45672474212 | 11-25 18:10 | Build APK | feat/t6-page-state-machine-wiring | 083edad9d | success |
| 45673989574 | 11-25 18:19 | Build APK | feat/t6-page-state-machine-wiring | 362c432b1 | success |
| 45675621395 | 11-25 18:29 | Build APK | feat/t6-page-state-machine-wiring | d37226358 | success |
| 45693694736 | 11-25 20:18 | Build APK | feat/t6-page-state-machine-wiring | 6b60b5b46 | failure (rojo R3 por formato) |
| 45695265725 | 11-25 20:28 | Build APK | feat/t6-page-state-machine-wiring | d75b6e43e | failure (rojo R3 por comportamiento) |
| 45696649989 | 11-25 20:37 | Build APK | feat/t6-page-state-machine-wiring | e3ade9cba | success |
| 45698019408 | 11-25 20:45 | Build APK | feat/t6-page-state-machine-wiring | ce3db2d0a | success |
| 45699495988 | 11-25 20:55 | Build APK | feat/t6-page-state-machine-wiring | 12703d34f | success |
| 45710521222 | 11-25 22:07 | Build APK | docs/coherencia-post-auditoria-reparador | 509c1c656 | success |
| 45711734737 | 11-25 22:15 | Build & Test | docs/coherencia-post-auditoria-reparador | 509c1c656 | success |
| 45714120610 | 11-25 22:32 | Build APK | fix/reparador-enlaces-tests | f4f30bc9a | failure |
| 45715318646 | 11-25 22:41 | Build APK | fix/reparador-enlaces-tests | 9b8be0de2 | success |
| 45717118756 | 11-25 22:54 | Build APK | fix/reparador-enlaces-tests | fb4701201 | success |
| 45718385150 | 11-25 23:03 | Build APK | fix/reparador-enlaces-tests | 8898fd579 | failure |
| 45719531542 | 11-25 23:12 | Build APK | fix/reparador-enlaces-tests | 6b7833657 | failure |
| 45720656549 | 11-25 23:20 | Build APK | fix/reparador-enlaces-tests | 5eb655fa1 | failure |
| 45721723015 | 11-25 23:29 | Build APK | fix/reparador-enlaces-tests | 03fe7242c | success |
| 45722806907 | 11-25 23:37 | Build APK | fix/reparador-enlaces-tests | 4c5f15155 | success |
| 45722832669 | 11-25 23:37 | Build & Test | fix/reparador-enlaces-tests | 4c5f15155 | success |
| 45726323953 | 11-26 00:06 | Build APK | main | b5a132331 | cancelled |
| 45726323898 | 11-26 00:06 | Build & Test | main | b5a132331 | cancelled |
| 45726397373 | 11-26 00:07 | Build & Test | main | 00f465d6c | success |
| 45726397560 | 11-26 00:07 | Build APK | main | 00f465d6c | success |
| 45727096991 | 11-26 00:12 | Build APK | docs/post-merge-auditoria-reparador | 0c80777a3 | success |
| 45744144354 | 11-26 02:41 | Build APK | docs/registro-fallos-c-d | c39eece62 | success |
| 45755881105 | 11-26 04:32 | Build APK | docs/post-merge-auditoria-reparador | 03d09fdf0 | success |
| 45756725263 | 11-26 04:40 | Build APK | main | 3ac7f98a2 | cancelled |
| 45756725042 | 11-26 04:40 | Build & Test | main | 3ac7f98a2 | cancelled |
| 45756884878 | 11-26 04:42 | Build & Test | main | 127dfd54d | success |
| 45756884870 | 11-26 04:42 | Build APK | main | 127dfd54d | success |
| 45758422555 | 11-26 04:57 | Build APK | main | 3d3b602c4 | success |
| 45758422542 | 11-26 04:57 | Build & Test | main | 3d3b602c4 | success |
| 45758524307 | 11-26 04:58 | Build APK | ci/nomenclatura-builds | b0889e26a | cancelled |
| 45758582660 | 11-26 04:58 | Build APK | ci/nomenclatura-builds | 7a721207e | cancelled |
| 45758708523 | 11-26 05:00 | Build APK | ci/nomenclatura-builds | 9bba91f72 | success |
| 45758749037 | 11-26 05:00 | Build & Test | ci/nomenclatura-builds | 9bba91f72 | success |
| 45760223904 | 11-26 05:13 | Build APK | main | d017b3f2c | success |
| 45760223726 | 11-26 05:13 | Build & Test | main | d017b3f2c | success |
| 45899394987 | 11-26 21:37 | Build APK | feat/t6-page-state-machine-wiring | c6e1e129b | success |
| 45904983836 | 11-26 22:28 | Build APK | feat/t6-page-state-machine-wiring | 7f61edb6e | cancelled |
| 45904996809 | 11-26 22:28 | Build APK | feat/t6-page-state-machine-wiring | 8926a5a28 | success |
| 45906664795 | 11-26 22:44 | Build & Test | main | 7d1092685 | success |
| 45906664786 | 11-26 22:44 | Build APK | main | 7d1092685 | success |
| 45918320778 | 11-27 00:42 | Build APK | feat/p7-webview-fallback-all-failures | 682889285 | failure (ROJO P7 por comportamiento: 9 tests W1-W5; Spotless OK; APK release OK) |

## 5) Rama `feat/p5-reintentar-titulos-error`

**No existe** en el remoto (`git branch -a` y API no la listan). Tampoco existe localmente
en ningún clon. Si el encargo P5 se ejecutó, su rama fue borrada o nunca se creó; no hay
commits ni estado de tests que reportar. *(Dato objetivo, sin especular sobre el motivo.)*

## 6) ¿`feat/t6-page-state-machine-wiring` está mergeada en `main`?

**Sí.** PR #13, merge commit **`7d1092685`** («merge: feat/t6-page-state-machine-wiring —
cierre de T6 (PR #13)», 2026-11-26 22:44 UTC), que es la punta actual de `main`.
Doble verde en CI sobre ese sha (runs 45906664795 / 45906664786).

## 7) Archivos en `docs/` añadidos o modificados el 2026-11-26 (en `main`)

| Archivo | Commit que lo tocó |
|---|---|
| `docs/INFORME_REPARADOR_ENLACES_B1-B4.md` | `e138a667c` |
| `docs/INFORME_VISOR_T1-T7.md` | `c6e1e129b` |
| `docs/PROBLEMAS.md` | `c6e1e129b` (también `0eaa894e7`, `c39eece62`) |
| `docs/REGISTRO.md` | `7f61edb6e` (también `509c1c656`, `c39eece62`) |

(Todos vía commits ya mergeados a `main`; `AGENTS.md` también cambió el 26 — `7a721207e` —
pero vive en la raíz del repo, no en `docs/`.)

## Nota de contexto (P7, sin alterar nada)

El commit rojo de P7 (`682889285`, rama `feat/p7-webview-fallback-all-failures`) tiene CI:
run **45918320778** — compilación correcta, Spotless OK, APK release OK, y **9 tests de
`WebViewFallbackPolicyTest` fallando POR COMPORTAMIENTO** (exactamente los previstos W1-W5,
tabla abajo). Es el estado rojo esperado antes de los commits verdes.

| W1 any 4xx code triggers the fallback | 37 | esperaba `true` para 404/429/… — baseline solo dispara {403,503} | W1 |
| W1 any 5xx code triggers the fallback | 46 | esperaba `true` para 500/502/520/… | W1 |
| W2 a network exception triggers the fallback | 76 | esperaba `true` con cause=IOException — baseline nunca dispara por excepción | W2 |
| W2 a socket timeout triggers the fallback | 83 | esperaba `true` con cause=SocketTimeoutException | W2 |
| W3 an HTTP error without connectivity does not trigger | 101 | esperaba `false` sin conectividad — baseline ignora conectividad | W3 |
| W4 N failing requests to a dead host do not parade WebViews | 148 | esperaba 1 intento con código 500 — baseline no dispara con 500 | W4 |
| W4 the cooldown is configurable | 164 | esperaba reintento tras cooldown corto (clock inyectado) con código 500 | W4 |
| W4 distinct hosts do not share the cooldown | 189 | esperaba `true` para otro host con código 500 | W4 |
| W5 the aggregator summarizes attempts per host | 205 | esperaba informe de 2 hosts — baseline: informe vacío (tracker no-op) | W5 |

<!-- build-state: versionCode=97 versionName=0.21.3 applicationId=app.mihonfix -->

<!-- open-issues: 32 -->
<!-- correcciones-revalidacion (2027-01-02): 33 = 34 − 1 (fila «Validación de firma…» de «Abierto» a «Cerrado en código» en la rama fix/correcciones-revalidacion; las dos filas nuevas de los daños B y G nacen «Corregido en código», no cuentan). -->
<!-- limpieza docs fase 3 (2026-12-09): 28 = 26 + 1 (fila «Descargas de capítulos lentas en HQ», Estado «Abierta» → «Abierto»: PARADA R8, abierta de verdad) + 1 (fila «Fallo E», Estado «Corregido en código» → «Abierto»: corregido en código, pendiente de validación en dispositivo). El checker solo cuenta los Estados que empiezan por «Abierto» (Regla 4), por eso el marcador subcontaba. -->
<!-- code(63) (2026-12-09): 26 = −1 (fila «Fallo J» a Cerrado — cierre D4: la auditoría fork.62→69 ancla PR #72/ea614f95e) + 1 (fila nueva de mejora del reparador: motivo del fallo + botón de reporte) = neto 0. Pruebas, auditoría y vacío documentado de los logs en docs/INFORME_D4.md. -->
