# OPEN_ISSUES — Pendientes e incertidumbres (v2 auditada)
> Corte: 2026-12-03 20:41 UTC, sobre main @ `9d6d82f03`. Fuente de verdad de filas/marcador: `docs/PROBLEMAS.md` (marcador `open-issues: 12` = 12 filas abiertas, checker SIN ERRORES). [V]/[I]/[N] como en PROJECT_STATE.md.

## A. Validaciones de dispositivo pendientes (cierre por uso diario del usuario) [V: filas]
- **V5+5b (R2b, sobre fork.48)**: capítulo a mitad → salir de la app → volver → primer desliz sin salto; la posición no se pierde. Cierra la fila R2b.
- **V6/6b (S1, sobre fork.48)**: cap. 373 de «Subiendo de Nivel 10.000 años» legible SIN comprimir en ambos modos del EXPERIMENTAL; páginas normales bit a bit. Si aún comprime: `adb logcat | grep "page 2:"` — los 3 valores del observatorio (reales del archivo vs informadas por el decoder vs usadas por la colocación) deciden la causa raíz. Cierra la fila S1 o abre la causa.
- **Rondas A1/A3/A4 (traspaso tramo 1, en la app desde fork.45)**: atajos del launcher · refresco de trackers (con/sin conexión, sin ráfagas) · barra del lector en los 3 visores. Sin veredicto registrado; las filas siguen abiertas («cierre por uso diario»).
- **Ronda PORTADAS (P1/P2/P3)**: la fila sigue ABIERTA a validación en dispositivo; la ronda de VALIDACION_DISPOSITIVO no tiene resultado registrado [V]. El «usuario confirmó el fix / quedó fusionable» del paquete v1 es de conversación [I] — el repo no registra ese OK.
- **T-15.9 (pantalla de diagnóstico)**: fila abierta — verificada por CI/tests, NO validada en el teléfono [V: fila — omitida en el paquete v1].
- **Reparador (2 filas abiertas)**: rutas WebView (sección W1/W2 de VALIDACION marcada «VALIDADOS POR USO REAL», pero la fila sigue abierta) y pasada en calma (cierre previsto con validación P7/W4) [V: filas + secciones].

## B. Colas de trabajo (decisión del usuario)
- Tramo 2 = A5 edición de metadatos/portada por manga (Yokai custom_manga_info.sq + relink). Decisión pendiente: empezar o esperar [I].
- Menú de adopción restante: A6–A14 (agrupaciones, hoja de capítulos, recents, doble página, merge de fuentes, updater in-app [vacuna contra el Fallo C], sync multi-dispositivo [MiMo: no por ahora]) [I: informe exploración].
- Experimento Rust (`kayb28/mihonfix-rs`): charter con alcance motor+CLI, WASM como futuro (modelo Aidoku), keiyoushi (Apache-2.0) como referencia de fuentes ES, techo 5 fuentes. **El repo NO existe aún (GET 404)** — el experimento no ha arrancado [V].
- GeckoView como motor secundario: evaluación CONDICIONADA a que la medición diga que el cuello es el fallback de red (no RAM). Hoy: sin evidencia de necesidad [I].

## C. Incertidumbres RESUELTAS por esta auditoría (antes [N] en el paquete v1)
1. Marcador `open-issues` y filas: **12 = 12 abiertas** (reparador ×2, D, S1, G, T-15.5, T-15.9, portadas, R2b, A1, A3, A4) [V].
2. PRs abiertas: **1 — #44** (compactación, vestigio behind 117; el sistema compactado ya vive en main) [V: API].
3. `kayb28/mihonfix-rs`: NO existe [V: GET 404].
4. Fallo G: verificado ÍNTEGRO (informe con anclas), fila abierta a uso diario; traspaso A1/A3/A4 y portadas: en la app (fork.43/fork.45) con filas abiertas a validación; T-15.5: 3/6 migradas, 3 escaladas (ADR-001) [V: filas + PRs].
5. Rotación del token: **sigue [N]** — checklist entregado al usuario (REGISTRO:1994), sin constancia; NO verificar ni tocar.
6. HEAD de main: `9d6d82f03`; commits del 2026-12-03 listados en REGISTRO (traspaso 00:14–00:26 → tablero 02:18–02:31 → casa 02:18 → R2b 18:29–18:39 → S1 19:40–19:53 → docs 20:0x) [V: git log + REGISTRO].
7. Asignación fork.45 = traspaso tramo 1 (#47/#49/#50/#51): confirmada [V: CHANGELOG «TRASPASO tramo 1» + PRs + REGISTRO:1913].
8. Fechas: GitHub UTC = verdad; los sellos «2026-12-04» de las órdenes son la fecha local del usuario (las releases 47/48 son Dec 3 UTC). Las entradas de CHANGELOG se fechan con el sello de la orden, no con el UTC del merge — convención, no error [V: releases vs CHANGELOG].
9. Pre-compresión (FallbackUsageTracker, aviso del motor secundario por diseño, capstone/ca.mpreg, «61 strings», «1 fallo» de Manga Crab): no re-verificados — si importan para un diagnóstico, verificar primero. La nota Manga Crab SÍ existe (REGISTRO:1994) [V la nota; I el resto].

## D. Deudas conocidas + hallazgos de la auditoría (repo-internos, NO corregidos — fuera de alcance)
- Ronda intra-tira no se guarda en el paginado (reentra al tope de la página) — limitación documentada en el informe R1/R2, sin fila [V: informe].
- ktlint/spotless llega tarde en los ciclos (fix-ups de formato por 3er ciclo) — práctica recomendada: spotless ANTES de abrir PR [V: historia de las ramas].
- **Textos de filas estancados en `docs/PROBLEMAS.md`**: D (línea 15), S1 (18), portadas (29), R2b (32), A1 (35), A3 (37), A4 (39) dicen «PR (sin merge)…» aunque YA están mergeadas (fork.43/45/46/47/48); T-15.5 (21) mantiene estado «bloqueada por Enmienda A» pese a su nota DESBLOQUEADA posterior. El ESTADO (Abierto) es correcto — el detalle desactualizado no. Corregir solo con orden (append/update con registro), no en una auditoría.
- **Títulos/«Build:» de VALIDACION_DISPOSITIVO** con «(PR sin merge)» igualmente estancados (secciones A1/A3/A4).
- **PR #44 abierta vestigial**: decidir cerrarla sin merge (o mergearla nada) cuando el usuario lo ordene — no tocar sin orden.
- Regla 2 del checker: endurecida (tablero §4); vigilar su robustez [V].
