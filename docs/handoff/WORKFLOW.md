# WORKFLOW — Metodología y responsabilidades (v2 auditada)
> Corte: 2026-12-03 20:41 UTC. Cambios vs paquete v1 marcados **(corr. v2)**. Los roles y las prácticas
> conversacionales son [I] (memoria de sesión); lo contrastable con el repo es [V] y así se etiqueta.

## Reparto de roles (consolidado por la práctica) [I]
- **Usuario**: dueño del producto. Toma TODAS las decisiones (alcance, prioridades, merges, cierres). Evalúa en SU dispositivo (POCO F6, 8 GB RAM, sensible a memoria) por USO DIARIO [V: filas «cierre por uso diario»]. Lee en español; fuentes principales en español (MHScans, ImperioManhwa embebidas; Manga Crab, LectorTaurus externas) [I].
- **MiMo (analista/revisor externo)**: redacta órdenes para GLM con el usuario, revisa informes, VERIFICA contra fuentes por red (raw.githubusercontent.com, PRs/releases; truncado a 8 KB por página — limitación de SU herramienta, no del repo), caza incoherencias, traduce a producto. Sin acceso a disco/git. [I]
- **GLM (agente ejecutor)**: working copy, git, Gradle, tests JVM, ktlint, CI, releases (workflow T-15.7). Escribe código, informes con anclas archivo:línea, docs append-only. [V: práctica del repo]

## Cómo se redactan las órdenes a GLM (plantilla que funciona) [V: coincide con las órdenes reales]
1. Cabecera: título + firma `[USUARIO | fecha UTC | alcance]`. El sello usa la fecha LOCAL del usuario (una ejecución 2026-12-03 UTC puede ir sellada 2026-12-04) — registrar ambas cuando importe.
2. §0 reporte del usuario SIN interpretar · §1 diagnóstico (en orden, con anclas, hipótesis declaradas) · §2 fix (rama propia, un cambio por commit, policy pura + tests, serie rojo→verde en `evidence/*` «nunca se mergea») · §3 registro (fila PROBLEMAS + marcador en el MISMO commit, punto de ronda) · §4 entrega (PR SIN MERGE hasta orden; al mergear: merge-commit §5.9 + bump Regla 1 + release §6.5a + CHANGELOG Regla 5 + 📲) · §5 límites (REGLA DURA «no empeorar lo ganado», salvaguardas, sin force-push) · §6 firma.
3. Enmiendas fechadas («ENMIENDA vN») para cambios de alcance a mitad de ciclo.
4. Máximo una pregunta abierta por intercambio; las respuestas del usuario se citan en §0 como repro.

## Qué funciona (práctica probada)
- Verificación externa de cada informe antes del veredicto (shas, tamaños, certs, marcadores). Capturas históricas de MiMo, contrastadas: marcador 11/12 → **ambas cifras eran correctas en su contexto** (rama vs main; hoy 12=12) [V]; «log de S1 inexistente en fork.47» → correcto: el observatorio llegó con fork.48 [V]; nota Manga Crab → existe (REGISTRO:1994) [V]; «61 strings» → [I] no verificado.
- Repro controlada del usuario como instrumento (A/B de RAM, capturas): el usuario mide, MiMo interpreta, veredicto con datos. [I]
- El re-chequeo del usuario puede reorientar ciclos (enmienda v2 del gap): preguntar «¿dónde lo ves exactamente?» antes de cerrar diagnósticos de UI. [V: caso fork.44]
- Cerrar filas por uso diario > rondas formales. [V: filas]
- Merge rápido de fixes verdes (no dejar ramas madurar — riesgo de conflicto: la PR #58 llegó «dirty» por el movimiento de main). [V: caso #57/#58]
- Redactar TODO en el repo (informes, REGISTRO, órdenes firmadas): la memoria de sesión se pierde, el repo no. [V]
- **(corr. v2)** Herramientas: distinguir los scripts DEL REPO (`scripts/`: checker, verify_apk_signature, verify_build_output, check_ci_estado, archive_branch) de los del ENTORNO DEL AGENTE (bump_*/docs_*/merge_*/fetch_*, gh_api.sh, gitfix.sh, resolver_append.py, verify_release_apk.py) — el paquete v1 los mezclaba.

## Qué evitar (errores reales)
- `git commit` sin revisar qué se stagea (T-15.2: mezcla de ramas). [I: pre-compresión]
- Dejar ktlint/spotless al final (fix-ups de formato): formatear ANTES de abrir PR. [V: ocurrió en las ramas s1/r2b/t15-5]
- Fixtures sintéticos sin validar contra el caso real (S1: dos fixtures «no eran lo que decían ser» — el parser estaba bien). El JPEG real del usuario es el fixture definitivo de las tiras extremas. [V: commits de fix-up de la rama s1]
- Builds intermedias «a ver si» — solo se entrega lo verificado. [V]
- Mezclar alcances en un encargo (el tablero se partió por oleadas por eso). [I]
- Asumir la secuencia cuando la orden y un consejo posterior difieren (caso #57/S1): reconfirmar. [V desenlace; I cita]

## Criterios técnicos del usuario (conservar)
- REGLA DURA del visor: fit-ancho+ventana (F) nunca se empeora; gap respeta el ajuste del usuario (default 0); restore guarda la posición real. [V]
- Honestidad ante los límites: [NO VERIFICADO AQUÍ] > inventar. Un vacío documentado vale más que una reconstrucción inventada. [V: práctica del repo]
- Anti-ban y buen vecindario con las fuentes (pacing/backoff en trackers; el usuario odia las ráfagas). [V: diseño A3]
- Preferencia: decisiones con evidencia medible (kill criteria, A/B, métricas). [I]
- Idioma de trabajo: español. Límites: credenciales nunca a disco ni reveladas; sin force-push. [V]
