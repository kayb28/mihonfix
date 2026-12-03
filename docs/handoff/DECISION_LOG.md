# DECISION_LOG — Decisiones, motivos y alternativas (v2 auditada)
> Corte: 2026-12-03 20:41 UTC, sobre main @ `9d6d82f03`. [V] verificado en repo · [I] de conversación/orden · [N] no reconstruible.
> Cambios respecto al paquete v1 marcados como **(corr. v2)**; evidencia en `AUDITORIA_INFORME.md`.

## Decisiones estructurales del proyecto
1. **Licencia Apache-2.0 del fork** (2026-12-01, orden §6.2) — el banner decía AGPL-3.0, falso (upstream Apache-2.0, correctivo I3). Alternativa (b) relicenciar a AGPL: descartada. [V: fila de PROBLEMAS + AGENTS.md]
2. **Merge-commit como estrategia por defecto** (2026-12-01, orden §6.3) — un merge por PR, conservando commits; sin squash/cherry-pick salvo orden expresa. [V: AGENTS.md §5.9 (regla 9 de «Reglas obligatorias»)]
3. **Sistema documental compactado**: append-only (REGISTRO/CHANGELOG), snapshots congelados (informes), Regla 1 (bump versionCode + marcadores `build-state` en el MISMO commit), §6.5a «un push a main = un versionCode + release». **(corr. v2)** Regla 5 del CHANGELOG: el formato «post-corte» (sin run ids ni shas completos, cita su tag, ancla al tramo de REGISTRO) rige desde la entrada de fork.48; la de fork.47 aún cita el run de su serie roja (`47150885834`) — evolución, no contradicción. [V: CHANGELOG:13 + orden «merge #58» §5]
4. **Cierre de filas por USO DIARIO del usuario** (2026-12-02, inventario del tablero): las rondas formales se reemplazan por validación en uso; hoy todas las filas vivas dicen «cierre por uso diario». [V: filas de PROBLEMAS; motivo: preferencia del usuario, I: conversación]
5. **Propuesta modular políglota (Rust): SUSPENDIDA** (2026-12-02) — revivida como EXPERIMENTO en repo aparte (`mihonfix-rs`), en cola, con keiyoushi/extensions-source (Apache-2.0) como referencia para fuentes ES. **(corr. v2)** El repo NO existe todavía (GET 404): el experimento no ha arrancado. Techo propuesto: 5 fuentes ES [I]. [V: no-existencia]
6. **No empeorar lo ganado (REGLA DURA)**: cada fix del visor exige que las policies y tests previos sigan intactos (F, V1, V2, V3/V4, R2b…). Nació del Fallo F/R1/R2. [V: órdenes + filas]

## Ciclos del visor (la línea caliente del proyecto)
7. **Fallo F** (fork.41/#21 → fork.42/#45): tiras 800×50000 a fit-ancho+ventana con LongStripFitPolicy; el ciclo 2 testeó la ruta real del paginado. [V: CHANGELOG + PRs]
8. **Portadas A′** (fork.43, PR #46): CoverRefreshPolicy — opción apagada = sin re-descarga. Origen: investigación de portadas del era-Tachiyomi (J2K/Yokai). [V: PR; origen: I]
9. **R1/R2 + enmienda v2** (fork.44, PR #48): el re-chequeo del usuario descubrió que las «líneas negras» eran ENTRE CAPÍTULOS → FIX 0 ContinuousGapPolicy (prioridad 0), R1 hardening (ContinuousTileSelectionPolicy), R2 real (ContinuousRestorePolicy). Lección: preguntar «¿dónde lo ves exactamente?» antes de cerrar diagnósticos de UI. [V: PR #48 + CHANGELOG]
10. **R2b** (fork.47, PR #57): teoría del usuario confirmada — placeholder 0.7 → aspecto real de tira; el PRIMER DESLIZ cancelaba el ancla; recarga down-first = empujón. FIX A (ContinuousLoadingAnchorPolicy) + FIX B (ContinuousLoadOrderPolicy, down-first estricto). [V: PR #57 + informe]
11. **S1** (fork.48, PR #58): «páginas largas siguen comprimiéndose» — repro cap. 373, JPEG 800×49740, HQ/stock BIEN. Bisect limpio → caso NO cubierto (no regresión): divergencia runtime-only entre lo que el archivo dice y lo que el decode entrega. Fix = observatorio (`ImageHeaderDimensionsPolicy`, 3 valores en logcat) + degradación proporcional (`FrameDecodeTrustPolicy`, re-decode con sampleSize: legible-baja, jamás comprimida). **La causa raíz la decidirá el log de V6 en el dispositivo.** [V: PR #58 + informe]
12. **Fila F cerrada como Corregido** (V3/fork.44) con la familia heredada por la fila S1 — no se reabren filas; las regresiones/casos nuevos viven en filas nuevas. [V: filas]

## Tablero 1→5 (2026-12-02 en orden, ejecutado 2026-12-03 02:18–02:31 UTC, fork.46) [V]
13. Fallo D → degradación limpia (PR #52; ruta (b) aplazada al rebase v0.21.4).
14. T-15.5 → **(corr. v2)** migración PARCIAL **3/6** con tests VERBATIM (PR #53); las otras 3 (LibraryUpdateScope, MigrationGuardPolicy, DomainOverrideStore) escaladas por puerto mayor, propuesta en ADR-001; fila ABIERTA (desbloqueada por Enmienda A tras el tren de merges #20–#26).
15. Checker Regla 2 endurecida (PR #56; la #54 fue la v1, cerrada sin merge).
16. Fallo G → **(corr. v2)** verificado ÍNTEGRO (nada que restaurar; informe con anclas G1/G2); fila abierta a uso diario del usuario.
17. Casa → pack pre-corrective (espejo + tag + bundle) BORRADO con OK explícito del usuario y registro (REGISTRO:1966-1970). **(corr. v2)** Quedan fuera del OK literal: `backups/tips-refs-precorrective-20261130.txt` y `backups/mihonfix-mirror.git`. Checklist de rotación del token entregado al usuario; **sin constancia de rotación** [N].

## Desacuerdos MiMo vs ejecución de GLM
18. **Secuencia R2b/S1** (2026-12-04 por sello): la orden del usuario mantenía «#57 EN ESPERA hasta S1» — el FIX de S1 se hizo primero (rama + serie roja + informe), y los MERGES llegaron por orden posterior: primero #57 (fork.47) y después #58 (fork.48). Desenlace benigno (ambos mergeados). La cita «EN ESPERA» es de la orden, no del REGISTRO [I: orden]; la secuencia real es [V: merges + releases]. Lección: reconfirmar la secuencia cuando la orden supere a un consejo posterior.
19. **`git commit` sin `-a`** (T-15.2, pre-compresión): mezcla/sobrescritura de una rama vieja. Lección: un cambio por commit, siempre revisar qué se stagea. [I: pre-compresión]
20. **Marcador open-issues «11 vs 12» — RESUELTO (corr. v2)**: el «11» del tramo del fix S1 (REGISTRO:2040: «marcador queda en 11», sin cambio neto F−1/S1+1) era el conteo DESDE LA RAMA cuando main tenía 11 abiertas (pre-merge #57). Tras el merge #57 (12 abiertas), el merge #58 dejó 12−F+S1 = **12**. Hoy: marcador 12 = 12 filas abiertas, checker SIN ERRORES. [V: ESTADO.md:293 + conteo de filas]

## Decisiones del dispositivo (usuario) [I: conversación, sin registro en repo]
21. **Optimización del caché de HyperOS: APAGADA** — A/B propio (ZRAM 4.48→2.62 GB al apagarla); mecanismo oficial inexistente; hipótesis comunitaria sin IE.
22. **Power Keeper: ENCENDIDO** (con excepciones por app si hace falta).
23. **Memoria expandida: apagada** (ZRAM basta). Contexto: POCO F6 8 GB sensible a RAM; la «lentitud general» fue ambiental (WebLibre con pestañas vivas), sin código.
