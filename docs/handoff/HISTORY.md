# HISTORY — Cronología verificable (v2 auditada)
> Verdad de fechas: **UTC de GitHub** (merges, releases). Las órdenes se sellan con la fecha LOCAL del usuario
> (p. ej. sello 2026-12-04 para ejecuciones del 2026-12-03 UTC); se indica «(orden)» cuando la fecha es de sello.
> Corte: 2026-12-03 20:41 UTC, sobre main @ `9d6d82f03`. Cambios vs paquete v1 marcados **(corr. v2)**; evidencia en `AUDITORIA_INFORME.md`.

## Raíz y era Tachiyomi [V: git]
- 2015-09-24: commit raíz `b69510e97` «Initial commit» (historia importada completa). Tamaño medido: 8738 commits antes de 2026-11-29; 8840@fork.43 · 8852@fork.44 · 8887@fork.45 · 8936@HEAD. **(corr. v2)** El «8841 hasta b69510e97» del paquete v1 estaba mal fraseado: b69510e97 es el PRIMER commit, y 8841≈tamaño real en la ventana fork.43.

## Era pre-fork del usuario (2026-10 → 2026-11-29) [I: informes anteriores]
- PROMPT 1–16, T-15.x (aislamiento del fork), T-16.x, PRs #18–#26, tags `archive/*` (ramas archivadas como tags), `pre-fix-build-green-20261031`. CHANGELOG con entradas T-15.1–T-15.10 fechadas 2026-11-29. Resumen; no re-verificado línea a línea.

## Era fork (todo lo siguiente [V: releases/PRs/CHANGELOG/REGISTRO])
- **2026-11-30 00:28 — fork.40** (`72e5d30`): CONSOLIDACIÓN PROMPT 16-C — 13 merges a main (era T-15.x/T-16.x), incluida la revisión del release del workflow T-15.7.
- **2026-11-30 19:55**: merges de los correctivos I1–I9 (#41/#42/#43) + **#21 Fallo F v1** (LongStripFitPolicy, fit-ancho+ventana) + #20 Fallo G, #22 P8, #23 P10, #25 T-C, #26 T-D (lote del correctivo).
- **2026-11-30 20:16 — fork.41** (`1888789`): fix v1 del Fallo F + tren del visor. (Sin entrada propia en CHANGELOG; la entrada de fork.42 la cita: «fallo F persistente en fork.41».)
- **2026-12-01 17:50 — fork.42** (`251b7cf`): PR #45 (9 commits) — Fallo F ciclo 2: ruta real del paginado testeada + techo seguro de spec + degradación visible. Decisiones de usuario: Apache-2.0 (§6.2), merge-commit (§6.3).
- **2026-12-01 22:22 — fork.43** (`b8a989b`): PR #46 — portadas A′ (CoverRefreshPolicy: opción apagada = sin re-descarga).
- **2026-12-02 17:20 — fork.44** (`214866d`): PR #48 (10 commits) — FIX 0 gap entre capítulos (ContinuousGapPolicy) + hardening R1 (ContinuousTileSelectionPolicy) + R2 (ContinuousRestorePolicy). El re-chequeo del usuario reorientó el ciclo: las líneas eran ENTRE CAPÍTULOS (enmienda v2). Fila del Fallo F → Corregido (ronda V3).
- **2026-12-02**: tablero 1→5 ordenado; propuesta Rust SUSPENDIDA → experimento en repo aparte en cola. Diagnóstico ambiental de lentitud: RAM (decisiones de dispositivo del usuario: caché HyperOS OFF por A/B ZRAM 4.48→2.62 GB, PowerKeeper ON).
- **2026-12-03 00:14–00:26 — fork.45** (`b5306ce`): **(corr. v2: ya no [I])** traspaso tramo 1 — merges de #47 (docs exploración) + #49 (A1 atajos) + #50 (A3 trackers por lotes) + #51 (A4 barra), una sola push con el bump (REGISTRO:1913).
- **2026-12-03 02:18–02:31 — fork.46** (`46fecb0`): TABLERO — #52 Fallo D (degradación limpia) · #53 T-15.5 **3/6 policies a fork-core** · #55 Fallo G verificado + fila del dispatch cerrada + **casa: pack pre-corrective borrado con OK del usuario** (REGISTRO:1966-1970) · #56 checker Regla 2 endurecida (#54 v1 cerrada sin merge). Marcador ajustado 12→11 en el mismo commit.
- **2026-12-03 16:38 UTC**: serie roja r2b-red demostrada (run 47150885834: 399/4). Luego serie s1-red (run 47171834189: 404/11).
- **2026-12-03 18:29–18:39 — fork.47** (`9346258`): merge PR #57 — R2b (ancla de carga + prioridad down-first; serie roja previa). Verificado independientemente (sha256/cert).
- **2026-12-03 19:40–19:53 — fork.48** (`13ad254`): merge PR #58 — S1 (observatorio de dimensiones + re-decode proporcional). APK verificado de forma independiente (sha256 = BUILD-INFO, versionCode 48, cert ESTABLE).
- **2026-12-03 ~20:00 UTC**: docs de entrega del merge #58 (CHANGELOG Regla 5 post-corte + tramo REGISTRO + 📲) → HEAD `9d6d82f03`.
- **2026-12-03 20:41 UTC (corte de este paquete)**: auditoría y consolidación del paquete de continuidad en `docs/handoff/` (SIN commit, pendiente de autorización del usuario).
