# INFORME_CORRECTIVO.md — correctivo de inconsistencias del proceso (PROMPT CORRECTIVO, 2026-11-30 UTC)

> **SNAPSHOT CONGELADO** (compactación documental, orden del usuario 2026-12-02): este
> informe se publicó una vez y NO se actualiza. Correcciones: nota fechada nueva al final
> (append-only) o informe v2 nuevo. Novedades y estado vigente: `docs/REGISTRO.md`.


> **Encargo:** PROMPT CORRECTIVO del usuario (archivo subido el 2026-11-30). Por cada inconsistencia I1–I15:
> **(A)** confirmarla con datos primarios del repo (desconfiando del propio prompt), **(B)** clasificar su
> intencionalidad con cita textual, **(C)** desarrollar solución propia ANTES de leer la propuesta, **(D)** comparar
> ambas, **(E)** ejecutar solo lo que supera A–D, respetando salvaguardas (§2) y prohibiciones (§6).
> **Ramas:** `correctivo/error-material` (PR #41: I3, I4, I6 + nota de alcance de I2) · `correctivo/proceso`
> (PR #42: I2, I7, I8, I14, I15) · `correctivo/informe` (esta rama: I1, I5, I9, I10, I11, I12, I13 + este informe).
> **Sesión de agente GLM.** Salvaguardas: §1. Metodología: §2. Tabla resumen: §3. Detalle: §4. Ejecución: §5.
> Decisiones para el usuario: §6. Abiertos conocidos: §7. Tips de ramas: §8 (apéndice).
>
> 📲 **BUILD PARA INSTALAR: Ninguna — encargo sin build nueva.** Correctivo 100 % documental (+ una herramienta de
> verificación en `scripts/`, sin código de app): la instalable vigente sigue siendo la de `main` —
> `INSTALAR-df543f903…` (`MihonFix-0.21.3-build-df543f9-20261130-0159-arm64.apk`, run 46338078873).

## 1. Salvaguardas (estado original congelado — §2 del encargo)

| Salvaguarda | Detalle | Verificación |
|---|---|---|
| Bundle completo | `mihonfix-precorrective-20261130.bundle` (creado con `--all` desde clon espejo, FUERA del repo, en `backups/` del workspace) — 83.705.403 bytes, sha256 `3ecb59590cb1beb6aa7be9f5aa10f3ead4124d4b23428bc5f518e43539451c0e` | `sha256sum`, 2026-11-30 16:18 UTC |
| Espejo privado | `kayb28/mihonfix-backup-precorrective` (creado 2026-11-30): **49 ramas + 17 tags** (66 refs del corte) pusheadas (`refs/heads/*` + `refs/tags/*`) | `ls-remote` de origin vs API del espejo: idénticas (49/49 ramas, 17/17 tags) |
| Tag ancla | `pre-corrective-20261130` (anotado) en la punta de `main` `c94c5c71b4`, **pusheada a origin** — no dispara ningún workflow (`release.yml` solo tags `v*`; los demás workflows no escuchan tags) | `git ls-remote origin pre-corrective*`; triggers leídos en los 4 workflows |
| Tips de cada rama | Inventario completo del corte en §8 (49 ramas) + 17 tags; también en `backups/tips-refs-precorrective-20261130.txt` del workspace | `for-each-ref` del espejo, 2026-11-30 |

**Rollback (≤ 2 pasos, en cualquier momento):** (1) `git clone mihonfix-precorrective-20261130.bundle <dir>`
— o `git fetch <bundle> 'refs/heads/*:refs/origin-backup/*'` sobre un clon existente; (2) si hubiera que
restituir en origin, push desde el espejo privado. **El correctivo no necesita rollback estructural**: ninguna
rama propia toca `main`; las tres `correctivo/*` se descartan solas si no se mergean. El bundle, el espejo y el tag
NO se borran hasta el OK explícito del usuario (§8 del encargo).

## 2. Metodología (Paso A–E) y fuentes

- **Fuentes primarias:** clon completo de `kayb28/mihonfix` (no superficial: permite auditar shas con
  `git cat-file -e`); API de GitHub autenticada (`/pulls`, `/actions/runs`, `/issues`, `/user`) con el token del
  usuario leído en runtime del archivo subido (nunca en disco del repo); `git log -p`/`git show` de los commits
  citados; lectura íntegra de `AGENTS.md`, `docs/PROBLEMAS.md`, `docs/CHAT_EQUIPO.md`, `docs/REGISTRO.md`
  (convenciones + cola), `docs/ESTADO.md`, workflows y de los documentos citados por cada inconsistencia.
- **Verificación por inconsistencia:** evidencia citada con archivo:línea / commit / run id. Nada estimado.
- **Criterio de ejecución (Paso E):** solo cambios documentales + una herramienta en `scripts/`; cero código de
  app; cero workflows; cero PRs #20–#26; cero `evidence/*`; cero reescritura de historia; cero credenciales.
- **Herramienta de verificación (I15, creada por este encargo):** `scripts/check_ci_estado.py` (rama
  `correctivo/proceso`) — PRs abiertos, runs por rama/sha y checks de un PR contra la API autenticada; token solo
  del entorno (`GITHUB_TOKEN`/`GH_TOKEN`). Usada en vivo durante este correctivo.

## 3. Tabla resumen (formato exigido por §8 del encargo)

| ID | Paso A (confirmación + evidencia) | Paso B (intencionalidad + cita) | Mi solución (Paso C) | Solución del encargo (§5) | Comparación | Solución elegida | Commits | Estado |
|---|---|---|---|---|---|---|---|---|
| I1 | **CONFIRMADA** — 2 filas F4 abiertas en PROBLEMAS.md; PR #1 mergeado 17/11; checklist W1/W2/W4 existía solo en el informe de la rama P7 | INTENCIONAL-ACEPTADA-RIESGO — «Cierre: solo con prueba en dispositivo» | Checklist replegada como Ronda 3 sobre la build vigente + pedido explícito; nada marcado verificado | Mantener abierto + checklist + pedido; sin fix de código | Encargo VÁLIDA; la mía ancla la checklist a la build vigente (la de P7 está superada) | Mi solución (subsume la del encargo) | `c6800d35` (C) | Filas ABIERTAS; decisión → §6.1 |
| I2 | **CONFIRMADA** — AGENTS.md §2 «kotlinc 2.4.21» vs INFORME_VISOR «2.0.21»; harness fuera del repo (script inexistente ya); no compila el interceptor | DERIVA-DE-PROCESO — workspace efímero citado como estable; dato de sesión generalizado | AGENTS §2/§4 reescritos (efímero, por-sesión, sin versión «real»); nota de alcance en el informe; no portar (perdido) | Unificar a «la versión real» + portar harness a scripts/ + alcances en informes | Encargo **INCOMPLETA** — no existe una versión real única (una por sesión) y el harness se perdió con el sandbox; la parte de alcances VÁLIDA | Mi solución + su parte de alcances | `de651e7b` (B) + `1e6a03e` (A) | EJECUTADA |
| I3 | **CONFIRMADA** — README:31 «conserva su licencia AGPL-3.0» vs LICENSE raíz y README de upstream (Apache-2.0) | ERROR-MATERIAL — contradicción factual interna; sin decisión de licencia documentada | Corregir SOLO lo afirmado sobre upstream + fila de decisión pendiente (sin placeholder) | Ídem + constancia en PROBLEMAS | Encargo VÁLIDA — coincidente | La común (ejecutada) | `004c953` (A) + `3c5ce7a` (C) | README EJECUTADO; decisión → §6.2 |
| I4 | **CONFIRMADA** — README:1,:24 `kayb28/mihonfixfix`; introducido por `de705a950` (R3/PR #16) | ERROR-MATERIAL | Fix de 2 palabras + pass de grep (0) | Ídem | Encargo VÁLIDA | La común | `0412d357` (A) | EJECUTADA |
| I5 | **CONFIRMADA como YA-CORREGIDA** — docs vivos ya dicen 40 (grep «hoy 39» → 0); Gradle:40; checker `--check` SIN ERRORES; fix en PR #27 (`5f9949c86`, `4c2ed7664`) | YA-CORREGIDA — PR #27 (H1/H4) + T-15.2 (Reglas 1–3 cubren exactamente el caso) | Verificar y dejar constancia (sin fila que cerrar: PROBLEMAS no tiene fila H5/H6) | Verificar cobertura del checker; clasificar y cerrar con commit de verificación | Encargo VÁLIDA — «commit de verificación» = esta entrada + este informe | La común | verificación (sin commit de código) | CERRADA (verificada) |
| I6 | **CONFIRMADA** — 13 líneas con URLs pre-rename en 4 docs (3 informes + CHANGELOG); redirect 301 verificado (funcionan, no canónicas) | DERIVA-DE-PROCESO — rename R2 sin pasar por docs históricos | Notas de rename al final de los 3 informes (append-only); CHANGELOG no se toca (convención solo-builds) — cubierto por fila de ESTADO | Actualizar URLs a mihonfix; históricos con nota | Encargo **INCOMPLETA** — chocaría con el append-only de INFORME_*/CHANGELOG y las URLs no están rotas (301); su intención (constancia) VÁLIDA | Mía (notas append) + su intención | `e834330` (A) + fila ESTADO `16f7b1c` (C) | EJECUTADA |
| I7 | **CONFIRMADA** — commits firmados `kayb28` son sesiones de agente (C3 en HISTORIA; tabla de identidades; PROMPT 15/16 también) | DERIVA-DE-PROCESO — anotado solo para el 24/11 | Nota de atribución en AGENTS.md §6 apuntando a HISTORIA como referencia; historia intacta | Verificar notas de autoría; añadir nota en AGENTS si falta | Encargo VÁLIDA — coincide con lo ejecutado | La común | `43b881a7` (B) | EJECUTADA |
| I8 | **CONFIRMADA** — `3dda04b10` (informe T-REB colado en PR #15), `0553e9a4e` (wiring T-E colado en PR #18), `*/` duplicado en 2 PRs (`7aa0a8200`, `4163e7da8`) | DERIVA-DE-PROCESO — «un cambio por commit» (§5.1) existía pero sin verificación pre-commit | Regla §5.7 (git status + diff --name-only vs mensaje) + renumerar la colisión de §5; check de CI descartado con porqué | Regla en AGENTS §5 + check opcional de CI (evaluar) | Encargo VÁLIDA (regla); su check de CI evaluado y descartado | Mía (regla + renumeración; sin check de CI) | `35544b0` + `3f9e73e` (B) | EJECUTADA |
| I9 | **CONFIRMADA** — cherry-pick (PR #3 cerrado sin merge → #7), squash `c8d2f52` (C1), merge-commit explícito (T6/M1–M4/#39); auditoría de 57 builds como coste | DERIVA-DE-PROCESO — POLITICA_MERGES quedó PROPUESTA (T-15.8, no aplicada) | Fila de decisión pendiente + recomendación (§6.3); nada aplicado | Adoptar la política o alternativa; decisión del usuario | Encargo VÁLIDA — coincide (proponer, no aplicar) | La común | fila `07b693d` (C) | DECISIÓN → §6.3 |
| I10 | **CONFIRMADA** — ADR-001 (mapa de colisiones policies↔PRs) + REGISTRO 30/11: colisión futura #22↔post-#39 anotada en el merge de #39 | INTENCIONAL-ACEPTADA-RIESGO — «La rama del piloto queda ABIERTA hasta que #22 se fusione (orden Enmienda A)» | Plan de resolución elaborado (§6.4); PRs #20–#26 intactos | Elaborar el plan para cuando el usuario libere la secuencia | Encargo VÁLIDA — coincide | La común | sin commits (plan en §6.4) | PLAN LISTO → §6.4 |
| I11 | **CONFIRMADA (histórico) y YA-CORREGIDA (hoy)** — Ajuste D cableado (`needs: checks`), paths-ignore, INSTALAR-/NO-INSTALAR-, unminified solo main; fila «INSTALAR-* pre-#31» CERRADA con #31 | YA-CORREGIDA — Ajuste D (CHAT_EQUIPO 29/11) + T-15.3 + T-15.6 | Verificación + citar dónde vive la lección (AGENTS §2 Ajuste D + §5.4); sin fila nueva (no está abierto) | Clasificar lo corregido y cerrar; documentar la lección en PROBLEMAS como procedimiento | Encargo MEJOR en intención, **INCOMPLETA** en ubicación — PROBLEMAS es la tabla de abiertos; la lección ya vive codificada en AGENTS §2/§5.4 | Mía (verificar + citar, sin fila redundante) | verificación (sin commit) | VERIFICADA/CERRADA |
| I12 | **CONFIRMADA** — fila abierta «Release por merge: tag derivado del versionCode congelado»; `publish_release` solo en main/release-test; guard idempotente (T-16.3) saltó la publicación en #32/#35/#38/#39 | INTENCIONAL-ACEPTADA-RIESGO — «Decisión pendiente: si el usuario quiere release por CADA merge…» | 3 opciones con pros/contras (§6.5); decide el usuario | Preparar 2–3 opciones con pros/contras | Encargo VÁLIDA — coincide | La común | sin commits (fila ya existía) | DECISIÓN → §6.5 |
| I13 | **CONFIRMADA (las reconstrucciones existieron) y YA documentadas correctamente** — cabecera del índice («Reconstruido el 2026-11-17…») + «Nota de reconstrucción (2026-11-26)» (18–25/11) + CHANGELOG:182 (PR #8) | DERIVA-DE-PROCESO, corregida por la vía correcta (nota) | Sin acción retroactiva; verificación de que ambas reconstrucciones están marcadas (lo están) | Sin acción retroactiva; verificar las notas | Encargo VÁLIDA — coincidente | La común | sin commits | VERIFICADA, sin acción |
| I14 | **CONFIRMADA** — 3 convenciones de encabezado; entrada P7 duplicada (líneas 94 con H1 y 125); zona del rename al final tras los enlaces de upstream; cabecera promete KaC/SemVer con versionName fijo | DERIVA-DE-PROCESO — append-only sin regla de formato para entradas nuevas | Regla §5.8 solo para entradas FUTURAS; pasado intacto | Homogeneizar SOLO encabezados futuros (regla en AGENTS) | Encargo VÁLIDA — coincide | La común | `f6b2ae2` (B) | EJECUTADA |
| I15 | **CONFIRMADA** — REGISTRO 29/11: «No verificado… API de GitHub rate-limited sin autenticación»; scripts efímeros del workspace citados en AGENTS §6 (inexistentes hoy) | DERIVA-DE-PROCESO — la capacidad de verificación dependía de credenciales no reproducibles | `scripts/check_ci_estado.py` (repo; token del entorno) + AGENTS §6 + constancia en ESTADO; testeado en vivo | Script con token de entorno + constancia en ESTADO; evaluar si merece | Encargo VÁLIDA — coincide; evaluado: merece (cierra el patrón efímero como T-15.2 cerró el de docs) | La común | `0848d09` (B) + fila ESTADO (C) | EJECUTADA; merge → §6.6 |

## 4. Detalle por inconsistencia (evidencia primaria)

### I1 — Rutas WebView sin validar en dispositivo

- **A. CONFIRMADA.** `docs/PROBLEMAS.md` mantiene dos filas abiertas: «Reparador: rutas WebView sin validar en
  dispositivo» y «Reparador: pasada en calma sin validación en dispositivo», ambas con «Cierre: solo con prueba en
  dispositivo. Cierre previsto con la validación de dispositivo de P7 (W1/W2/W4)». PR #1 mergeado el 17/11 18:16
  UTC (AGENTS.md §4); P7 (PR #14) mergeado el 27/11 con su checklist W1/W2/W4 en
  `docs/INFORME_MOTOR_WEB_REFORZADO.md`. Ninguna fila está cerrada y nada del teléfono del usuario las validó.
- **B. INTENCIONAL-ACEPTADA-RIESGO.** Cita: «Sin validación del usuario, no hay cierre» (AGENTS.md §4) y «Cierre:
  solo con prueba en dispositivo» (filas F4).
- **C. Mi solución:** replegar la checklist W1/W2/W4 como **Ronda 3** de `docs/VALIDACION_DISPOSITIVO.md` sobre la
  build consolidada vigente (`INSTALAR-df543f903…`, que ya incluye PR #1 y P7) — la checklist del informe P7
  apuntaba a la build de la rama P7, superada por 13 merges — con pedido explícito al usuario (§6.1) y sin marcar
  verificado nada. Cualquier bug de código que la ronda destape se escala (§3 Paso E), no se parchea.
- **D. Comparación:** la del encargo es **VÁLIDA** (mantener abierto, checklist, pedido, sin fix de código); la mía
  añade el anclaje a la build vigente. **Elegida:** la mía (subsume la del encargo).
- **E.** Commit `c6800d35` (rama `correctivo/informe`). Filas F4: **siguen ABIERTAS**.

### I2 — Harness fuera del repo y versión de compilador contradictoria

- **A. CONFIRMADA.** `AGENTS.md` §2 citaba «kotlinc 2.4.21» como LA versión del harness;
  `docs/INFORME_VISOR_T1-T7.md:20` cita «kotlinc 2.0.21» para el harness de ESA sesión; `docs/REGISTRO.md`
  (entrada 15:47 de guards de migración) cita «kotlinc 2.4.21 + JUnit console 6.1.3» para otro harness. El script
  citado (`/home/z/my-project/scripts/run_fetchsession_tests.sh`) NO existe en la sesión actual: el workspace del
  agente se recicla entre sesiones (incidente documentado en HISTORIA, fase 5). AGENTS.md admitía que el harness
  no compila `WebViewFetchFallbackInterceptor.kt`.
- **B. DERIVA-DE-PROCESO.** Un dato de sesión (la versión de kotlinc de UN harness efímero) se generalizó a cita
  única y estable; y el paradero del harness se documentó como ruta viva cuando el workspace es efímero.
- **C. Mi solución:** reescribir §2/§4 de AGENTS.md (harness efímero, por-sesión, sin versión «real» única —
  conviven 2.0.21 y 2.4.21 por sesiones distintas; alcance exacto en la entrada que lo citó; CI decide) + nota de
  alcance al final del INFORME_VISOR (el «17.017 aserciones» cubría solo las políticas puras). **No portar** el
  harness a `scripts/`: su fuente se perdió con el reciclaje del sandbox (decir otra cosa sería inventarlo); el
  hueco operativo lo cierra I15 con una herramienta nueva y verificable.
- **D. Comparación:** la del encargo está **INCOMPLETA**: pedía «unificar la cita a la versión real usada por
  CI/harness» — no existe tal versión única (cada sesión tenía la suya, y citar una sería repetir el error) — y
  «portar el harness a scripts/» — imposible (perdido). Su tercera parte (alcance exacto en informes que citen
  «N/N tests») es **VÁLIDA** y está adoptada. **Elegida:** la mía + su parte de alcances.
- **E.** Commits `de651e7b` (rama `correctivo/proceso`) + `1e6a03e` (rama `correctivo/error-material`).

### I3 — Licencia: contradicción factual sobre upstream

- **A. CONFIRMADA.** `README.md` decía: «este fork deriva de Mihon (upstream) y conserva su licencia AGPL-3.0» y
  «v0.21.3 (AGPL-3.0)»; pero el `LICENSE` de la raíz es **Apache 2.0** y el README de upstream incluido a
  continuación declara Apache-2.0 (badge «License: Apache-2.0» + texto completo). Upstream no usa AGPL-3.0.
- **B. ERROR-MATERIAL** (contradicción factual interna del mismo archivo). La licencia del fork NO está decidida
  por el usuario en ningún documento — eso no se corrige, se registra.
- **C. Mi solución:** corregir solo la afirmación sobre upstream (hecho verificable) y dejar la licencia del fork
  como fila abierta de decisión en `docs/PROBLEMAS.md` — sin placeholder en el README: la fila ES el registro de
  la decisión pendiente.
- **D. Comparación:** la del encargo es **VÁLIDA** y coincidente («upstream es Apache-2.0; el fork se publica bajo
  [licencia decidida por el usuario]», fila en PROBLEMAS). **Elegida:** la común.
- **E.** Commits `004c953` (README, rama A) + `3c5ce7a` (fila + marcador, rama C). Decisión: §6.2.

### I4 — Typo `kayb28/mihonfixfix`

- **A. CONFIRMADA.** Dos ocurrencias (README.md:1 y :24). `git show de705a950 -- README.md` las muestra
  introducidas por el propio commit del rename (R3 del T-REB, PR #16, «sin referencias pendientes»).
- **B. ERROR-MATERIAL.**
- **C.** Fix de las 2 líneas + pass de verificación (`grep -rn mihonfixfix` → 0) + también
  `kayb28/mihon/` barrido (→ I6).
- **D.** La del encargo es **VÁLIDA** (fix + pass de grep). **Elegida:** la común.
- **E.** Commit `0412d357` (rama A).

### I5 — Docs con versionCode 39 con Gradle en 40

- **A. CONFIRMADA como YA-CORREGIDA.** El pasado: PR #27 documentó H1 («versionCode (hoy 39)» en AGENTS.md) y H4
  («39» en HISTORIA.md); el rojo del checker sobre main estaba documentado (CHANGELOG, entrada T-15.2). Hoy:
  `grep -rn "hoy 39|versionCode 39"` en los 4 documentos vivos → **0**; `app/build.gradle.kts:40` =
  `versionCode = 40`; `python3 scripts/check_docs_consistency.py --check` → **SIN ERRORES**. Fix: PR #27 (commits
  `5f9949c86` AGENTS + `4c2ed7664` HISTORIA; merge `523a9e0e7f`, verde con las runs del follow-up `37015d821e`
  46312350542/46312350579 tras la cancelación por concurrency).
- **B. YA-CORREGIDA.** Cobertura: las Reglas 1–3 del checker cubren exactamente este caso (la Regla 2 nació de él);
  la Regla 1 añade el marcador `build-state` y la verificación corre en ambos workflows.
- **C. Mi solución:** verificar (arriba) y dejar la constancia en este informe + REGISTRO. No hay fila de
  PROBLEMAS que cerrar (H5/H6 nunca fueron filas abiertas).
- **D.** La del encargo es **VÁLIDA** («si está cubierto, clasificar YA-CORREGIDA y cerrar con commit de
  verificación»); el «commit de verificación» de un encargo sin código es esta entrada. **Elegida:** la común.
- **E.** Sin commits; verificación registrada aquí y en REGISTRO (rama C).

### I6 — URLs pre-rename en documentos

- **A. CONFIRMADA.** 13 líneas con `github.com/kayb28/mihon/…` en 4 documentos: INFORME_VISOR_T1-T7 (3 líneas: 23,
  70, 71), INFORME_MOTOR_WEB_REFORZADO (3: 26, 34, 90), INFORME_REPARADOR_ENLACES_B1-B4 (3: 27, 36, 43) y
  CHANGELOG.md (4: 179, 182, 183, 210). Redirección verificada: `curl -sI
  https://github.com/kayb28/mihon/actions/runs/45496314551` → **HTTP 301** → las URLs funcionan pero no son
  canónicas.
- **B. DERIVA-DE-PROCESO.** El rename (T-REB, PR #16) pasó por README/AGENTS pero no por los docs históricos.
- **C. Mi solución:** nota de rename al final de cada uno de los 3 informes (append-only: la nota declara el
  rename, el 301 y la forma canónica; las URLs se conservan como historia fechada). `CHANGELOG.md` no se toca —
  por convención del repo solo recibe cambios visibles en build (criterio explícito del PR #27) — y sus 4 líneas
  quedan cubiertas por la fila de `docs/ESTADO.md` y este informe.
- **D.** La del encargo está **INCOMPLETA**: «actualizar las URLs» choca con el append-only de INFORME_*/CHANGELOG
  (regla del propio encargo, §3 Paso E) y las URLs no están rotas (301 verificado). Su intención — dejar
  constancia del rename — es **VÁLIDA** y está adoptada por la vía correcta. **Elegida:** la mía.
- **E.** Commit `e834330` (rama A) + fila de ESTADO (rama C).

### I7 — Atribución de commits firmados `kayb28`

- **A. CONFIRMADA.** La tabla «Identidades en el histórico» de `docs/HISTORIA.md` etiqueta las identidades de
  sandbox como de agente; la anotación C3 (24/11) admite que los commits firmados `kayb28` de esa fecha son
  «sesión de agente (GLM)»; el intro de HISTORIA registra que «casi todo el trabajo del fork se hizo con el
  modelo GLM»; los merges de PROMPT 15/16 (29–30/11) también están firmados `kayb28` y son sesiones de agente.
  La nota existía en HISTORIA e INFORME_VISOR (C3), pero AGENTS.md — la guía que todo agente lee primero — no
  decía nada de atribución.
- **B. DERIVA-DE-PROCESO** (identidad de cuenta usada por sesiones de agente, anotado solo puntualmente).
- **C. Mi solución:** no tocar la historia (regla del encargo y sentido común de auditoría); añadir la nota de
  atribución a AGENTS.md §6 apuntando a HISTORIA como referencia de atribución.
- **D.** La del encargo es **VÁLIDA** y coincide con lo ejecutado (verificar notas + añadir la de AGENTS).
  **Elegida:** la común.
- **E.** Commit `43b881a7` (rama B).

### I8 — «Árbol sucio» contaminando commits

- **A. CONFIRMADA.** Con mensajes de commit como evidencia primaria: `3dda04b10` «retirar INFORME_T-REB_RENAME de
  esta rama — pertenece a docs/rebrand-mihonfix» (PR #15), `0553e9a4e` «quitar del commit anterior el wiring T-E
  (pertenecía a fix/fallo-e-textura)» (PR #18), y el `*/` de KDoc duplicado corregido en DOS PRs: `7aa0a8200`
  («El commit E3 dejó un '*/' duplicado al reemplazar la nota de esqueleto») y `4163e7da8` («cerrar el KDoc una
  sola vez en RetryErrorsPolicy»). Patrón recurrente pese a «un cambio por commit» (AGENTS.md §5.1).
- **B. DERIVA-DE-PROCESO** (la regla existía; faltaba la verificación pre-commit).
- **C. Mi solución:** regla operativa nueva (AGENTS.md §5.7): antes de commitear, `git status` limpio y
  `git diff --name-only` contra lo declarado en el mensaje, con los arrastres históricos citados como motivo. El
  check opcional de CI queda descartado con porqué (parseo frágil de mensajes de commit + `.github/workflows/*`
  es superficie sensible). Además: la propia colisión de numeración de §5 (dos reglas «5.») se renumera — era
  un error material que la §5.7 habría heredado confuso.
- **D.** La del encargo es **VÁLIDA** (la regla) y su check opcional quedó «evaluado y descartado» con el porqué.
  **Elegida:** la mía (regla + renumeración; sin check de CI).
- **E.** Commits `35544b0` + `3f9e73e` (rama B).

### I9 — Tres estrategias de integración para trabajo idéntico

- **A. CONFIRMADA.** (1) Cherry-pick: PR #3 cerrado sin merge, su contenido llevado al PR #7 «reúne por cherry-pick
  los bloques de viewer-modes + migration-guards (30 de 31 limpios)» (HISTORIA, fase 6). (2) Squash: `c8d2f52` —
  «fusionada a main como UN commit squashed» (INFORME_VISOR, corrección C1). (3) Merge-commit explícito: T6
  («merge POR COMMIT DE MERGE (sin squash, sin rebase…)») y M1–M4 («Merge a main como merge commit (estilo
  ca86c55)»). El coste: la auditoría forense de **57 builds** para probar «cero pérdidas de código»
  (`docs/INFORME_CONTINUIDAD_APK.md`, PR #24).
- **B. DERIVA-DE-PROCESO.** `docs/POLITICA_MERGES.md` existe como PROPUESTA no aplicada (T-15.8, PR #37:
  «BORRADOR — NO APLICADO… La decisión es del usuario»).
- **C. Mi solución:** nada se aplica; fila de decisión pendiente en PROBLEMAS + recomendación razonada (§6.3).
- **D.** La del encargo es **VÁLIDA** («Es decisión del usuario: propón, no apliques») — coincidente.
  **Elegida:** la común.
- **E.** Fila `07b693d` (rama C). Decisión: §6.3.

### I10 — Colisión futura #22 ↔ #39 (DomainOverride)

- **A. CONFIRMADA.** `docs/ADR-001` mide el mapa de colisiones policies↔PRs abiertos (DomainOverride ↔ **#22**);
  el merge de #39 anotó: «el PR #22 (…) todavía modifica `core/common/.../DomainOverride.kt` sobre el árbol
  viejo: cuando el usuario ordene su merge, #22 tocará un fichero que este merge dejó vacío/movido — colisión
  futura #22 ↔ post-#39» (REGISTRO, 2026-11-30). Estado real del árbol (verificado con `find` + diff):
  el fichero viejo `core/common/.../DomainOverride.kt` fue DIVIDIDO por el piloto — reglas/helper →
  `fork-core/src/main/kotlin/fork/core/network/DomainOverride.kt`; store (persistencia, D1) →
  `core/common/.../DomainOverrideStore.kt`; tests repartidos (9 de 12 a `fork-core/src/test/…`, los de store
  quedan en `core/common/src/test/…`). El diff del PR #22 (`git diff main...origin/feat/p8-fixes`) toca
  `core/common/src/main/kotlin/eu/kanade/tachiyomi/network/DomainOverride.kt` + su test: el árbol viejo.
- **B. INTENCIONAL-ACEPTADA-RIESGO** — «La rama del piloto queda ABIERTA hasta que #22 se fusione (orden Enmienda
  A)» (REGISTRO, cierre T-15.10).
- **C. Mi solución:** plan de resolución elaborado (§6.4) para cuando el usuario libere la secuencia; PRs
  #20–#26 intactos (INTOCABLES).
- **D.** La del encargo es **VÁLIDA** (elaborar el plan, no tocar nada). **Elegida:** la común.
- **E.** Sin commits (el plan vive en §6.4 de este informe).

### I11 — Historial de releases: builds rojas publicando INSTALAR-*

- **A. CONFIRMADA (histórico) y YA-CORREGIDA (hoy).** Histórico: «hoy hay INSTALAR- de commits rojos: la basura
  que reportó el usuario» (Ajuste D, CHAT_EQUIPO 29/11); 3 convenciones de nombres de artefacto sucesivas;
  unminified de 211 MB conviviendo en toda rama. Hoy (leído en `.github/workflows/build_apk.yml`): «Spotless &
  Unit Tests» como job previo, `Build Release APK` con `needs: checks`, artefacto `INSTALAR-<sha>` y
  `NO-INSTALAR-` para el unminified (solo `main`/dispatch), `paths-ignore` para pushes solo-docs (T-15.3/PR #31) y
  determinismo de nombre por commit (T-15.6). REGISTRO (CONSOLIDACIÓN): «Fila "INSTALAR-* pre-#31" CERRADA con
  el merge de #31».
- **B. YA-CORREGIDA** (Ajuste D + T-15.3 + T-15.6).
- **C. Mi solución:** verificación (arriba) + citar dónde vive la lección: AGENTS.md §2 (párrafo Ajuste D: «Una
  run con tests rojos no compila APKs ni publica `INSTALAR-<sha>`») y §5.4 (nomenclatura). No añadir fila a
  PROBLEMAS.md: no está abierto y la regla ya está codificada en la guía — añadirla duplicaría.
- **D.** La del encargo es MEJOR en intención, **INCOMPLETA** en ubicación (PROBLEMAS.md es la tabla de abiertos;
  la lección ya vive como regla en AGENTS.md §2/§5.4). **Elegida:** la mía (verificar + citar).
- **E.** Sin commits; verificación registrada aquí y en REGISTRO.

### I12 — versionCode congelado y release solo en el primer push a main

- **A. CONFIRMADA.** Fila abierta en PROBLEMAS: «Release por merge: tag derivado del versionCode congelado —
  … SOLO el primer push a main crea `v0.21.3-fork.40` — los siguientes se saltan la publicación (guard
  idempotente de T-16.3)». Verificado en el workflow: `publish_release` corre solo en `refs/heads/main` y
  `refs/heads/release/test`; en la consolidación el job «se saltó» la creación en #32/#35/#38/#39 con nota
  «already exists» (REGISTRO).
- **B. INTENCIONAL-ACEPTADA-RIESGO** (fila abierta como decisión pendiente del usuario).
- **C. Mi solución:** 3 opciones con pros/contras (§6.5); nada se ejecuta (versionCode y workflows: superficies
  sensibles).
- **D.** La del encargo es **VÁLIDA** (preparar 2–3 opciones; elige el usuario). **Elegida:** la común.
- **E.** Sin commits (la fila ya existe). Decisión: §6.5.

### I13 — REGISTRO anotado a posteriori

- **A. CONFIRMADA (las reconstrucciones existieron) y el estado correctivo YA es el correcto.** Evidencia: la
  cabecera del índice de `docs/REGISTRO.md` — «Reconstruido el 2026-11-17 a partir del historial completo de
  GitHub Actions (171 runs, 29/10–17/11)» — y la «Nota de reconstrucción (2026-11-26)»: «Las secciones de este
  índice desde el 2026-11-18 hasta el 2026-11-25 fueron reconstruidas a posteriori…» + CHANGELOG:182 (PR #8:
  «hueco del índice de builds 18–25/11 reconstruido desde git + API de Actions con nota de reconstrucción»).
  **Ambas reconstrucciones están marcadas como tales.**
- **B. DERIVA-DE-PROCESO**, corregida por la vía correcta (la nota de reconstrucción).
- **C.** Sin acción retroactiva (la entrada reconstruida es historia; reescribirla sería peor). Verificación:
  hecha (arriba).
- **D.** La del encargo es **VÁLIDA** y coincidente. **Elegida:** la común (verificar, sin acción).
- **E.** Sin commits.

### I14 — CHANGELOG: encabezados no homogéneos y dos zonas

- **A. CONFIRMADA.** Tres convenciones de encabezado conviven («[Mihon Fix — CONSOLIDACIÓN 2026-11-29/30
  (PROMPT 16-C): …]», «[Mihon Fix 0.21.3 — versión final consolidada, versionCode 40]», «[Mihon Fix 0.21.3 —
  fork kayb28, build `3ea8819`]»); una entrada **P7 está duplicada** (líneas 94 — con nivel H1, error de nivel —
  y 125); la zona «## Mihon Fix» del rename fue añadida al final del archivo, tras los enlaces de upstream; y la
  cabecera promete Keep a Changelog/SemVer con versionName fijo «0.21.3» (el changelog versiona por build, no
  por SemVer).
- **B. DERIVA-DE-PROCESO** (append-only sin regla de formato para entradas nuevas).
- **C. Mi solución:** regla §5.8 de AGENTS.md SOLO para entradas futuras (nivel 2, patrón único, al inicio de la
  zona del fork); las pasadas no se reescriben (append-only) — la duplicación de P7 queda como historia fechada,
  registrada aquí.
- **D.** La del encargo es **VÁLIDA** y coincidente («homogeneizar solo encabezados FUTUROS… no reescribir
  entradas pasadas»). **Elegida:** la común.
- **E.** Commit `f6b2ae2` (rama B).

### I15 — Verificaciones dependientes de llamadas sin autenticación

- **A. CONFIRMADA.** REGISTRO (2026-11-29, encargo de coherencia documental): «**No verificado a 2026-11-29 (API
  de GitHub rate-limited sin autenticación):** nºs de PR abiertos…, run ids de CI recientes y estado de CI de
  cada punta». El encargo lo resolvió después con el token del usuario, pero la CAPACIDAD no vivía en el repo:
  AGENTS.md §6 citaba scripts de referencia del workspace (`create_pr.py`, `verify_pr.py`, `ci_diag.py`)
  que no sobreviven al reciclaje del sandbox (no existen en esta sesión).
- **B. DERIVA-DE-PROCESO** (verificación atada a credenciales y scripts no reproducibles).
- **C. Mi solución:** `scripts/check_ci_estado.py` en el repo (stdlib puro): PRs abiertos, runs por rama/sha y
  check-runs de un PR contra la API autenticada, con veredicto y código de salida; token SOLO del entorno
  (`GITHUB_TOKEN`/`GH_TOKEN`) — nunca del repo ni de disco. AGENTS.md §6 apunta al script del repo. Constancia
  en `docs/ESTADO.md` (fila del bloque vigente). **Evaluación de si merece la pena: SÍ** — cierra el patrón
  efímero igual que T-15.2 cerró el de los docs (`check_docs_consistency.py` es el precedente directo) y este
  correctivo ya lo usó en vivo.
- **D.** La del encargo es **VÁLIDA** y coincidente. **Elegida:** la común.
- **E.** Commit `0848d09` (rama B) + fila de ESTADO (rama C). Testeado en vivo: `--pr 41` (estado, mergeable
  clean, checks) y vista por defecto (`main` VERDE: 46339966125 Build & Test + 46338078873 Build APK).

## 5. Ejecución: ramas, commits y CI

| Rama | PR | Commits (uno por cambio) | CI |
|---|---|---|---|
| `correctivo/error-material` | **#41** | `0412d357` (I4) · `004c953` (I3) · `e834330` (I6) · `1e6a03e` (nota I2) · `767e15c` (REGISTRO) · `4f11b5f2` (errata del conteo de tags) | Push solo-`.md`: **sin run por diseño** (T-15.3); checker local SIN ERRORES 4/4; PR sin checks por diseño (`!**.md`) |
| `correctivo/proceso` | **#42** | `de651e7b` (I2) · `43b881a7` (I7) · `3f9e73e` (renum §5) · `35544b0` (I8) · `f6b2ae2` (I14) · `0848d09` (I15 script + §6) · `952abda` (REGISTRO) · `4a607b0` (fix del veredicto: skipped por diseño) · `e9e58a9` (REGISTRO cierre) · `17fb43b` (REGISTRO verde final) | **CI VERDE en la punta de código `e9e58a9a8`**: Build & Test `46468983312` success + Build APK `46468967177` success (punta previa `952abda` doble verde: `46465486318` + `46465396020`); checks del PR leídos con `check_ci_estado.py --pr 42`: todo success, Publish/Unminified/Determinism **skipped por diseño**; los 3 commits finales son solo-`.md` (sin run nueva por diseño, T-15.3) |
| `correctivo/informe` | **#43** | `3c5ce7a` (fila licencia + marker 9→10) · `07b693d` (fila estrategia + marker 10→11) · `16f7b1c` (ESTADO vigente) · `c6800d35` (Ronda 3, I1) · `7b493f0` (INFORME_CORRECTIVO) · `bcc63dc` (REGISTRO + CHAT_EQUIPO) | Push solo-`.md`: sin run por diseño; checker local SIN ERRORES tras cada commit (7/7) |

Reglas respetadas en cada commit: «un cambio por commit» (§5.1), nada directo a `main` (§5.2), entrada de REGISTRO
por rama (§5.3), bloque 📲 en cada entrega (§5.4), «lo abierto vive en el repo» (§5.5: este informe incluye
«Abiertos conocidos», §7), árbol limpio + `git diff --name-only` contra lo declarado (regla nueva §5.7),
protocolo de CHAT_EQUIPO (mensaje final ≤ 5 líneas).

## 6. Decisiones que requieren al usuario (bloque final del encargo)

### 6.1 (I1) — Validación en dispositivo de las rutas WebView (Ronda 3)

Instalar la build vigente (`INSTALAR-df543f903…` — la de la release `v0.21.3-fork.40` o el artefacto de la run
46338078873; se instala encima, sin desinstalar) y ejecutar la **Ronda 3** de
`docs/VALIDACION_DISPOSITIVO.md` (W1/W2/W4 + pasada en calma). Con el OK explícito del usuario se cierran las dos
filas F4; un FALLO abre ciclo correctivo aparte (cualquier fix de código se escala con propuesta, no se parchea).

### 6.2 (I3) — Licencia bajo la que publica el fork

Upstream es Apache-2.0 (verificado). La licencia del fork es decisión del usuario:

- **(a) Mantener Apache-2.0** — la del `LICENSE` incluido, coherente con el árbol que el fork ya distribuye.
  Coste: cero (el banner ya lo describe así tras el fix del PR #41). *Recomendada* salvo motivo jurídico.
- **(b) Relicenciar a AGPL-3.0 u otra** — decisión jurídica del usuario; obligaría a tocar `LICENSE`/banner por
  encargo aparte (el correctivo solo corrigió la afirmación falsa sobre upstream).

La fila «Licencia del fork sin decidir» queda ABIERTA hasta esa decisión.

### 6.3 (I9) — Estrategia de integración única

Tres estrategias usadas hasta hoy; el coste fue la auditoría forense de 57 builds. Opciones:

- **(a) Adoptar `docs/POLITICA_MERGES.md`** (T-15.8, PROPUESTA): categorías PREAUTORIZADO/REQUIERE ORDEN EXPLÍCITA
  + procedimiento con fallback al lado seguro. *Pros:* el agente puede mergear lo rutinario con 6 condiciones
  verificables; control fino de superficies sensibles. *Contras:* más proceso; la preautorización delega una
  decisión que hoy es 100 % del usuario.
- **(b) Versión mínima:** merge-commit como estrategia ÚNICA por defecto (sin squash ni cherry-pick salvo orden
  explícita del usuario) documentada en AGENTS.md. *Pros:* cero ambigüedad, historial forense trivial (nada que
  reconstruir); *Contras:* historia más larga (no aplana encargos de muchos commits).
- **(c) Status quo** (cada merge con orden explícita, estrategia libre). *Pros:* cero cambios; *Contras:* la
  ambigüedad que motivó I9 sigue.

*Recomendación del correctivo:* **(b)** para empezar (documentada en una línea de AGENTS.md); (a) si además
quiere delegar merges rutinarios. La decisión se registra en la fila abierta de PROBLEMAS.

### 6.4 (I10) — Plan de resolución de la colisión #22 ↔ #39 (para cuando se libere la secuencia)

1. **Encargo de bugfix de los 9 bugs** de los PRs #20–#26 (condición Enmienda A; los PRs quedan intactos).
2. **Merge de #22** (es el primero de las policies: DomainOverride). En ese merge, el diff de #22 — escrito sobre
   `core/common/.../DomainOverride.kt` (fichero que ya no existe: el piloto lo dividió) — se re-reparte según el
   árbol actual: reglas/helper → `fork-core/src/main/kotlin/fork/core/network/DomainOverride.kt`; store (D1) →
   `core/common/.../DomainOverrideStore.kt`; tests según el reparto del piloto (9 de 12 en `fork-core/src/test/…`,
   los de store en `core/common/src/test/…`), conservando AMBAS partes (convención de los merges de docs) y
   revalidando los tests movidos; alternativa equivalente: rebase de #22 sobre el post-#39 ANTES del merge
   (rebase de rama propia abierta: sin fuerza, sin reescritura de lo mergeado).
3. **Después**, cada fase de T-15.5 rebasea su migración sobre el post-merge de su bugfix (el ADR-001 ya lo manda
   en su mapa de colisiones: DomainOverride↔#22, LongStripFit↔#21, RetryErrors↔#25, LibraryUpdate↔#26, etc.).
4. El orden exacto entre #20–#26 dentro del paso 2 lo da el usuario (la recomendación es #22 primero por ser el
   fichero ya movido).

Nada de esto se ejecuta sin orden explícita: los PRs #20–#26 son INTOCABLES (9 bugs, Enmienda A).

### 6.5 (I12) — versionCode congelado: releases por merge

- **(a) Bump de versionCode por merge** (40 → 41, 42…): cada push a main publica su release
  `v0.21.3-fork.N` permanente (el guard idempotente funciona por versión). *Pros:* archivo permanente por merge,
  cero cambios de workflow; *Contras:* versionCode crece también en merges de docs; obliga a actualizar el
  marcador `build-state` en el mismo commit (Regla 1 del checker, ya automática).
- **(b) Mantener 40 + tag con sha por merge** (`v0.21.3-fork.40-<sha7>`). *Pros:* versionCode estable, release por
  merge; *Contras:* exige cambiar el job `publish_release` y el guard T-16.3 — `.github/workflows/*` es
  superficie sensible (REQUIERE ORDEN EXPLÍCITA).
- **(c) Status quo:** release solo con bump de versionCode; los APKs de cada merge viven en el artefacto
  `INSTALAR-<sha>` (30 días) y la release vigente es `v0.21.3-fork.40`. *Pros:* cero cambios; *Contras:* sin
  archivo permanente por merge.

*Recomendación del correctivo:* **(a)** si quiere release por merge sin tocar workflows; **(c)** si el archivo
permanente por merge no importa. (La fila de PROBLEMAS ya está abierta para esta decisión.)

### 6.6 (I15, I3, I9… ) — Merges del correctivo

Los PRs #41/#42/#43 quedan SIN MERGE, esperando orden explícita del usuario (§5.2 del repo). Orden sugerido:
#41 → #42 → #43 (los tres añaden al final de `docs/REGISTRO.md`; los conflictos de append se resuelven
conservando TODAS las entradas, convención de los merges #15/#16/#18). Con esa orden también se toma la decisión
de mantener `scripts/check_ci_estado.py` (I15).

## 7. Abiertos conocidos (AGENTS.md §5.5 — por nombre, de `docs/PROBLEMAS.md`)

1. «Reparador: rutas WebView sin validar en dispositivo» — cierra con la Ronda 3 (§6.1).
2. «Reparador: pasada en calma sin validación en dispositivo» — cierra con la Ronda 3 (§6.1).
3. «Fallo D — DecodeException: Truncated WebP en STOCK/HQ» — alcance Bloque B.
4. «9 bugs (3 altos) en los diffs de #20–#26» — bloquea los merges; encargo de bugfix del usuario.
5. «T-15.5 migración de policies a fork-core» — bloqueada por Enmienda A (plan en §6.4).
6. «Validación en dispositivo de T-15.9 (pantalla de diagnóstico)» — al instalar una build que la incluya.
7. «Dispatch de determinismo: solo medido en rama `infra/*` y un dispatch» — vigilancia.
8. «Release por merge: tag derivado del versionCode congelado» — decisión §6.5.
9. «Regla 2 del checker frágil — `versionCode\D{0,30}?(\d+)` captura dígitos de tokens vecinos (sha256→256)» —
   endurecimiento con fixture pendiente.
10. «Licencia del fork sin decidir (el banner decía "conserva su licencia AGPL-3.0" de upstream, que es
    Apache-2.0)» — fila NUEVA de este correctivo (I3); decisión §6.2.
11. «Estrategia de integración por tipo de cambio sin decidir (cherry-pick / squash / merge-commit)» — fila NUEVA
    de este correctivo (I9); decisión §6.3.

## 8. Apéndice A — tips de todas las ramas y tags al corte (2026-11-30, pre-correctivo)

`main` al corte: `c94c5c71b4` («docs: PROMPT 16-C — cierre de la consolidación», 30/11 02:17 UTC) — idéntico al
tag ancla `pre-corrective-20261130`. 66 refs en total (49 ramas + 17 tags) en el bundle `--all` y en el espejo.

### Ramas (49)

| Rama | Tip |
|---|---|
| `ci/branch-checks` | `a6ba61507731420beb23454dbca06c4dd6830906` |
| `ci/nomenclatura-builds` | `9bba91f72f527e8db003df6204f38a40e86db55b` |
| `consolidacion/g-f` | `2ee20f5e8b731d895278d3ed448d6370c4b71c1a` |
| `docs/chat-equipo` | `0ab0f7d370a3bba3c99ebde819cb52ecad890e8a` |
| `docs/coherencia-estado-v2` | `b70a50df640e12d384b50b548fa78560c588eb4d` |
| `docs/coherencia-post-auditoria-reparador` | `509c1c65672b7519e7c1842e5e61c38e99af8454` |
| `docs/consolidacion-2026-11-27` | `79801c1684484ee240c7e92703f9bfe8311df423` |
| `docs/forensics-continuidad-apk-p11` | `7069b7ea576a6d3dbef4812494007439c273b5d6` |
| `docs/post-merge-auditoria-reparador` | `03d09fdf0a4229c10654a4235055922292a66fe5` |
| `docs/rebrand-mihonfix` | `034c6b0e72bcd3a630ed1477657515e6a8347189` |
| `docs/registro-fallos-c-d` | `c39eece620bd326dc0ccf12d3daa261a0706d47f` |
| `docs/t15-8-politica-merges` | `c1a67ec657b6d03460e0109b9a2e8ad8bde539c2` |
| `docs/t16-abiertos-en-repo` | `380ca3f30991603cd865ffd5044077d5e46ee2b4` |
| `evidence/f-red` | `7d15af7697f9c0c6744b5eb6519108d83242d14d` |
| `evidence/p8-red` | `b6b3242280cbb63d9ade9a9216aef52c7e16f303` |
| `evidence/t-c-red` | `c76e8a6337b095009f7e3ad3c81463dd0f9c5b06` |
| `evidence/t-d-red` | `efdcb09553035b5d9639e118414e0ce702aec2b7` |
| `evidence/t15-1-appid-red` | `8f7204ca107c3ad91e0dacfcd8d157ead70de963` |
| `evidence/t15-1-appid-red-v2` | `d06cc648a7d30fcb94b1bcaba3153875f7eab3ba` |
| `evidence/t15-1-firma-rota` | `dcf896644491a6de2fc769299f584abbb567b789` |
| `evidence/t15-3-mdonly` | `241238212884da701a94a1933bc3205bf5955e7d` |
| `evidence/t15-3-red-run` | `ab87b66c091369e22131c87ccd9c051b316b9b69` |
| `feat/p5-reintentar-titulos-error` | `7aa48f2897c9a914feb2148afda990bb0fd1a6d0` |
| `feat/p7-webview-fallback-all-failures` | `c8086ffaa6086541ef75d1e43c42b3969660c82d` |
| `feat/p8-domain-override` | `7a63cb8f13e4f8b7ed61803440666ce5b497b9c0` |
| `feat/p8-fixes` | `97f66f800ce53d93b61d1f2007dc9dd964ef1a67` |
| `feat/reader-page-state-wiring` | `fd0f2d00047526deb7eb23145d35c2de91ca5006` |
| `feat/t-d-actualizar-segun-filtros` | `a1904013e9377ece540cd9e8e5868554230bf6fe` |
| `feat/t15-9-diagnostics-screen` | `b0486b7ef0e49faa92e7c40e3cf1e5931e111ed1` |
| `feat/t6-page-state-machine-wiring` | `8926a5a28dd9b13544438af32dc2ccedb03097c0` |
| `feature/webgpu-clean` | `736fa6baa1771512aff0a0b64b7591b86ffcf77c` |
| `fix/fallo-e-textura` | `1b5dd0909c07f6c4325b813ce0b33d47bfd9d9a0` |
| `fix/fallo-f-calidad` | `b0b9961d026d3efae0edb2e52cc58d2e9a424b3e` |
| `fix/migration-guard-fixes` | `e70f3831681f276f64bf4010e21be4a688e414f6` |
| `fix/p10-auditoria-p0p1` | `cb8cf6ef55c3602f20cb7b0aeba5fbaddd9453e5` |
| `fix/p8-descubribilidad` | `807cdec6890d562ee0e136d8c9a3fa70275f9d43` |
| `fix/reparador-enlaces-tests` | `4c5f1515500686048e22df69486e338709cb69e1` |
| `fix/t-c-reintento-sin-efecto` | `8d7d6db2f1b589af9b6f0e667544b0c677cff147` |
| `fix/viewer-refactor-t1-t7` | `fa91a3923c7bccf1618d6886de81fc00f003f49d` |
| `infra/t15-1-verify-build-output` | `64942ed4b288622b2f5c78bb72b7ce9341baf269` |
| `infra/t15-10-fork-core-pilot` | `5e4f2dcc4e0cd31f682842d3163145377a346979` |
| `infra/t15-2-docs-consistency` | `c2f37b1163fb2e215029ab19275f539b4e0d3192` |
| `infra/t15-3-no-apk-docs` | `f03a69f0178c03c942531d8226cf39b7438f459b` |
| `infra/t15-4-branch-hygiene` | `ec8519fe76cb97f8d6c7937a81dbac07345e6488` |
| `infra/t15-6-deterministic-builds` | `4f9f4f2d2db3c6fdb50ef2b7c2cde5a2156cd016` |
| `infra/t15-7-release-per-merge` | `ef98617970f0fc3c843d7b17b9a70e4d445538bf` |
| `kayb28-patch-1` | `c10e21c03f6a46c64a6c4e804ebcc64828a254da` |
| `main` | `c94c5c71b466c530be5d81015ee2e9bfdbf15e02` |
| `release/test` | `e895a2fd09438951e9b7c10a1d7fb535e85c255e` |

### Tags (17 al corte; 18 en origin tras el ancla `pre-corrective-20261130`)

`archive/consolidacion-v4/*` (7 tags), `archive/feature-source-management`, `archive/feature-webgpu-androidx`,
`archive/fix-0.21.3`, `archive/fix-build-green`, `archive/fix-repair-links-main`, `archive/integration`,
`pre-fix-build-green-20261031`, `v0.21.3-fork.1`, `v0.21.3-fork.40`, `v0.21.3-fork.40-test` — el inventario exacto
sha por sha vive en el bundle y en `backups/tips-refs-precorrective-20261130.txt` del workspace del agente.

## 9. Revisión del usuario (orden firmada 2026-12-01 UTC) — decisiones §6.1–§6.5 y enmiendas E1/E2

> Sección AÑADIDA (el informe es append-only: el cuerpo de §1–§8 no se reescribe). Orden: «ORDEN DEL
> USUARIO — decisiones §6.1–§6.5 del INFORME_CORRECTIVO + enmiendas de revisión», firmada
> `[USUARIO | 2026-12-01 UTC | PROMPT CORRECTIVO §6.1–§6.5 — aprobado]`. Los merges (§6.6) siguen
> SIN ORDEN — nada se mergea sin orden explícita del usuario.

### 9.1 Decisiones aprobadas e implementadas

| Decisión | Opción | Implementación |
|---|---|---|
| §6.1 (I1) Ronda 3 en dispositivo | APROBADA tal cual | `docs/VALIDACION_DISPOSITIVO.md` queda como checklist definitivo y ejecutable anclado a `INSTALAR-df543f903…` (nota de estado en la rama `correctivo/informe`, commit `4320291`). Las 2 filas F4 solo cierran con el OK del usuario; un fallo destapado se escala con propuesta, sin parches sin orden |
| §6.2 (I3) Licencia del fork | **(a) Apache-2.0** | README coherente (upstream Apache-2.0 + fork Apache-2.0, sin placeholders; rama `correctivo/error-material`, commit `271d20e`) + fila de PROBLEMAS CERRADA (rama `correctivo/informe`, commit `a2fa1b3`, marcador 11→10). (b) descartada |
| §6.3 (I9) Estrategia de integración | **(b) merge-commit único por defecto** | Regla en AGENTS.md §5.9 (rama `correctivo/proceso`, commit `b0d6adf`, una línea): todo lo que se integra a `main`, por commit de merge; squash/cherry-pick solo con orden explícita. `docs/POLITICA_MERGES.md` queda PROPUESTA NO ADAPTADA (nota en su cabecera, commit `7ce568a`). Fila CERRADA (commit `6f4986a`, marcador 10→9) |
| §6.4 (I10) Plan de colisión #22↔#39 | APROBADO tal cual, SIN ejecución | Los PRs #20–#26 siguen INTOCABLES; cuando el usuario encargue el bugfix se sigue el §6.4: #22 primero (re-reparto del diff según el árbol post-#39: reglas/helper → `fork-core/.../DomainOverride.kt`, store → `core/common/.../DomainOverrideStore.kt`; rebase como alternativa) y después cada fase de T-15.5 sobre el post-merge de su bugfix. Registrado aquí; cero cambios de código |
| §6.5 (I12) versionCode / releases | **(a) bump de versionCode por merge** | Fila CERRADA (commit `688d0b7`, marcador 9→8): bump de `versionCode` en cada merge a `main` (40 → 41, 42, …), release `v0.21.3-fork.N` por merge, marcador `build-state` en el MISMO commit (Regla 1). Procedimiento operativo en el checklist de cierre de `docs/ESTADO.md` (commit `b875e66`). (b) descartada (exigía tocar workflows); (c) solo por orden aparte |

### 9.2 Enmiendas de fundamentación (E1/E2 — las decisiones se MANTIENEN)

- **E1 (I2):** la fundamentación de §4-I2 decía que el harness «se perdió» con el reciclaje del sandbox:
  **impreciso**. Sus tests viven en el repo (`core/common/src/main/…/FetchSession.kt` +
  `core/common/src/test/…/FetchSessionProtocolTest.kt`, verificado con `find`) y corren en CI vía
  `./gradlew :core:common:testDebugUnitTest`; solo se perdió el script wrapper del sandbox (reconstruible,
  pero redundante). Corregido con línea añadida en AGENTS.md §2 (rama `correctivo/proceso`, commit
  `81f33a7`): **el harness histórico queda SUPERADO por `./gradlew :core:common:testDebugUnitTest`
  (mismos tests, en CI)**. La decisión operativa de I2 (documentar el workspace efímero y el
  alcance por sesión) se mantiene.
- **E2 (I11/I6):** las justificaciones «PROBLEMAS.md es solo la tabla de abiertos» y «CHANGELOG solo
  recibe cambios visibles en build» eran **imprecisas**: PROBLEMAS conserva filas cerradas como
  historia (Fallos A/B/C/E, falso positivo de la Regla 2…) y CHANGELOG acumula entradas de
  docs/infraestructura (T-15.2, T-15.8, T-15.10…); lo que aplica de verdad es el **append-only**. Las
  decisiones (I11: verificación sin fila redundante; I6: nota de rename en los 3 informes y
  cobertura del CHANGELOG vía ESTADO/informe) se **MANTIENEN**; solo se corrige el fundamento.

### 9.3 Preparación del cierre (verificada)

- **Checklist de cierre listo** en `docs/ESTADO.md` («Cierre del correctivo»): por cada merge en orden
  #41 → #42 → #43 — CI verde con `scripts/check_ci_estado.py --pr <N>`; conflictos de REGISTRO
  conservando TODAS las entradas; bump de versionCode + marcadores `build-state` en el mismo commit
  (§6.5); tras cada push: CI de `main` + release `v0.21.3-fork.N` + `scripts/check_docs_consistency.py
  --check` (marcador `open-issues`: 9 tras #41/#42, **8 tras #43**).
- **Espejo verificado PRIVADO**: `kayb28/mihonfix-backup-precorrective` (API, `private=true`, re-verificado
  el 2026-11-30 18:16 UTC al arrancar esta orden). Bundle `mihonfix-precorrective-20261130.bundle`, espejo
  y tag `pre-corrective-20261130` se conservan intactos hasta el OK explícito de borrado del usuario.
- **Nota de rotación del token**: el token de esta sesión del correctivo tuvo alcance ampliado (admin del
  repo + creación de repos privados — ambos usados: espejo creado). Al cierre se rota y se comprueba que
  `scripts/check_ci_estado.py` funciona con el nuevo; nunca va a disco del repo.
