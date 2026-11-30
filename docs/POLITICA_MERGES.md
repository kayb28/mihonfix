# POLITICA_MERGES.md — Propuesta de política de merges preautorizados

> **SNAPSHOT CONGELADO** (compactación documental, orden del usuario 2026-12-02): este
> documento es una decisión/investigación publicada una vez y NO se actualiza por
> evento. Correcciones: nota fechada nueva al final (append-only). Novedades y estado
> vigente: `docs/REGISTRO.md`.


> **BORRADOR — NO APLICADO** (T-15.8, PROMPT 15). Este documento es una PROPUESTA: no
> modifica `AGENTS.md`, no cambia el proceso vigente y no se aplica a PR alguno hasta que
> el usuario la apruebe expresmente. La decisión es del usuario.
>
> **Actualización (2026-12-01, orden del usuario §6.3 del PROMPT CORRECTIVO):** la
> decisión está tomada y es la **opción (b) mínima** — merge-commit por commit de merge
> como estrategia ÚNICA por defecto, registrada en `AGENTS.md` §5.9 (sin squash ni
> cherry-pick salvo orden explícita del usuario). Esta política de **preautorizaciones
> queda PROPUESTA y NO ADAPTADA**: las categorías PREAUTORIZADO/REQUIERE ORDEN EXPLÍCITA
> no están adoptadas; todo merge sigue exigiendo la orden del usuario.

## Contexto

Con 16+ PRs abiertos y un solo mergeador (el usuario), cada merge exige hoy una orden
explícita suya, incluso para cambios de documentación con CI verde. La meta de esta
propuesta es reducir esa microgestión **sin perder el control** sobre las superficies que
sostienen la actualización sin desinstalar (firma, applicationId, versionCode), la CI
(workflows) y los subsistemas delicados (migraciones, extensiones, y en su día
`fork-core`). El principio de diseño: la preautorización es mecánica y verificable por
máquina; la duda siempre cae del lado de pedir la orden.

## Categoría PREAUTORIZADO (el agente puede mergear sin preguntar)

Un PR se considera preautorizado si cumple **TODAS** estas condiciones, verificadas por
el agente justo antes del merge y citadas en su mensaje de estado del CHAT_EQUIPO:

1. **CI doble verde en su punta**: «Build APK» (todos los jobs que apliquen al cambio) y
   «Build & Test» sin fallos — verificadas por API contra el sha de la punta.
2. **Sin comentarios de revisión sin resolver** en el PR.
3. **REGISTRO actualizado en la propia rama** (entrada con fecha/hora UTC, commit,
   estado y evidencia) y CHANGELOG si el cambio es de comportamiento o de CI.
4. **No toca NINGUNA superficie sensible** (ver lista en la siguiente sección): el diff
   del PR (contra `main`) se limita a código de app/core que no altera identidad de
   entrega, docs, scripts o tests.
5. **No toca `main` ni otras ramas** (ni rebases ni merges laterales): el PR solo añade
   commits a su rama.
6. **Su propia puerta de merge (si la tiene) está cerrada**: validación en dispositivo
   hecha y registrada, auditoría cerrada, etc. La preautorización nunca sustituye a una
   puerta que el encargo original exigió.

## Categoría REQUIERE ORDEN EXPLÍCITA (siempre preguntar al usuario)

Cualquier PR que toque, directamente o en su diff:

- **Firma / certificado / «Setup Signing Keystore»** o `signingConfigs`.
- **`applicationId`** (o sufijos de buildType).
- **`versionCode` / `versionName`** (o el marcador `build-state` de los docs vivos).
- **`.github/workflows/*`** (cualquier job, trigger o permiso).
- **Migraciones**: `data/src/main/sqldelight/tachiyomi/migrations/` o la feature de
  migración de biblioteca.
- **`extension-mhscans/` y `extension-emperorscan/`** (código de extensiones).
- **`fork-core/`** (cuando exista) y cambios estructurales: `settings.gradle.kts`,
  módulos nuevos/renombrados, renames de repo o de app.

Y siempre: merges de `main` hacia otras ramas, rebases, force-pushes, squashes que
reescriban historia documentada, y cualquier PR de OTRO encargo cuya puerta propia siga
abierta (p. ej. validación en dispositivo pendiente).

## Procedimiento (solo si el usuario aprueba esta política)

