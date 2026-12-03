# NEXT_SESSION — Cómo retomar el trabajo en una conversación nueva (v2 auditada)
> Corte: 2026-12-03 20:41 UTC, sobre main @ `9d6d82f03` (docs/handoff/ SIN commit — pendiente de
> autorización del usuario para el commit). Estado esperado al abrir; re-validar TODO con el working copy.

## Orden de arranque (no saltar pasos)
1. Leer en orden: `docs/handoff/PROJECT_STATE.md` → `OPEN_ISSUES.md` → `DECISION_LOG.md` → `HISTORY.md` → `WORKFLOW.md`. Este fichero al final.
2. RE-VALIDAR con el working copy (la memoria — incluso este paquete — no es fuente):
   - `git status` + `git log --oneline -5`: ¿main sigue en `9d6d82f03` o llegó algo nuevo? ¿Autorizaron el commit de `docs/handoff/`?
   - `docs/ESTADO.md` marcador `open-issues` ↔ conteo de filas abiertas de `docs/PROBLEMAS.md` (al corte: **12 = 12**).
   - `tail docs/REGISTRO.md` (últimos tramos: tablero → R2b → S1 → auditoría).
   - PRs abiertas (al corte: **1 — #44**, vestigio de la compactación) + ¿existe ya `kayb28/mihonfix-rs`? (al corte: NO).
   - Releases: ¿sigue `v0.21.3-fork.48` siendo Latest? (al corte: sí, APK sha256 `f11de365…d8d665c`).
3. Preguntar al usuario PRIMERO: resultados de **V5+5b (R2b)** y **V6/6b (S1)** sobre fork.48 — una sola sesión de uso diario cierra ambas filas. Si V6 aún comprime: `adb logcat | grep "page 2:"` (los 3 valores del observatorio deciden la causa raíz).
4. Solo después: decidir la cola con el usuario (tramo 2 A5 vs menú A6–A14 vs experimento Rust) y, si procede, qué hacer con la PR #44 vestigial y con los textos de filas estancados de PROBLEMAS.md (ver OPEN_ISSUES §D — corregir solo con orden).

## Hilos abiertos conocidos (detalle en OPEN_ISSUES.md)
- V5+5b (R2b) y V6/6b (S1) pendientes de uso diario — fork.48 es la build.
- Rondas A1/A3/A4, portadas y T-15.9 sin veredicto registrado; reparador (2 filas).
- T-15.5: 3/6 migradas, 3 escaladas (ADR-001) — encargo aparte si el usuario lo pide.
- Tramo 2 (A5) a decidir; menú A6–A14 sin priorizar; experimento Rust/keiyoushi en cola (repo sin crear); rotación del token en manos del usuario.

## Reglas de oro del proyecto (resumen ejecutivo)
- Todo en el repo; append-only; snapshots congelados; CHANGELOG Regla 5 (post-corte desde fork.48: sin run ids ni shas completos, ancla a REGISTRO).
- Un push = un versionCode + release; bump + marcadores `build-state` en el MISMO commit (Regla 1).
- PR sin merge hasta orden expresa del usuario; merge-commit (§5.9) conservando commits.
- REGLA DURA: nada empeora lo ganado en el visor; `evidence/*` nunca se mergea.
- Las decisiones son del usuario; los cierres de filas, de su uso diario.
- Incertidumbres: etiquetar [V]/[I]/[N] con fuente. No rellenar huecos; no convertir repeticiones en verificaciones.
- Fechas: UTC de GitHub como verdad; el sello de las órdenes es fecha local del usuario — registrar ambas cuando importe.
