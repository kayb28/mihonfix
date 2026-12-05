# INFORME DE MEDICIÓN — Prioridad 3 de la ORDEN COMPLEMENTARIA §1

> **Corte:** 2026-12-05 15:15 UTC · **Build de referencia:** `v0.21.3-fork.55` (merge PR #65, merge-commit `494814cb2`, versionCode 55) · **Autor:** GLM (agente ejecutor) · **Orden:** ORDEN COMPLEMENTARIA §1 (anexa a la ORDEN CONSOLIDADA ÚNICA, firmada 2026-12-05 UTC), Prioridad 3 — «informe de medición».
> **Regla de honestidad del repo:** [V] = contrastable con el repo (ancla fichero:línea o tramo del REGISTRO); [I] = interpretación documentada; [NO VERIFICADO AQUÍ] = pendiente de medir en el dispositivo — el sandbox del agente NO mide el dispositivo (R11: sin SDK/adb/gradle/Perfetto), así que TODO dato de dispositivo de este informe viene de volcados S1DIAG/logcat reales ya registrados o de los que la sesión única de cierre (§2) recoja.

## 1. Qué se mide hoy y con qué (inventario del observatorio) [V]

El observatorio existente es **S1Diag** (`app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webgpu/S1Diag.kt`), apagado por defecto, re-leído en cada línea, con dos sumideros (logcat tag `S1DIAG` + archivo compartible `filesDir/s1diag.log` desde la hoja de ajustes del lector). Emite hoy, por diseño:

| Línea | Qué mide | Ancla |
| --- | --- | --- |
| `pN mode=… route=… tiles=… file=… dec=… deviceLimit=… [bandCeiling=…]` | ruta de decodificación por página, POR MODO desde el P2 | `AndroidxWebGpuBaseViewer.decodeAndUpload` (bifurcación) |
| `pN frame WxH > 1 texture → sample=N → WxH (RUTA B single-tile)` | salto de peldaño de la garantía (solo verticales) | tramo RUTA B del REGISTRO |
| `pN full-frame trusted frame=… sample=…` | frame confiado sin re-decode | id. |
| `pN BitmapFactory fallback ref=… placed=… sample=…` | fallback proporcional | id. |
| `H-fuga: start device reusado deviceCount=N open=M` | fuga de dispositivos GPU (Fallo H) | `GpuDeviceObservatory` |
| `H-fuga: stop … (superficie cerrada, dispositivo retenido)` | ciclo stop/start del pool | id. |
| `H-fuga: device-lost reason=…` / `SAFETY-NET open=N > 3` | invalidación y red de seguridad | id. |

**Lo que NO existe hoy (hueco documental):** medición de calor (°C/térmico), RAM residente por modo, tiempo hasta primer píxel por página y consumo de batería. El único termómetro de calor disponible es la **percepción del usuario en uso diario** (así cerró la fila «Calor del visor» el 17-11, `docs/PROBLEMAS.md`), y el presupuesto de calor (R12) se vigila por esa vía: cualquier G elegida debe pasar «no más caliente que hoy» como criterio de salida.

## 2. Línea base (datos reales ya medidos, con anclas) [V]

### 2.1 Dispositivo del usuario (POCO F6 — referencia) [V: volcados S1DIAG 2026-12-04 22:26/22:55 sobre fork.52, tramos ciclo 5 y RUTA B del REGISTRO]

- `deviceLimit=16384` (límite REAL del device; la reclamación del adapter era 16384 también allí), `bandCeiling=4096` (techo efectivo del HQ, ENMIENDA v1).
- Repro cap. 373 «Subiendo de Nivel…»: p2 = JPEG 800x49740 (39.8MP) → 13 bandas de 4096 (12x4096+588); p3 = 800x48309 → 12 bandas; páginas normales (800x1200) → 1 tesela.
- 25/25 bandas «texture ok, device limit 16384», colocación correcta (aspect=0.016083635 pageHeight=75853.5), CERO errores — y NEGRO persistente en verticales: el multi-tesela NO dibujaba ahí (falsación del ciclo 5; solo lo full-frame de 1 tesela dibujaba).
- Post-fork.54 (Fallo H): UN device GPU por sesión, `deviceCount=1` estable entre cambios de modo — [V usuario] V8 OK en el F6 («confirmo el error h está resuelto», 2026-12-05).
- Post-fork.55 (P2): el volcado trae el MODO por línea — horizontal `mode=l2r|r2l → route=region tiles=13/12` (nativas, NÍTIDAS); verticales `mode=vertical|webtoon|continuous → route=full-frame (kill-switch RUTA B) tiles=1` (≈200 px firmados). **[NO VERIFICADO AQUÍ] la verificación del volcado por modo es parte del checklist V9.**
- **Poco Pad X1: SIN MEDIR** (B8) — el checklist unificado abre con su V8 (deviceLimit y surface de la tablet al volcado) y esa será su primera línea base.

### 2.2 Tamaño de las builds (API de releases, dato objetivo del agente) [V]

| Release | Fecha (UTC) | Tamaño APK arm64 | Δ vs anterior |
| --- | --- | --- | --- |
| fork.1 | 2026-11-19 | 35.208.646 B | — |
| fork.40 | 2026-11-30 | 35.245.426 B | +36.780 |
| fork.43 (portadas) | 2026-12-01 | 35.273.058 B | +143 |
| fork.47 (R2b) | 2026-12-03 | 35.292.626 B | +16.384 |
| fork.50 (S1 ciclo 3) | 2026-12-04 | 35.310.134 B | +17.508 |
| fork.53 (RUTA B) | 2026-12-05 | 35.293.750 B | −16.384 |
| fork.54 (Fallo H) | 2026-12-05 | 35.310.134 B | +16.384 |
| **fork.55 (P2)** | **2026-12-05** | **35.310.134 B** | **0** |

Lectura: el bloque S1+Fallo H+P2 completo (fork.50→55) añadió ~17 KB netos al APK (el observatorio, el pool de device y el kill-switch por modo son código Kotlin barato en binario; la RUTA B retiró tanto como el ciclo 3 añadió). Sin código extra relevante: no hay presupuesto de descarga comprometido. [I] El P2 no cambia el tamaño (misma cifra que fork.50/51/52/54): el cambio es de rama lógica, no de bytes.

### 2.3 Ritmo del ecosistema (CI) [V: runs citadas en REGISTRO]

Build & Test de main: fork.54 corrió ~40 min en cola (05:03→05:41 UTC); fork.55 arrancó a la primera (runs 47533149212/47533149266 sin cola). Dato de infraestructura, no de dispositivo — se registra para el presupuesto de sesiones (§1.4).

## 3. Protocolo de medición del checklist unificado de cierre (§2) [V]

El dato que cierra cada punto del checklist §2 de la ORDEN COMPLEMENTARIA — la sesión única del usuario sobre la ÚLTIMA release del bloque:

| Punto | Protocolo (con qué se mide) | Cierre binario |
| --- | --- | --- |
| **V8 @ Pad X1** (abre la sesión) | «Diagnóstico S1» ON → abrir capítulo EXPERIMENTAL → 10+ cambios de modo seguidos → «Compartir diagnóstico S1» | El volcado trae `deviceCount=1` estable + el `deviceLimit` y surface de la tablet (primera línea base X1) y NO hay traba/cierre forzoso/reinicio de SystemUI |
| **V9 (P2)** | Abrir el cap. 373 en CADA modo (l2r, r2l, vertical, webtoon, continuous) con S1DIAG ON y compartir | Cada línea trae su `mode=` y el `route`/`tiles` COHERENTES (horizontal → `route=region tiles=13/12` y NÍTIDA como el HQ; verticales → `route=full-frame tiles=1` y visible ≈200 px); jamás negra |
| **V10 (P4)** | «Actualizar según filtros» con CADA filtro, mirando el contador y el ritmo | Cada filtro actualiza SOLO lo suyo; «X de Y» llega hasta el último ítem; pacing sin ráfaga (pausa perceptible entre fuentes) |
| **V11 (P5)** | MISMO set de 50 títulos en la build previa al bloque (fork.54) y en la última: grid cómodo → scroll lento hasta el fondo → contar placeholders pendientes a los ~5 s | Mejora MEDIBLE: menos placeholders en la build nueva con el mismo set (más miniaturas servidas del caché/decodificadas a tiempo) |
| **V12 (P6)** | La fuente problemática del P6 + 3 fuentes sanas: refrescar biblioteca y leer logcat | La problemática re-lista SOLO los ítems relevantes con sus descartes anotados; las 3 sanas sin un solo falso negativo (misma lista que antes) |
| **V13 (P7)** | Un manhua HQ con portada=pág.1: abrir el capítulo y cronometrar la 1 frente a las demás | La pág. 1 carga al ritmo de las demás (misma espera percibida; sin salto ni bloqueo inicial) |
| **V14 (P8)** | Descargar 5 capítulos del mismo título en HQ y en EXPERIMENTAL (cronómetro del teléfono) | Duraciones comparables (mismo orden; sin penalización sistemática del HQ) |
| **Regresión V1–V8** | scroll continuo, gap entre capítulos, restore a mitad (R2b: salir→volver→primer desliz), portadas, bandas RUTA B, páginas normales bit a bit, 10 cambios de modo en el F6 | Todo como en fork.54 (lo ganado no se empeora — REGLA DURA) |

Criterio de fallo (R9): UN punto en rojo abre ciclo correctivo aparte y NO bloquea el cierre de los puntos sanos.

## 4. Menú §G — candidatas de optimización (para la decisión C6, DESPUÉS de la sesión §2)

**Hueco documental honesto:** la lista G1–G5 literal de la ORDEN CONSOLIDADA ÚNICA del usuario no está transcrita en ningún doc del repo (la sesión que la recibió se compactó). El marco de decisión queda listo aquí; si la lista original del usuario difiere, sus G se suman a este menú sin re-litigio.

Cada candidata se evaluará contra: (i) **presupuesto de calor R12** (no más caliente que hoy), (ii) **REGLA DURA del visor** (fit-ancho+ventana/gap/restore jamás se empeoran), (iii) **medición** (qué V o volcado la acredita), (iv) **coste** (complejidad y riesgo de regresión). Candidatas que el propio repo ya sostiene con ancla [I — reconstrucción etiquetada]:

1. **G-zoom: pellizco en el CONTINUO del EXPERIMENTAL.** Ancla directa: «Pinch zoom stays on the HQ viewer for this mode until a later phase» (`AndroidxWebGpuContinuousViewer.kt`, KDoc de clase). El paginado experimental ya zoomea (capa T4); el continuo nunca lo tuvo. Coste medio (gestos ya existen en el visor hermano); mide: paridad de gestos con HQ.
2. **G-techo: bandas más anchas en horizontal con deviceLimit alto.** Ancla: `DeviceTextureLimitPolicy.regionBandCeiling` (techo 4096 del HQ). En horizontal (ruta viva desde P2), un techo mayor (p. ej. min(deviceLimit, 8192)) reduciría bandas 13→7 y el trabajo de decodificación por página. Riesgo: el tramo multi-tesela es el mismo que no dibujaba en verticales — SOLO tocaría el horizontal, con V9 como red. Mide: tiles por página en el volcado + suavidad percibida.
3. **G-precarga: presupuesto de vecinos tunable.** Ancla: `preloadGate`/`preloadAhead` del BaseViewer (la cola de 1-decode-a-la-vez ya frenó el jank). Un presupuesto adaptativo (más ahead en paginado, menos en continuo) podría recortar esperas sin reactivar el jank. Mide: páginas listas al llegar (percepción) sin reactivar el jank.
4. **G-caché: presupuesto de retención por capítulo.** Ancla: `cacheSize`/`trimCache`. Retener más páginas al retroceder reduce re-decodes; coste en RAM (el F6 tiene 8 GB y es sensible). Mide: re-decodes al volver atrás (líneas de decode repetidas en el volcado).
5. **G-descanso: reposo de decode en scroll rápido.** Ancla: el mismo `preloadGate`. Pausar la cola mientras el dedo arrastra el continuo (reanudar al parar) bajaría el pico de CPU/calor del frenético scroll por tiras largas. Mide: percepción de calor en tira larga (R12) + líneas de decode agrupadas tras el stop.

**Estado de la decisión (C6):** SIN ELEGIR — el usuario decide tras la sesión unificada §2 con los datos de este informe; el agente NO ejecuta ninguna G sin orden expresa (como §6/RETIRADA).

## 5. Presupuesto de calor (R12) — cómo se vigila

Sin telemetría térmica disponible (R11), el presupuesto se cumple por diseño y se audita por percepción: (a) el pool de UN device (Fallo H) ya eliminó la fuente de calor más grave (devices GPU acumulándose por cambio de modo); (b) la red de seguridad degrada a HQ antes que fugar; (c) cada G elegida declara su vía de calentamiento y NO se aprueba si empeora la percepción actual del usuario. Criterio de salida binario en uso diario, como la fila original «Calor del visor».

## 6. Monitoreo de fondo (§E) y presupuesto de sesiones (§1.4)

- Monitoreo de fondo del agente: polling de runs de CI en cada prioridad (`poll_ci.py`, verificado en P2: doble verde de rama y de main sin intervención), verificación triple de cada release (BUILD-INFO == digest == body) y checker Regla 2 en cada commit — todo dentro de las sesiones del agente, SIN consumir sesiones del usuario.
- Presupuesto del bloque (§1.4): **1 sesión de agente en curso** (esta, que ya ejecutó §0+P2+P3), usuario: 0 de 1 (su única sesión es el checklist §2 al final). Vigente; si el bloque necesita una 2.ª sesión de agente para P4–P8, se registrará la causa aquí mismo (contexto agotado del sandbox, no un fallo del proceso).

## 7. Qué sigue (orden §1.1, DE CORRIDO)

P4 «Actualizar según filtros» (V10) → P5 miniaturas (V11) → P6 fuente problemática (V12) → P7 manhua portada=pág.1 (V13) → P8 descargas HQ (V14) — cada una con serie roja → rama → doble verde → merge con bump (Regla 1) → release → docs (R3), SIN esperar validación del usuario entre prioridades; el checklist unificado §2 cierra todo en UNA sesión al final.