1. El agente verifica por API: CI en la punta, comentarios, REGISTRO/CHANGELOG, y el
   diff contra `main` frente a la lista de superficies sensibles.
2. Deja en `docs/CHAT_EQUIPO.md` el mensaje de estado: «mergeado bajo preautorización
   T-15.8» + PR + fecha UTC + las 6 condiciones citadas.
3. Merge **por commit de merge** (sin squash, sin rebase, sin borrar la rama) — igual
   que hace hoy el usuario; conflictos de docs resueltos conservando TODAS las entradas.
4. La entrada de REGISTRO del merge cita el número de PR, la fecha UTC y la política
   aplicada.
5. Ante cualquier duda o condición al borde: **REQUIERE ORDEN EXPLÍCITA** (la política
   falla hacia el lado seguro, nunca al revés).

## Lista de PRs abiertos con su categoría (corte 2026-11-29, verificada por API)

| PR | Contenido | Categoría propuesta | Notas |
|---|---|---|---|
| #20 | Fallo G — «Editar dominio» descubrible (UI en detalles de la fuente) | Mecánicamente preautorizable | Puerta propia pendiente: validación en dispositivo de G1/G2; el diff toca solo app/core — verificar al merge |
| #21 | Fallo F — imágenes largas comprimidas en EXPERIMENTAL (F1–F3) | Mecánicamente preautorizable | Puerta propia pendiente: validación en EXPERIMENTAL en dispositivo |
| #22 | P8 — fixes de la auditoría externa del PR #18 (snackbars, www., diálogo) | Mecánicamente preautorizable | Puerta propia pendiente: checklist de dispositivo de P8 |
| #23 | P10 — correctivo de auditoría P0/P1 (migración, red, visor) | **REQUIERE ORDEN EXPLÍCITA** | Toca la zona de migración |
| #24 | docs — informe forensics PROMPT 11 | **PREAUTORIZADO** (puro docs) | Cumple 1–6 (verificar al merge) |
| #25 | T-C — reintento sin efecto | Mecánicamente preautorizable | Puerta propia: T-C abierto (su evidence/t-c-red está PROTEGIDA — Enmienda C) |
| #26 | T-D — actualizar biblioteca según filtros | Mecánicamente preautorizable | Puerta propia: T-D abierto (evidence/t-d-red PROTEGIDA — Enmienda C) |
| #27 | docs — coherencia del estado documental (H1–H6) | **PREAUTORIZADO** (puro docs; toca AGENTS.md) | Nota: recomendado mergear ANTES que #30/#31 (mismos ficheros, wording alineado) |
| #28 | docs — chat de equipo CHAT_EQUIPO.md (PROMPT 14-A) | **PREAUTORIZADO** (puro docs) | Base de la coordinación de este encargo |
| #29 | T-15.1 — job «Verify Build Output» | **REQUIERE ORDEN EXPLÍCITA** | Toca `.github/workflows/build_apk.yml` |
| #30 | T-15.2 — coherencia docs ↔ Gradle | **REQUIERE ORDEN EXPLÍCITA** | Toca AMBOS workflows |
| #31 | T-15.3 — no compilar en pushes solo-docs + Ajuste D | **REQUIERE ORDEN EXPLÍCITA** | Toca el workflow de build |
| #32 | T-15.4 — higiene de ramas (script + inventario) | Mecánicamente preautorizable | **Su merge ES la aprobación del inventario** → dejar la orden al usuario |
| #35 | T-15.6 — builds deterministas | **REQUIERE ORDEN EXPLÍCITA** | Toca workflow + `build.gradle.kts` raíz |
| #36 | T-15.7 — release por merge (job publish_release) | **REQUIERE ORDEN EXPLÍCITA** | Toca workflow; integra #29 por merge — mergear #29 primero |

*(Los PRs de PRÓXIMAS tareas de este encargo — T-15.8, T-15.9, T-15.10 — se categorizan
al abrirse; los que tocan workflows o estructura irán siempre a REQUIERE ORDEN EXPLÍCITA.)*

**Nota sobre Enmienda A:** los PRs #20–#26 forman parte de la secuencia bugfix → merge →
migración que el usuario orquesta; aunque alguno resulte «mecánicamente preautorizable»,
su momento de merge lo marca el usuario (los 9 bugs del otro encargo primero). Esta
política nunca adelanta una decisión de secuencia que el usuario no haya tomado.
