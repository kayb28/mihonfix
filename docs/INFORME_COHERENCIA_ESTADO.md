# INFORME_COHERENCIA_ESTADO.md — PROMPT 13 (2026-11-29 UTC)

> **SNAPSHOT CONGELADO** (compactación documental, orden del usuario 2026-12-02): este
> informe se publicó una vez y NO se actualiza. Correcciones: nota fechada nueva al final
> (append-only) o informe v2 nuevo. Novedades y estado vigente: `docs/REGISTRO.md`.


Encargo **documental**: corregir incoherencias de los docs de estado. Cero cambios de
código, cero cambios de firma, cero merges. Rama: `docs/coherencia-estado-v2` desde
`main` `c196c915`.

## 1. Hallazgos → corrección → evidencia

| Hallazgo | Archivo | Antes | Después | Evidencia |
|---|---|---|---|---|
| H1 | `AGENTS.md` §3 (línea «hoy 39») | «`versionCode` (hoy 39)» | «hoy **40**», con fuente citada | `app/build.gradle.kts:40` → `versionCode = 40`, leído 2026-11-29; coherente con `AGENTS.md:57` |
| H2 | `AGENTS.md` §3 «Ramas» | punta `bd4aa16e` (PR #14); 4 ramas «en curso»; sin PRs abiertos ni `evidence/*` | punta `c196c915` (27/11, integra #15–#19); mergeadas marcadas (T-E `5145d3cb0`, T-B `efa411fa6`, T-P8 `2f4e0b8dc`, T-D1 `8d7f056d3`); 7 PRs abiertos #20–#26; `evidence/*` rojos intencionales nunca mergeados; corte fechado UTC | `git ls-remote` (punta `c196c915`) + `git merge-base --is-ancestor` por rama (clon 29/11); nºs de PR y rama base: API autenticada 29/11 |
| H3 | `AGENTS.md` §4 «Verificado» | corte 2026-11-26; sin build consolidada, sin Fallo E cerrado, sin checklist de dispositivo ni Fallo D | corte 2026-11-29, en tres bloques: *verificado* (build `2f4e0b8dc` con sha256/tamaño/runs, Fallo E cerrado en código `5145d3cb0`) / *pendiente de dispositivo* (checklist build consolidada, WebView, T6a) / *pendiente de orden de merge* (Fallo D abierto, PRs #20–#26) | `docs/REGISTRO.md` 27/11 (sha256, 35.245.426 bytes, runs `46018000401`/`46018002350`); merge `5145d3cb0` en `main` (clon); `docs/PROBLEMAS.md` (Fallo D abierto) |
| H4 | `docs/HISTORIA.md` líneas 3 y 9 | «Última actualización: 2026-11-17 17:10 UTC»; «versionCode 39» | fecha → build consolidada 27/11 14:48 UTC; versionCode **40** con el dato de la subida (`f588644`, 17/11 18:16 UTC, PR #1); snapshots fechados conservados con remisión al estado vigente | `git log -S "versionCode = 40"` → `f588644`; `app/build.gradle.kts:40` |
| H5 | `docs/ESTADO.md` | `7d1092685` y «abiertos: 0» como estado actual; «sin seguimiento» | bloque «**Estado vigente (actualizado 2026-11-29 UTC)**» antepuesto (tabla con evidencia por fila); diagnóstico del 27/11 conservado íntegro bajo «**Instantánea del 27/11/2026 (histórico)**»; corrección explícita de la nota «sin seguimiento» | clon 29/11 (punta, merges); la nota «sin seguimiento» fue cierta el 27/11 (PROMPT-D) — hoy el archivo está versionado (hist. de git) |
| H6 | `docs/PROBLEMAS.md` (Fallo E) | «**Abierto** — disposición = T-E» | «**Corregido en código (T-E, merge `5145d3cb0`) — pendiente de validación en dispositivo**»; descripción actualizada (fix en build `2f4e0b8dc`); filas A/B/C, reparador y Fallo D **intactas** | merge `5145d3cb0` (PR #15) ancestro de `main` — verificado en clon 29/11 |

## 2. Commits (rama `docs/coherencia-estado-v2`, uno por archivo)

| Commit | Mensaje | Archivo | Hallazgo |
|---|---|---|---|
| `5f9949c` | docs(agentes): versionCode 40 + §3 ramas y §4 verificado al 2026-11-29 | `AGENTS.md` | H1, H2, H3 |
| `4c2ed76` | docs(historia): versionCode 40 y fecha de compilación | `docs/HISTORIA.md` | H4 |
| `9ebf199` | docs(estado): estado vigente al 2026-11-29 — instantánea del 27/11 conservada | `docs/ESTADO.md` | H5 |
| `778e81e` | docs(problemas): Fallo E corregido en código (T-E), pendiente de dispositivo | `docs/PROBLEMAS.md` | H6 |
| `087a6d8` | docs(registro): entrada PROMPT 13 | `docs/REGISTRO.md` | registro |
| (informe) | docs(informe): INFORME_COHERENCIA_ESTADO.md | `docs/INFORME_COHERENCIA_ESTADO.md` | informe |

## 3. Datos no verificados a 2026-11-29 (y por qué)

- ✅ Resuelto el 29/11 con token: la API autenticada confirmó `/pulls?state=open`
  (exactamente #20–#26, todos → main), `/actions/runs?branch=main` (punta `c196c915`:
  `46020221580` Build APK y `46020221578` Build & Test, success; build `2f4e0b8d`:
  `46018000401` Build & Test y `46018002350` Build APK) e `/issues` (0 abiertos).
  Corrección menor: en `2f4e0b8d`, el run `46018000401` es Build & Test (no Build APK).
- Lo que sí está verificado por git (clon fresco 29/11): punta de `main` (`c196c915`),
  versión de `versionCode` (40), merge-status de las 11 ramas relevantes, sha de los
  5 merges del 27/11 y el commit de la subida de `versionCode` (`f588644`).

## 4. Cumplimiento de los límites del encargo

- `git diff --name-only main...HEAD` → solo `*.md` (verificado, ver §5 del procedimiento).
- No se tocó código, Gradle, XML, YAML, workflows, `versionCode`, firma ni applicationId.
- No se reescribieron registros fechados (`REGISTRO`/`CHANGELOG`/`TRASPASO`/`INFORME_*`):
  solo **se añadió** una entrada al REGISTRO. `CHANGELOG.md` no se toca: registra
  cambios visibles en build, y este encargo no produce build (mismo criterio que la
  consolidación documental PR #19).
- No se ha mergeado nada; el PR queda a la espera de orden explícita del usuario.

## 5. Pendiente (requiere credenciales/push)

Push de `docs/coherencia-estado-v2`, PR contra `main`, y CI verde obligatoria (jobs
«Spotless & Unit Tests» + «Build & Test» con `verifySqlDelightMigration`). Run ids y nº
de PR reales se anotarán en el REGISTRO al abrirlo.
