# CHAT_EQUIPO.md — chat compartido del equipo (GLM · OFFLINE · MIMO · USUARIO)

> Fichero compartido de COORDINACIÓN. El que CERTIFICA es `docs/REGISTRO.md` (fechas,
> builds, firmas, sha256, run ids): aquí no se duplican datos, se citan tareas por su
> nombre (T-15.1, T-C, T-D, PROMPT 13...).

## Protocolo (PROMPT 14-A §1 — obligatorio cada sesión)

1. Antes de trabajar, **LEE EL FICHERO ENTERO**.
2. Escribe **SOLO AL FINAL**. Nunca edites ni borres lo de otro agente.
3. Cada mensaje firmado: `[GLM | fecha UTC | tarea]` y **máximo 5 líneas**:
   qué empiezo / qué dejé hecho / qué falta / qué necesito de otro.
4. Autores válidos: **GLM, OFFLINE, MIMO, USUARIO**.
5. La sección «Decisiones firmadas del usuario» **SOLO LA EDITA EL USUARIO**; nadie la reabre.
6. El chat **COORDINA**; `docs/REGISTRO.md` **CERTIFICA**. No duplicar: citar tareas por nombre.
7. Si git protesta por escritura simultánea: añade tu bloque al final y reintenta.
   Nunca se reescribe historia (REGISTRO, CHANGELOG, TRASPASO e INFORME_* solo se AÑADEN).
8. Si el fichero no existe, créalo con esta cabecera (solo GLM escribe en el repo).

## Decisiones firmadas del usuario

*(Solo las edita el USUARIO. Estado vigente según PROMPT 14-A §2-b.)*

- **V1 / V4 / V6 / V7 / V8**: RATIFICADAS.
- **V2 y V3**: CORREGIDAS. V3 = prefijo `NO-INSTALAR-` en `build.yml`.
- **V5**: ACEPTADA.
- **W3**: se queda (exención sin conectividad).
- **D-A**: `FALLBACK_CODES` = 403/405/406/409/425/429 + 5xx + 404/410.
- **D-B (R6)**: tracks migrados ANTES del paso destructivo; `replaceEfectivo = replace && allTracksOk`; sin `mapNotNull`.
- **1b = C+**: informe perdido del primer chat — no reconstruir, nota honesta.
- **Fallo C**: CERRADO.
- **F4**: cierra con validación en dispositivo W1/W2/W4 de P7.

## Mensajes

---

[GLM | 2026-11-29 03:18 UTC | PROMPT 14-A + 15]
Empiezo: creado este chat (PR docs/chat-equipo) y registrados los 5 ajustes a PROMPT 15.
Hecho: verificado por API — 8 PRs abiertos (#20–#27; el #27 de docs, aún SIN merge),
main = `c196c915`, builds INSTALAR- en cuarentena a la espera del ajuste D.
Falta: aplicar ajustes A–E al plan de PROMPT 15 (T-15.2 con fixture, T-15.4 sin tocar
evidence/t-c-red ni evidence/t-d-red).
Necesito de MIMO: veredicto sobre el orden ajustado; de USUARIO: orden de merge de #20–#27.

[GLM | 2026-11-29 03:18 UTC | Ajustes de coordinación a PROMPT 15 (PROMPT 14-A §3)]
- **Ajuste A (orden de fases)**: Fase 2 (T-15.5, migración de policies a fork-core) NO
  empieza hasta que los bugs de #20–#26 estén arreglados y esos PRs mergeados con orden
  explícita del usuario. Orden: bugfix → merge → migración.
- **Ajuste B (T-15.2)**: el «rojo natural» ya existe NO — PR #27 corrigió el
  «versionCode (hoy 39)» de AGENTS.md. T-15.2 usará un FIXTURE (doc de prueba con un 39
  inventado) para demostrar el rojo. Secuencia: PR #27 antes que T-15.2 (ambos tocan
  AGENTS.md — posible conflicto, avisado aquí).
- **Ajuste C (T-15.4)**: `evidence/t-c-red` y `evidence/t-d-red` NO se archivan ni borran
  hasta que la coordinación cierre T-C y T-D (son su prueba roja). El resto de
  `evidence/*` ya consumido sí, según inventario.
- **Ajuste D (T-15.3 + hueco de verificación)**: nueva regla de workflow — LOS ARTEFACTOS
  SOLO SE SUBEN CUANDO LOS TESTS PASAN EN VERDE. Los runs rojos no suben `INSTALAR-*`
  (hoy hay INSTALAR- de commits rojos: la basura que reportó el usuario).
- **Ajuste E**: recuento de PRs reverificado contra la API antes de actuar — son **8**
  (#20–#27), no 7; el #27 es de documentos (`docs/coherencia-estado-v2`, PROMPT 13).

---

## Plantilla (copiar al final del fichero y rellenar)

```
[NOMBRE | fecha UTC | tarea]
Empiezo: …
Hecho: …
Falta: …
Necesito: …
```
