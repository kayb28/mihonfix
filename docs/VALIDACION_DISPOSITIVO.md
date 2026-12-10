# VALIDACIÓN EN DISPOSITIVO — T6 (máquina de estados de página)

> **Nota de clasificación (2026-12-09, limpieza docs fase 2):** la cabecera de
> este archivo (T6, build `c2de25f`, 25/11) es el **encargo original** con el que
> nació el documento y se conserva tal cual. El estado vigente de validación
> vive en la **cola**: V17 (CICLO 2, paginado L2R/R2L), V18 (Fallo J),
> «Doble página» A11 (fork.63) y la **ronda «GLES» sobre `v0.21.3-fork.69`**
> (CICLO LIVE ciclo 2, PR #79), más el **CHECKLIST UNIFICADO DE CIERRE**
> (ORDEN COMPLEMENTARIA §2, una sesión sobre la última release del bloque).
> La build vigente para instalar es `v0.21.3-fork.69`, no la `c2de25f` de
> esta cabecera.

**Build:** `MihonFix-0.21.3-build-c2de25f-arm64.apk` · sha256 `1428beb316184ea7e559705471a0f17e52219d71732b8750bcd7b1defda2cf43` · firma estable verificada (cert SHA-256 `DE7889F3…D1296AD0` — instala ENCIMA, sin desinstalar)
**Encargo:** T6a cableado de `ViewerPageStateMachine` · **CI verde:** run 45647679860 (15:39 UTC) en `feat/t6-page-state-machine-wiring` (`c2de25f`, 197 tests) — rama sin mergear a `main` hasta checklist aprobada
**Estado del agente:** **ESPERANDO VALIDACIÓN EN DISPOSITIVO** — el cierre de T6 lo firma el usuario con esta checklist. La CI verde NO sustituye al dispositivo.

> Reglas antes de empezar:
> - **Instalar sin desinstalar** la build anterior (misma firma; si el instalador pide desinstalar, NO continuar y anotarlo).
> - Cada punto: marcar **OK** o **FALLO** y, si hay algo raro, describirlo en la línea de notas. Un FALLO abre ciclo correctivo aparte — no se parchea sobre la marcha.
> - Los puntos 6–8 son los tests de migración del informe de auditoría (sección 4), plegados aquí para hacerlos con el dedo, sin leer código.

---

## 1. Instalación encima de la actual

- [ ] El APK se instala **sin pedir desinstalar** la versión anterior.
- [ ] La app abre y la biblioteca está intacta (mangas, capítulos leídos, fuentes).
- Notas: ____________

## 2. Visor STOCK: paridad total

- [ ] Abrí un manga en modo STOCK (el de siempre) y leí un capítulo entero.
- [ ] El comportamiento es idéntico al de la build anterior: carga de páginas, scroll, transición de capítulo.
- Notas: ____________

## 3. Visor HQ: paridad total

- [ ] Cambié a HQ y leí un capítulo entero.
- [ ] Idéntico a la build anterior: sin pantallas de error nuevas, sin páginas que tarden más de lo normal.
- Notas: ____________

## 4. Visor EXPERIMENTAL (androidx.webgpu): lectura normal + degradación esperada

- [ ] Abrí un capítulo entero en EXPERIMENTAL y se leyó de punta a punta.
- [ ] Zoom con doble toque (fit ↔ 2.5×), swipe para pasar página: igual que antes.
- [ ] Si el visor «bajó solo» a HQ en algún momento, anotar CUÁNDO pasó (es esperado tras 3 fallos de página seguidos — circuit breaker; si no bajó, mejor).
- Notas: ____________

## 5. Reintento por tipo de fallo (T6a) — solo lo provocable en pantalla

- [ ] **Corte de red a mitad de carga:** con una página cargando, activé modo avión → la página muestra el error; desactivé el avión y toqué **Reintentar** → la página carga. (Puede que se reintente sola antes de tocar nada — anotar si pasó.)
- [ ] **Retry manual siempre funciona:** en la misma situación, el botón Reintentar carga la página aunque la carga se haya cortado varias veces seguidas.
- [ ] **Cancelación sin reintento automático:** corté una carga a mano (salir del capítulo y volver rápido, o cancelar desde la notificación de descarga si aplica) → la página **no** se queda reintentando sola en bucle; queda en error o carga normal al re-presentarse.
- Notas: ____________

## 6. Guard remake (M1) — obra homónima sin metadatos

- [ ] En migración, busqué un título que tenga un remake u otra obra con el **mismo nombre exacto** en otra fuente, donde esa fuente no da autor/géneros.
- [ ] La candidata aparece en la lista **para revisión** con la marca de «sin datos» y **NO** está preseleccionada en el lote (el sistema no la migra solo).
- Notas: ____________

## 7. Guard autor coreano (M4) — hangul vs romano

- [ ] Elegí una obra donde una fuente lista el autor en hangul (por ejemplo «김도») y otra en latino («Kim Do»).
- [ ] El veredicto de migración cuenta el autor como **coincidente** (la línea de veredicto incluye Autor) — ya no es falso negativo.
- Notas: ____________

## 8. Doble toque en migración masiva

- [ ] Toqué «migrar» dos veces muy rápido en la migración masiva → una sola corrida, conteos del diálogo coherentes (intentados = candidatos reales, no duplicados).
- Notas: ____________

## 9. Espacio libre

- [ ] Cualquier otra cosa que notaste rara en esta build (aunque parezca menor):
- Notas: ____________

---

**Resultado global:** ☐ todo OK · ☐ hay fallos (listar números de punto) · Fecha de la prueba: ______ · Build probada: sha256 terminación `…da2cf43`

---

# RONDA 2 (fijada) — tras el ciclo correctivo R1–R4

**Build de esta ronda:** `MihonFix-0.21.3-build-ce3db2d-arm64.apk` · sha256 `301878217561e9d8f122c9fdb4acb3f28460e620655f922061a0f7a417d6709b` · firma ESTABLE verificada (cert `DE7889F3…D1296AD0`, instala ENCIMA) · CI verde run 45698019408 (20:45 UTC, `ce3db2d`, incluye el endurecimiento R3) · **Cambios:** fix del drift +1 (Fallo B) y aclaración del zoom (Fallo A: en modos continuos el visor experimental nunca tuvo zoom — feature de fase futura; en modo paginado sí zoomea).
**Nota:** el fix del drift toca solo el visor experimental CONTINUO. STOCK y HQ no cambiaron; los puntos de migración no se repiten (respaldados por unit tests, decisión del usuario).

## 1. Zoom en EXPERIMENTAL — MODO PAGINADO (L2R / R2L / vertical)

- [ ] Pellizco: zoomea sobre el punto de los dedos, hasta 4×.
- [ ] Doble toque: alterna ajustado ↔ 2.5× sobre el punto tocado.
- [ ] Con página ampliada: arrastrar con un dedo mueve la página (pan).
- Notas: ____________

## 2. Zoom en EXPERIMENTAL — MODO CONTINUO (webtoon / vertical continuo)

- [ ] (Informativo, no es fallo nueva) El zoom NO está disponible en este modo del visor experimental — confirmar que el scroll normal funciona bien.
- Notas: ____________

## 3. Drift: abrir el MISMO capítulo 5 veces seguidas sin moverse — DOS contenidos

**Regla:** misma página de partida las 5 veces; ÚNICA excepción — si el final del capítulo ya entra en la pantalla justo al abrir, un avance a la última página y luego estable (no cuenta como fallo; anótalo en notas).

- [ ] **(a) El capítulo que daba el fallo original** (vertical continuo, páginas normales): anota la página (____) → abre en la MISMA página las 5 veces.
- [ ] **(b) Un webtoon de tiras largas** (páginas MÁS ALTAS que la pantalla): anota la página (____) → abre en la MISMA página las 5 veces.
- [ ] En EXPERIMENTAL paginado: ídem con cualquiera de los dos (____).
- Notas: ____________

## 4. Regresión rápida

- [ ] Un capítulo en STOCK y uno en HQ: comportamiento idéntico al de siempre.
- [ ] Avión a mitad de carga → página falla → quitar avión → Reintentar carga.
- Notas: ____________

## 5. Notas libres

- [ ] Cualquier otra cosa rara:
- Notas: ____________

**Resultado global:** ☐ todo OK · ☐ hay fallos (números de punto) · Fecha: ______ · Build probada: sha256 terminación `…d6709b`

---
# RONDA 3 (pendiente) — rutas WebView + tira larga + pasada en calma (correctivo I1, ajustada por orden del usuario 2026-12-02)

**Estado (orden del usuario, firmada 2026-12-02 UTC, §3):** versión AJUSTADA a la disponibilidad real — SUSTITUYE a la Ronda 3 del 2026-11-30 (la build df543f9 NO incluye el PR #21/Fallo F; esta ronda se ejecuta sobre la NUEVA build corregida que sí lo trae). El USUARIO la ejecutará en su teléfono y reportará resultados; las 2 filas F4 de `docs/PROBLEMAS.md` se cierran SOLO con su OK explícito. Si la ronda destapa un fallo de código, se escala con propuesta — no se parchea nada sin orden.

**Build de esta ronda:** la corregida `v0.21.3-fork.41` — `MihonFix-0.21.3-build-1888789-20261130-2003-arm64.apk` (release **`v0.21.3-fork.41`**, run `46502031689` — tren de merges #22→#26→#21→#23→#25→#20→#41→#42→#43 + bump 40→41 `beafcf272` + fix de integración `1888789`; sha256 `8f65446bdcab533c86bb84cdddd27a2d44eb23c2cd8825a399f925d79e11e527` triple verificado 3/3, 35.272.914 bytes, cert `DE7889F3…D1296AD0` ESTABLE verificado con `scripts/verify_apk_signature.py` — instala ENCIMA de la df543f9 sin desinstalar; artefacto `INSTALAR-1888789b49a…`). **Incluye el Fallo F** (fix `LongStripFitPolicy` = fit-ancho con ventana y pan, mecanismo del HQ), el Fallo G, T-C, T-D, P8-fixes y P10 (ver bloque 📲 de la entrega).

**Reglas antes de empezar:** instalar sin desinstalar la build anterior (misma firma; si el instalador pide desinstalar, NO continuar y anotarlo); cada punto se marca OK o FALLO con notas; un FALLO abre ciclo correctivo aparte — no se parchea sobre la marcha.

## W1/W2 — disparo ampliado del motor secundario: VALIDADOS POR USO REAL

**Evidencia de campo (uso diario, etiquetada honestamente como tal, orden §3):** el usuario ve CON FRECUENCIA el aviso «consulta resuelta con motor secundario» en su uso diario — el disparo ampliado (W1: todo fallo, no solo 403/503; W2: excepciones de red) funciona en la práctica.

**Confirmación puntual (1 minuto, opcional pero recomendada):**
1. Cualquier **búsqueda global** (Examinar → búsqueda global de un título cualquiera).
2. Observar: los fallos REALES de fuentes se muestran como **error** (la fuente con su mensaje), NO como «sin coincidencias» — la búsqueda no convierte un fallo en vacío (W2).

## W4 — guardas del motor secundario, con una fuente «caída» (10-15 min)

Preparación — crear la fuente muerta:
1. Examinar → Fuentes → cualquier fuente con sitio: **mantener pulsada → «Editar dominio»** (o Examinar → Extensiones → [extensión] → sección «Editar dominio» → fila del sitio — la entrada nueva del Fallo G).
2. Pegar como URL nueva: `http://muerta-prueba.invalid` → **Guardar**. Esa fuente queda «caída» (el host .invalid no resuelve nunca).
3. NO usar modo avión (W3: exención deliberada — sin conectividad el motor secundario no se dispara y la prueba no mide nada).

Comprobaciones sobre esa fuente (varias peticiones seguidas — abrir el catálogo de la fuente, buscar, refrescar):
1. **Un solo intento WebView por petición, sin estallidos**: en ~6 peticiones seguidas NO se acumulan decenas de intentos (las guardas de `WebViewFallbackPolicy`: bloqueo por host + enfriamiento).
2. **Enfriamiento (~10 min) sin aviso**: tras un intento fallido, las peticiones siguientes DENTRO de los ~10 minutos NO muestran el aviso «consulta resuelta con motor secundario» (el fallo llega directo, sin gastar WebView).
3. **El Retry manual funciona SIEMPRE**: botón reintentar en el error → la petición se lanza (puede fallar otra vez — lo que se prueba es que responde, no que resucite un host muerto).
4. **Al terminar: BORRAR la regla de dominio** (misma puerta → «Eliminar regla» o el diálogo → borrar). La fuente vuelve a su dominio real.

## Tira larga en EXPERIMENTAL — Fallo F con ventana y pan (nuevo, orden §3)

1. Abrir un capítulo con una **página/tira ultra-alta** (la misma webtoon larguísima del reporte, o cualquier tira ≥30000 px) en modo **paginado EXPERIMENTAL**.
2. La página se lee **al ANCHO de la pantalla, nítida** (no comprimida a la altura completa): ventana abierta en la parte SUPERIOR de la tira.
3. Arrastrar vertical: la ventana recorre la tira hasta el final, **sin huecos** arriba ni abajo; la página siguiente abre en su tope.
4. En el borde inferior, seguir deslizando hacia arriba → pasa página; en el superior, deslizar hacia abajo → página anterior. (El pase ocurre SOLO en el borde de la ventana.)
5. Repetir en modo **continuo EXPERIMENTAL (webtoon)**: mismo tamaño de lectura (sin cambios — la policy solo toca el paginado).
6. Comparar la misma página en HQ: legibilidad equivalente.

## Pasada en calma (opción b) — pantalla de errores de actualización (15-20 min)

Con la misma fuente muerta de W4:
1. Poner en la biblioteca **algunos títulos suyos** de esa fuente (2-3 bastan; favoritos, visibles en la lista).
2. Lanzar **actualización de biblioteca** (o «Actualizar biblioteca según filtros» — nueva acción del menú, T-D) con esas obras en alcance.
3. Al terminar, abrir la **pantalla de errores de actualización**: los títulos que se recuperan **desaparecen al instante** de la lista; los que no, **conservan error fresco**.
4. **SIN acumulación de errores viejos entre corridas**: repetir la actualización — los errores que ya no aplican NO se suman a los de antes (el bug de acumulación está corregido desde el 09/11; si reaparece, es un FALLO NUEVO a reportar).
5. Con el botón **«Reintentar títulos con error»** (T-C): el lote cubre EXACTAMENTE la lista visible y el aviso final dice «N reintentados: M bien, K siguen fallando».

**Si por cualquier motivo no procede ejecutarla ahora, se difiere y la fila queda abierta** (orden §3).

## Ronda 3 v3 (fork.42) — Fallo F ciclo 2 (pendiente; ABSORBIDA por la ronda «Regresiones R1/R2 del visor» de abajo: su punto (3) es el punto 3 de esa ronda)

Build `MihonFix-0.21.3-build-251b7cf-…-arm64.apk` (release `v0.21.3-fork.42`). Checklist = §4 de `docs/INFORME_FALLO_F_CICLO2.md`: (1) misma tira de LectorTaurus en EXPERIMENTAL paginado — ¿ventana al ancho o comprimida?; (2) si comprimida, ¿apareció el aviso «El visor experimental no puede dibujar…»? (con aviso = sesión degradada → logcat; sin aviso = ruta de colocación → escalar); (3) probar el modo continuo EXPERIMENTAL con la misma tira (pendiente de (c) del diagnóstico); (4) opcional: píxeles alto/ancho de la tira (si cabe en el aspecto de la pantalla ≈2,17, el ajuste-entero es por diseño E3 y la decisión es de producto, §3 del informe).

---

# PORTADAS — actualización de biblioteca con «Actualizar automáticamente los metadatos» desactivada (fix portadas A′, pendiente de build)

**Estado (orden del usuario firmada 2026-12-02 UTC, §3):** el fix vive en la rama `fix/portadas-refresco` (PR SIN MERGE hasta orden); esta checklist se ejecuta sobre la PRIMERA build que incluya ese merge. Hasta entonces queda pendiente, y la fila «Portadas se refrescan con la opción desactivada (actualización de biblioteca)» de `docs/PROBLEMAS.md` solo se cierra con este OK.

**Qué cambia para el usuario:** con la opción desactivada (es el valor por defecto), actualizar la biblioteca ya NO re-descarga portadas aunque la fuente cambie la URL (rotación de tokens de CDN). La portada se refresca solo (a) con la opción activada, al actualizar la biblioteca, o (b) al refrescar el título a mano (deslizar hacia abajo en la pantalla del manga). Cada cambio de URL que se descarta deja una línea INFO en logcat con el prefijo `CoverRefreshPolicy:`.

**Reglas antes de empezar:** instalar sin desinstalar la build anterior (misma firma); cada punto se marca OK o FALLO con notas; un FALLO abre ciclo correctivo aparte — no se parchea sobre la marcha.

## P1 — Opción desactivada: la actualización de biblioteca no toca las portadas

Preparación: Ajustes → Biblioteca → **«Actualizar automáticamente los metadatos» DESACTIVADA**.

- [ ] Abrir la biblioteca y esperar a que todas las portadas estén cargadas (ninguna en «cargando»).
- [ ] Lanzar **Actualizar biblioteca** con conexión (o esperar a la actualización automática).
- [ ] Al terminar, NINGUNA portada se ha vuelto a descargar: no aparece el marcador de recarga en ninguna, y las portadas siguen en pantalla al instante. (Opcional: Android → Uso de datos → MihonFix no suma descargas de imágenes de la biblioteca.)
- [ ] Repetir la actualización 2 veces más: mismo resultado.
- Notas: ____________

## P2 — El log de diagnóstico (qué fuente rota URLs)

En un PC: `adb logcat | grep CoverRefreshPolicy` mientras se lanza una actualización de biblioteca con la opción desactivada.

- [ ] Si alguna fuente cambia la URL de la portada, aparece una línea `CoverRefreshPolicy: COSMETIC thumbnail URL change not applied for manga <id> ("<título>", source <id>, host <host>): …` (o `REAL` si cambió la ruta o el host). Anotar fuente(s) y host(es): ____________
- [ ] (Informativo) Si no aparece ninguna línea, ninguna de las fuentes instaladas rotó URLs en esa corrida — la comprobación de P1 sigue siendo válida.
- Notas: ____________

## P3 — Controles: las dos rutas que SÍ refrescan

- [ ] **Refresco manual:** en la pantalla de un título (mejor uno que haya salido en P2), deslizar hacia abajo → la portada se actualiza aunque la opción siga desactivada.
- [ ] **Opción activada:** activar «Actualizar automáticamente los metadatos», lanzar una actualización de biblioteca → los cambios de URL se aplican (portadas al día, sin líneas «not applied» en el log). Al terminar, volver a DESACTIVAR.
- [ ] **Portada personalizada:** en un título con portada elegida por el usuario, tras una actualización de biblioteca la portada personalizada se conserva.
- Notas: ____________

**Resultado global:** ☐ todo OK · ☐ hay fallos (números de punto) · Fecha de la prueba: ______ · Build probada: sha256 terminación `…______`

---

## Regresiones del visor (tras el fix del Fallo F) — ronda del visor a 4 puntos (pendiente; enmienda v2)

**Build:** la que incluya el merge del fix `fix/regresiones-visor-r1r2` (anunciada en su bloque 📲). **Encargo:** orden del usuario firmada 2026-12-02 UTC «regresiones visor R1/R2: fix + build» + enmienda v2 (re-chequeo del usuario: las líneas son ENTRE CAPÍTULOS). **Estado:** COMPLETADA — OK del usuario (2026-12-02, build `v0.21.3-fork.44`, merge del PR #48). La ronda del visor pasó a 4 puntos (absorbió la «Ronda 3 v3» de arriba).

- [x] **1. Gap entre capítulos (síntoma principal, enmienda v2)**: en EXPERIMENTAL continuo con el ajuste «Gap» a 0 (default), cruzar las fronteras ENTRE capítulos (los mismos dos títulos comprobados) → SIN banda ni línea negra en ninguna frontera. Subir «Gap» por encima de 0 → aparece la banda del ajuste (no fija).
- [x] **2. R2 — restaura la posición**: leer a mitad de una tira (en continuo y en paginado), salir del capítulo y reentrar → el lector vuelve a la PÁGINA guardada (anclada por su tope), NO cae a la primera página.
- [x] **3. Tira larga sin regresión (REGLA DURA)**: la tira se sigue leyendo AL ANCHO con ventana y pan, sin compresión — checklist «Tira larga en EXPERIMENTAL — Fallo F con ventana y pan» de arriba, puntos 1-6.
- [x] **4. Describir la línea en fronteras (cierra la condición de visibilidad)**: con la build del fix, describir qué queda en las fronteras ENTRE capítulos y entre páginas DENTRO del capítulo, con y sin rayas (¿línea fija o banda? ¿ancho?) — cierra la condición documentada en la nota fechada del informe.

**Notas:** V4 sin observaciones — el usuario no reportó líneas en fronteras ni dentro de los capítulos; la condición de visibilidad documentada en el informe queda como teoría (no se necesitan más datos).

**Resultado global:** ☑ todo OK · Fecha de la prueba: 2026-12-02 · Build probada: `v0.21.3-fork.44` (sha256 terminación `…f803be`)

## R2b — salto al primer desliz tras volver a la app (ronda del visor punto V5; PR sin merge)

**Build:** la que incluya el merge del fix `fix/regresion-visor-r2b` (anunciada en su bloque 📲) — fork.48 ya la lleva y **fork.49 también**: la orden de merge #59 valida V5+5b en la MISMA sesión sobre fork.49. **Encargo:** orden del usuario firmada 2026-12-02 UTC «R2b (variante de R2, disparador app-reentry)» + enmienda v2 (teoría del usuario + repro «solo ocurre una vez»). **Estado:** PENDIENTE — el OK del usuario cierra la fila (uso diario / ronda V5). V1–V4 siguen vigentes (no regresar).

- [ ] **5. R2b — primer desliz tras volver a la app**: en EXPERIMENTAL continuo, dejar un capítulo a MITAD (tiras largas idealmente) → SALIR de la app (barrida de memoria ideal; también vale ir a inicio y volver) → volver a entrar y abrir el capítulo (abre en la página guardada, como hasta ahora) → **el PRIMER DESLIZ de pantalla NO salta a las primeras páginas**: se queda donde estaba, y las páginas de arriba van creciendo SIN mover lo que se lee.
- [ ] **5b. La posición no se pierde**: tras varios deslices (arriba y abajo, durante la carga), salir del capítulo y reentrar → vuelve a la página guardada, no a la primera (el salto ya no reporta páginas tempranas).

**Notas:** el disparo es el gesto (cancela el ancla de restauración) con las páginas de arriba aún placeholder — el informe (`docs/INFORME_REGRESION_VISOR_R2B.md`) detalla las dos rutas de reentrada y la gravedad (el salto guardaba la posición mala).

## S1 — cap. 373 de «Subiendo de Nivel 10.000 años» legible sin comprimir (ronda del visor punto V6)

**Build:** `v0.21.3-fork.49` (release del merge PR #59 — merge-commit `66a84894a` con el bump 48→49 DENTRO del commit de integración; anunciada en su bloque 📲). El ciclo 1 (PR #58 → fork.48) quedó en la historia: re-reporte del usuario tras fork.48 (con las capturas de la repro original, tomadas antes del release) → ciclo 2. **Encargo:** orden del usuario firmada 2026-12-04 UTC «S1: páginas largas comprimidas» + enmienda v3 + repro (JPEG 800×49740, archivo fuente INTACTO verificado; HQ/stock BIEN, solo EXPERIMENTAL comprime); **ciclo 2:** orden 2026-12-04 «busca y aplica soluciones + toma en cuenta el trabajo del repo base de mihon» + orden «merge #59 + release» con la corrección de atribución (el PR upstream mihon #3190 se CERRÓ SIN MERGE — la lección es del PR; el STOCK lo protege su propio decoder de strips). **Estado:** PENDIENTE — el OK del usuario cierra la fila (uso diario / V6). V1–V4 (+V5 con R2b) siguen vigentes.

- [ ] **6. S1 — la página larga legible, sin comprimir, en AMBOS modos del EXPERIMENTAL**: cap. 373, pág. 2 (JPEG 800×49740) — en paginado Y en continuo: fit-ancho con ventana y pan (la página descargada sirve de referencia de tamaños), JAMÁS la tira entera encajada en la ventana. **Anotar cómo se ve: más SUAVE que en HQ (degradación diseñada — el fallback BitmapFactory entró porque el decoder nativo no colaboró en ese contexto) o NÍTIDA como en HQ (el decoder entregó bien el frame completo)** — ese dato decide la causa nativa runtime sin logcat. Si saliera comprimida: capturar `adb logcat | grep "page 2:"` — el fix deja los 3 valores (reales del archivo vs informadas por el decoder vs usadas por la colocación) y la línea del fallback en cada divergencia.
- [ ] **6b. Páginas normales bit a bit**: el resto del capítulo y un capítulo normal (páginas ~800×1200) sin cambios de conducta ni logs por página.

**Ciclo 3 (orden 2026-12-05, rama `fix/fallo-s1-ciclo3`, PR ABIERTA sin merge):** VERIFICADO en código — la «compresión sin cambios» del continuo venía de la COLOCACIÓN (piso de aspecto 0.05 = techo de 20× el ancho de tira), no del decoder; la V6 se ejecuta sobre la build que incluya el merge del ciclo 3, y ahora hay observatorio SIN adb:

- [ ] **6c. S1DIAG (nuevo, opcional pero decisivo):** ajustes del lector (en modo tira) → «Diagnóstico S1 (páginas largas)» ON → abrir la pág. 2 del cap. 373 → «Compartir diagnóstico S1» → pegar el texto en el chat. La línea `decode route=…` + las de colocación (`continuo aspect=…` / `paginado frame=…`) responden la causa nativa runtime SIN PC y dejan la fila [I] cerrada con datos.

**Notas:** el diagnóstico (mapeo de pipelines HQ/EXPERIMENTAL/stock con anclas) está en `docs/INFORME_S1_PAGINAS_LARGAS.md`; la divergencia exacta entre «el que funciona» y «el que falla» la decide el log en dispositivo — el fix la instala. Ciclo 2 (informe §4): la confianza ahora se mide contra la cabecera REAL del archivo y un frame NO proporcional JAMÁS se coloca (guarda de proporcionalidad + fallback BitmapFactory proporcional) — si aún comprimiera, el logcat de «page 2:» mostraría además la línea del fallback con sus valores.

**Ciclo 4 (orden 2026-12-05 «port del mecanismo del visor HQ», MERGEADO — PR #61 → `v0.21.3-fork.51`):** re-reporte tras fork.50 (las gigantes del cap. 373 EN NEGRO, solo la ruta por regiones) — la V6 se ejecuta sobre **fork.51**, con criterio BINARIO: **OK = págs. 2 y 3 (800×49740 y 800×48309) se ven CON PÍXELES REALES en AMBOS modos del EXPERIMENTAL, igual que en HQ; NO OK = negro, comprimido o con artefactos.** Páginas normales bit a bit (6b) y V5+5b (R2b) sin regresión. El 6c gana fuerza: la línea de ruta ahora trae el `deviceLimit` REAL del teléfono y cada banda su «texture ok/failed, device limit N» — un volcado con S1DIAG ON responde cualquier duda restante sin PC. (2026-12-04 21:05 UTC)

**Ciclo 5 (orden 2026-12-05 «techo efectivo de banda = default del HQ» + ENMIENDA v1, MERGEADO — PR #62 → `v0.21.3-fork.52`):** el volcado S1DIAG de fork.51 (18:02/18:08) demostró que el ciclo 4 no cambió el techo EN ESTE dispositivo (límite REAL = 16384 = la reclamación; bandas 800×16384 «texture ok» jamás dibujadas) y el ÚNICO diferencial con el HQ es su default EFECTIVO 4096. La V6 se ejecuta sobre **fork.52** (techo 4096 + presupuesto 16 → p2 = 13 bandas, p3 = 12), mismo criterio BINARIO: **OK = págs. 2 y 3 CON PÍXELES REALES en AMBOS modos del EXPERIMENTAL, igual que en HQ; NO OK = negro, comprimido o artefactos** — y decide una ENCRUCIJADA predefinida (RUTA A: cierre de filas S1 y Fallo I + regla de inversión acotada; RUTA B: el kill-switch deja la página como fork.49 y el EXPERIMENTAL pasa a condición de RETIRADA a decisión del usuario). El volcado 6c trae además `bandCeiling=N` (el techo usado por la ruta) junto al `deviceLimit` real. (2026-12-04 22:05 UTC)

**RUTA B (orden 2026-12-05 «kill-switch de la ruta por regiones + garantía de 1 tesela», MERGEADO — PR #63 → `v0.21.3-fork.53`):** la V6 sobre fork.52 dio NO OK con ancla (volcados S1DIAG 2026-12-04 22:26/22:55 + BUILD-INFO fork.52: 25/25 bandas «texture ok», colocación correcta, CERO errores, NEGRO persiste → la hipótesis del ciclo 5 falsada; solo lo full-frame de 1 tesela dibuja en este dispositivo). La **V7** se ejecuta sobre **fork.53** (kill-switch de la ruta por regiones + garantía de EXACTAMENTE 1 tesela): **OK = págs. 2 y 3 del cap. 373 VISIBLES CON PÍXELES en AMBOS modos del EXPERIMENTAL, JAMÁS negras — suavidad ≈200 px de ancho efectivo ACEPTADA POR ORDEN FIRMADA (RUTA B garantiza VISIBILIDAD, no paridad); fit-ancho + ventana/pan intactos (misma geometría).** 6b: páginas normales bit a bit · V1–V5 sin regresión · HQ/STOCK paridad. 7c: el volcado S1DIAG muestra «route=full-frame (kill-switch RUTA B) tiles=1» y el salto «frame WxH > 1 texture → sample=4 → 200×12435/200×12078». NO OK = negro, aspecto comprimido o artefactos → ciclo correctivo aparte, sin parches sobre la marcha. La decisión §6 (RETIRADA del EXPERIMENTAL: a/b/c) queda en manos del usuario, aparte. (2026-12-05 02:20 UTC)

## Fallo H — estabilidad del sistema al cambiar el modo de lectura (V8, DOBLE DISPOSITIVO)

**Build:** `v0.21.3-fork.54` (release del merge PR #64 — merge-commit `8c21813ed` con el bump 53→54 DENTRO del commit de integración; anunciada en su bloque 📲). **Encargo:** Prioridad 1 de la ORDEN CONSOLIDADA ÚNICA del usuario (firmada 2026-12-05 UTC) — lo más severo abierto: rompe la sesión del teléfono, no una página (cambiar el modo en EXPERIMENTAL trababa los gestos, forzaba el cierre de la app y reiniciaba SystemUI; NO ocurre en HQ). **Estado:** CERRADO — OK del usuario en V8 (2026-12-05, «confirmo el error h está resuelto», sobre fork.54 en el POCO F6). Pad X1: pendiente anotada, cubierta por el checklist unificado de cierre (ORDEN COMPLEMENTARIA §2). **Dispositivos:** POCO F6 (referencia [V]) y Poco Pad X1 (sin probar: registrar deviceLimit y surface en el volcado si se comparte).

- [ ] **1. Diez o más cambios de modo consecutivos en EXPERIMENTAL**: abrir un capítulo → ajustes del lector → cambiar el modo de lectura 10+ veces seguidas (L2R → R2L → vertical → webtoon → continuo → repetir) → en cada cambio la página se redibuja y el lector sigue respondiendo.
- [ ] **2. Sin daño colateral**: sin traba de los gestos de salida/retroceso (el back del sistema SIEMPRE responde), sin cierre FORZOSO de la app (al salir queda en 2.º plano), sin reinicio de SystemUI (widgets e iconos sin recargar, sin pantalla negra momentánea), sin pérdida de caché de apps en 2.º plano.
- [ ] **3. deviceCount estable (opcional pero decisivo)**: ajustes del lector → «Diagnóstico S1 (páginas largas)» ON → hacer los cambios de modo → «Compartir diagnóstico S1» → las líneas «H-fuga: start …» muestran `deviceCount=1` / `device reusado` en TODOS los cambios (el dispositivo GPU se reusa; jamás crece por cambio de modo).
- [ ] **4. Regresión rápida**: páginas normales bit a bit · V1–V5 (R2b: salir a mitad → volver → primer desliz sin salto) · HQ/STOCK como siempre · gigantes del cap. 373 visibles (V7 vigente, suavidad ≈200 px firmada).

## V9 — P2 kill-switch por modo: gigantes NÍTIDAS nativas en el horizontal; tira visible, jamás negra

**Build:** la ÚLTIMA release del bloque que incluya el merge de `fix/p2-killswitch-por-modo` (hoy `v0.21.3-fork.55`, merge PR #65 — merge-commit `{MERGE_SHA}` con el bump 54→55 DENTRO del commit de integración; anunciada en su bloque 📲). **Encargo:** Prioridad 2 de la ORDEN COMPLEMENTARIA §1 (kill-switch por modo — tras V8 OK del usuario y el cierre de Fallo H). **Estado:** MERGEADO — se valida en el CHECKLIST UNIFICADO de cierre (§2, sobre la última release del bloque), junto con V8 en Pad X1 y las regresiones V1–V8.

- [ ] **1. Horizontal L2R/R2L — gigantes NÍTIDAS nativas**: cap. 373 de «Subiendo de Nivel…» (págs. 2-3 y sucesivas gigantes) en L2R y luego R2L del EXPERIMENTAL → dibujadas como el HQ las dibuja: NÍTIDAS, aspecto correcto, JAMÁS suaves a ≈200 px, JAMÁS negras — la calidad nativa de fork.52 vuelve al horizontal.
- [ ] **2. Tira vertical — visible, jamás negra**: los mismos gigantes en webtoon, continuo vertical y paginado vertical → VISIBLES con la suavidad ≈200 px firmada de RUTA B (garantía de 1 tesela intacta), jamás negras.
- [ ] **3. Volcado coherente por modo (S1DIAG ON)**: «Diagnóstico S1» ON → abrir el capítulo en cada modo → «Compartir diagnóstico S1» → cada línea de ruta trae `mode=l2r|r2l|vertical|webtoon|continuous` y su `route`/`tiles` COHERENTES con ese modo (horizontal → `route=region tiles=13/12` con bandas al techo; verticales → `route=full-frame (kill-switch RUTA B) tiles=1`).
- [ ] **4. Regresión rápida**: páginas normales bit a bit · F/gap/pan intactos · restore (R2b: salir a mitad → volver → primer desliz sin salto) · HQ/STOCK como siempre · 10 cambios de modo seguidos sin trabas (Fallo H cerrado se mantiene, V8 vigente).

## V10 — P4 «Actualizar según filtros» funcional por cada filtro + contador «X de Y» completo

**Build:** la ÚLTIMA release del bloque que incluya el merge de `fix/p4-filtros-funcionales` (hoy `v0.21.3-fork.56`, merge PR #66 — merge-commit `{MERGE_SHA}` con el bump 55→56 DENTRO del commit de integración; anunciada en su bloque 📲). **Encargo:** Prioridad 4 de la ORDEN COMPLEMENTARIA §1 (checklist §2 V10). **Estado:** MERGEADO — se valida en el CHECKLIST UNIFICADO de cierre (§2, sobre la última release del bloque).

- [ ] **1. Cada filtro FUNCIONAL**: con cada filtro de la biblioteca activo uno a la vez (Descargados, No leídos, En curso, Marcados, Completados, Error de actualización) → «Actualizar según filtros» → el snackbar dice el nº del filtro y la notificación actualiza ESE nº COMPLETO — incluidos «Completados» y «No leídos» (antes quedaban en 0 por las restricciones de auto-actualización).
- [ ] **2. Contador «X de Y» completo hasta el último ítem**: la notificación muestra «X de Y títulos» que LLEGA a «Y de Y»; si hubo fallos transitorios, la segunda pasada en calma muestra su PROPIO contador «X de C» (C = reintentos) en vez de quedarse clavado.
- [ ] **3. Pacing intacto**: en colas grandes de una misma fuente el ritmo sigue suave (sin ráfaga, como hoy).
- [ ] **4. Sin regresión**: la actualización global (todas/categoría/fuente) sigue aplicando sus restricciones de siempre y su conteo queda como hoy.

## Atajos de launcher (A1 — «Seguir leyendo» / «Última fuente», PR sin merge)

**Build:** la que incluya el merge de `feat/a1-atajos-launcher` (anunciada en su bloque 📲). **Encargo:** orden del usuario firmada 2026-12-02 UTC, PARTE B tramo 1 (A1). **Estado:** pendiente.

- [ ] **1. «Seguir leyendo»**: long-press del icono de la app → el atajo «Seguir leyendo» abre los DETALLES del último manga leído (con su título en el label largo).
- [ ] **2. «Última fuente»**: navegar un catálogo de una fuente (p. ej. MHScans), salir, long-press del icono → el atajo «Última fuente» abre el CATÁLOGO de ESA fuente (no la pestaña genérica).
- [ ] **3. Se actualiza solo**: leer otro manga (o navegar otra fuente), salir de la app y reabrirla → los atajos apuntan al nuevo destino sin reinstalar.
- [ ] **4. Sin historial/fuente**: tras vaciar el historial (o con fuente desinstalada) el atajo correspondiente DESAPARECE del long-press (no queda un atajo muerto).
- [ ] **5. Presupuesto del launcher (nota)**: el launcher limita los atajos totales (estáticos + dinámicos); si solo aparece «Seguir leyendo», anotarlo (es el presupuesto del sistema, no un fallo).

## Refresco de trackers (A3 — por lotes con anti-ráfaga, PR sin merge)

**Build:** la que incluya el merge de `feat/a3-refresco-trackers` (anunciada en su bloque 📲). **Encargo:** orden del usuario firmada 2026-12-02 UTC, PARTE B tramo 1 (A3). **Estado:** pendiente. Requiere ≥1 tracker logueado (MAL/AniList/Kitsu…).

- [ ] **1. Disparo**: biblioteca → menú de overflow → «Refrescar trackers» → aparece la notificación de progreso (X / Y) y termina con el resultado «ok · fallos · omitidos».
- [ ] **2. Con conexión**: tras terminar, los contadores de los trackers (web del tracker o pestaña de seguimiento del manga) reflejan el progreso leído en el fork.
- [ ] **3. Sin conexión**: en modo avión, disparar → termina sin colgarse (fallos en el resultado; sin ráfaga: el backoff se ve en que NO hay avalancha de errores por tracker — los omitidos crecen tras agotar el presupuesto).
- [ ] **4. Sin ráfagas**: con biblioteca con varios tracks en un mismo tracker, el refresco tarda (pacing entre lotes de 10 con pausa de 1 s) en vez de disparar todas las llamadas seguidas; sin bans/rate-limits visibles del tracker.

## Barra del lector configurable (A4 — botones de la barra inferior, PR sin merge)

**Build:** la que incluya el merge de `feat/a4-barra-lector` (anunciada en su bloque 📲). **Encargo:** orden del usuario firmada 2026-12-02 UTC, PARTE B tramo 1 (A4). **Estado:** pendiente.

- [ ] **1. Sin tocar nada**: sin abrir ajustes, la barra inferior es IGUAL que antes (los 4 botones: modo de lectura, rotación, crop, ajustes) — el default no cambia nada.
- [ ] **2. Configurar**: Ajustes del lector → General → «Botones de la barra inferior del lector» → quitar «Ajustes» y añadir «Capítulo anterior», «Capítulo siguiente» y «Abrir en WebView» (con un manga de fuente web) → la barra refleja el cambio al volver (en orden fijo: rm/rot/cb/prev/next/wv).
- [ ] **3. Los botones actúan**: capítulo anterior/siguiente saltan de capítulo; WebView abre el capítulo en WebView.
- [ ] **4. En los TRES visores**: repetir 2-3 en STOCK, HQ y EXPERIMENTAL — la barra es común; el EXPERIMENTAL (ciclo R1/R2 cerrado) funciona igual y sin regresiones del visor.
- [ ] **5. Vaciar**: deseleccionar todo → barra sin botones (decisión respetada); reactivar los 4 de siempre.

**Notas:** ____

**Resultado global:** ☐ todo OK · ☐ hay fallos (listar números de punto) · Fecha de la prueba: ______ · Build probada: sha256 terminación `…`

## CHECKLIST UNIFICADO DE CIERRE (ORDEN COMPLEMENTARIA §2 — UNA sesión del usuario, sobre la ÚLTIMA release del bloque P2→P8)

**Build:** la última release del bloque (anunciada en el último bloque 📲 de `docs/CHAT_EQUIPO.md`). **Regla (§1.3):** las validaciones V9–V14 NO se ejecutaron por prioridad — corren TODAS aquí, en UNA sola sesión, junto con la V8 en Pad X1 y las regresiones V1–V8. **Un punto en FALLO abre ciclo correctivo aparte (R9) y NO bloquea el cierre de los puntos sanos.**

- [ ] **1. V8 @ Pad X1 (abre la sesión)**: EXPERIMENTAL → 10+ cambios de modo consecutivos → SIN traba de gestos, SIN cierre forzoso, SIN reinicio de SystemUI, SIN pérdida de caché de otras apps. Opcional decisivo: «Diagnóstico S1» ON → «Compartir diagnóstico S1» → las líneas «H-fuga: …» muestran `deviceCount=1` estable + el `deviceLimit` y surface de la tablet (primera línea base del X1).
- [ ] **2. V9 (P2 kill-switch por modo)**: cap. 373 de «Subiendo de Nivel…» en CADA modo (l2r, r2l, vertical, webtoon, continuous) → gigantes NÍTIDAS como el HQ en l2r/r2l (JAMÁS ≈200 px suaves, JAMÁS negras); verticales VISIBLES jamás negras (≈200 px firmados). Con S1DIAG ON el volcado trae `mode=`/`route=`/`tiles=` COHERENTES por modo.
- [ ] **3. V10 (P4 actualizar según filtros)**: cada filtro funcional (incluidos «Completados» y «No leídos»); contador «X de Y» hasta el último ítem; con fallos transitorios la calma muestra su propio «X de C»; pacing suave; la global/categoría/fuente sin cambios.
- [ ] **4. V11 (P5 miniaturas)**: MISMO set de 50 títulos que en fork.54 → mejora MEDIBLE (menos placeholders pendientes tras un scroll lento hasta el fondo, en igual tiempo).
- [ ] **5. V12 (P6 fuente problemática)**: la fuente problemática re-lista SOLO los ítems relevantes con sus descartes en el log; 3 fuentes sanas SIN un solo falso negativo.
- [ ] **6. V13 (P7 manhua portada=pág.1)**: en HQ, un manhua con portada=pág.1 → la pág. 1 carga al ritmo de las demás.
- [ ] **7. V14 (P8 descargas HQ)**: descargar 5 capítulos en HQ y los mismos 5 en EXPERIMENTAL → duración comparable (cronómetro del teléfono).
- [ ] **8. Regresión V1–V8 completa**: scroll continuo · gap entre capítulos · restore a mitad (R2b: salir → volver → primer desliz sin salto) · portadas · bandas RUTA B · páginas normales bit a bit · 10 cambios de modo en el F6 (Fallo H vigente) · HQ/STOCK paridad.
- [ ] **9. Al OK de todo lo anterior**: se cierran las filas de V9–V14 (S1, Fallo I, «Actualizar según filtros» y las de P5–P8). La decisión §G (menú de `docs/INFORME_MEDICION_P3.md`) queda APARTE, del usuario (C6) — el agente NO la ejecuta sin orden.

Nota: los puntos 4–7 corresponden a P5–P8; si alguna prioridad no llegara a entregarse en el bloque, su punto se anota PENDIENTE aquí mismo y no bloquea los demás.
# P5 — MINIATURAS (V11, punto del checklist unificado §2 — detalle del protocolo)

**Build:** la ÚLTIMA release del bloque (`v0.21.3-fork.57` o posterior — el checklist unificado corre sobre UNA sola build). Diagnóstico anclado: el client global sin `Dispatcher` de OkHttp (default 5 peticiones/host) encolaba los covers de una biblioteca de una sola fuente de 5 en 5; el fix les da un dispatcher dedicado acotado por núcleos (8/host en el F6), sin tocar la cola global (downloader/pacing).

## V11 — mejora MEDIBLE con el MISMO set de 50 títulos

- [ ] Abrir la biblioteca (grid cómodo) y desde arriba scrollear HASTA EL FONDO a ritmo normal; a los ~5 s contar los placeholders que SIGUEN pendientes (la fila gris). Repetir 2 veces y quedarse con la peor cifra. Anotar el número y el nombre de la fuente dominante del set.
- [ ] Repetir el MISMO ejercicio en la build previa al bloque (fork.54) con el mismo set y anotar su cifra (el «antes» del tramo de REGISTRO; si ya lo hiciste, esa cifra vale).
- [ ] «Después» < «antes» con el mismo set = MEJORA MEDIBLE. Si la diferencia no se percibe, anótalo igual — el techo R12 se verifica entonces por el volcado (covers sirviéndose de caché) y la fila abre ciclo aparte (R9).
- [ ] Sin regresión: scroll fluido (sin tropezones nuevos), portadas correctas al entrar en un título (el resto de la cadena de covers no cambió), descargas en curso sin afectación (el downloader usa la cola global, que no se tocó).
- Notas: ____________

**P5 (MERGEADO — PR #67 → `v0.21.3-fork.57`):** la V11 se ejecuta sobre la ÚLTIMA release del bloque (checklist unificado §2): MISMO set de 50 títulos, contar placeholders a los ~5 s en la build previa vs la nueva — mejora MEDIBLE (techo R12: 8 descargas/host en el F6 en vez de 5; la cola global de downloader/pacing intacta). (2026-12-06)

# P6 — BÚSQUEDA: filtro de relevancia (V12, punto del checklist unificado §2 — detalle del protocolo)

**Build:** la ÚLTIMA release del bloque (`v0.21.3-fork.58` o posterior). Contrato: la fuente problemática ya no llena la lista con su catálogo completo; las fuentes sanas no pierden ni UN resultado (tolerancia «al menos un token», stopwords jamás deciden). Opción «Filtrar resultados irrelevantes» en Ajustes → Buscar → Fuentes (default ON). Cada descarte deja línea INFO «SearchFilter:» en logcat (auditable).

## V12 — fuente problemática + tres fuentes sanas

- [ ] En la fuente PROBLEMÁTICA: buscar el título que deseas (el que antes quedaba ahogado en el catálogo completo) → la lista muestra SOLO los resultados que comparten palabras del título buscado (la basura del catálogo entero desaparece).
- [ ] En 3 fuentes SANAS: buscar títulos con ortografía PARCIAL (una palabra del título, con/sin acento) → la lista trae EXACTAMENTE los mismos resultados que antes (ni uno desaparecido).
- [ ] Si un título esperado NO aparece: apaga «Filtrar resultados irrelevantes» en Ajustes → Buscar → Fuentes, repite la búsqueda y confirma que reaparece (falso negativo del filtro → anota el título y la fuente; R9 abre ciclo aparte).
- Notas: ____________

**P6 (MERGEADO — PR #68 → `v0.21.3-fork.58`):** la V12 se ejecuta sobre la ÚLTIMA release del bloque (checklist unificado §2): la fuente problemática lista SOLO resultados relevantes (descartes con línea INFO «SearchFilter:» en logcat) y tres fuentes sanas SIN NI UN resultado perdido (tolerancia «AL MENOS UN token»); opción «Filtrar resultados irrelevantes» en Ajustes → Buscar → Fuentes, default ON. (2026-12-06)

# P7 — HQ: primera página con portada = pág. 1 (V13, punto del checklist unificado §2 — detalle del protocolo)

**Build:** la ÚLTIMA release del bloque (`v0.21.3-fork.59` o posterior). Contrato: el plan inicial del capítulo ya no espera un chunk de UNA página — las primeras 3 páginas se lanzan juntas con el mismo rolling que el visor usa en cada cambio de página.

## V13 — manhua con portada = pág. 1 en HQ

- [ ] Abrir un manhua/manhwa donde la portada y la pág. 1 son la misma imagen, en HQ (paginado y continuo): la pág. 1 aparece al ritmo de las demás (misma espera percibida; sin quedar el capítulo «parado» en la 1 mientras la 2 ya está).
- [ ] Repetir con un capítulo normal (sin portada-página): la 1 no se hace MÁS lenta ni hay tropezones nuevos al abrir (el plan inicial lanza 3 descargas — es el mismo paralelismo que ya ocurría al cambiar de página).
- [ ] Sin regresión: STOCK y EXPERIMENTAL abren capítulos igual que antes (comparten el mismo loader; ningún contrato tocado).
- Notas: ____________
**NOTA V14 (PARADA R8 del P8, 2026-12-06):** el diagnóstico por código no encontró serialización por backend en el downloader (COMÚN a los tres backends — `Downloader.kt:276-299` sin condición de visor) y la única diferencia del HQ es su render/decode (cola serie `WebGpuViewer.kt:228-232`, engine `ca.mpreg:webgpuviewer` caja negra + INTOCABLE R10). **MIDE la V14 igualmente** (5 capítulos, HQ vs EXPERIMENTAL, cronómetro): el dato decide si el delta es real y alimenta la enmienda del usuario (fila P8 reabre con la decisión; R9 si toca ciclo aparte).

# FALLO A «fase zoom» — ZOOM en el EXPERIMENTAL continuo (V15 — DOCUMENTO INSTRUCTIVO del 2026-12-06)

**Build:** la que incluya el merge de `feat/zoom-continuo` (anunciada en su bloque 📲). Contrato: pinch + doble toque + pan en webtoon/vertical continuo experimental — los CUATRO modos con zoom (los paginados ya lo traían de la capa T4). Opción «Zoom en el lector continuo experimental» default OFF en Ajustes → Avanzado → Lector; 1 dedo → scroll/fling inalterado a cualquier zoom.

## V15 — zoom en los 4 modos, sin gestos robados

- [ ] Activar la opción (Ajustes → Avanzado → Lector → «Zoom en el lector continuo experimental») y abrir un manga en EXPERIMENTAL → WEBTOON: pellizco → zoom anclado al centroide (el punto bajo los dedos no se mueve); doble toque → 2,5× sobre el punto tocado; segundo doble toque → vuelve al fit conservando el centro; con zoom, paneo horizontal (2 dedos) SIN márgenes vacíos.
- [ ] Misma rutina en vertical CONTINUO; y en los paginados (L2R/R2L/vertical) el zoom de SIEMPRE sigue intacto (capa T4) — los 4 modos con zoom.
- [ ] 1 dedo → scroll/fling INALTERADO (incluso con zoom activo: el contenido sigue al dedo; el swipe diagonal tras un zoom es un scroll normal — lección Tachimanga). 2 dedos durante un scroll → el drag se cancela y manda el pinch (nunca scroll+zoom a la vez); el dedo que queda tras un pinch sigue paneando hasta levantarse.
- [ ] Con la opción APAGADA (o apagándola a mitad de lectura ya con zoom): la tira queda en fit BIT A BIT y los gestos son exactamente los de hoy.
- [ ] Marca de leído y restore sin drift: zoom al final de un capítulo → marca leído como siempre (P1/P2 sobre el viewport transformado); salir a mitad con zoom, volver → sin salto; los saltos externos (navegador de capítulos, reabrir) y el paso de página aterrizan en fit.
- [ ] Sin regresión: circuit breaker intacto (3 fallos seguidos → cae a HQ como siempre); STOCK/HQ sin cambios; páginas largas (cap. 373 de «Subiendo de Nivel…») visibles y jamás negras en el continuo; scroll fluido sin tropezones nuevos. Con «Diagnóstico S1» ON: las líneas «zoom=…»/«double-tap…» aparecen SOLO con la opción ON (con OFF, cero líneas nuevas).
- Notas: ____________

**Fallo A fase zoom (MERGEADO — PR #70 → `v0.21.3-fork.60`):** la V15 se ejecuta sobre la ÚLTIMA release del bloque (puede ser la MISMA sesión del checklist unificado §2): opción «Zoom en el lector continuo experimental» default OFF en Ajustes → Avanzado → Lector; pinch anclado al centroide, doble toque 2,5×/fit, pan horizontal sin márgenes vacíos, 1 dedo scroll inalterado, opción OFF = fit bit a bit, marca de leído y restore sin drift, circuit breaker intacto. (2026-12-06)

## V16 — doble piso: nitidez en reposo, piso seguro intacto (modos verticales EXPERIMENTAL)

- [ ] Activar la opción (Ajustes → Avanzado → Lector → «Páginas altas nítidas en reposo (lector experimental)») y abrir el repro (cap. 373 de «Subiendo de Nivel 10.000 años en el futuro», págs. 2-3) en EXPERIMENTAL → WEBTOON: al parar el scroll ~0,5 s la parte visible de la página alta se ve NÍTIDA (re-render a resolución completa); al volver a deslizar, la tira responde YA y se ve exactamente como hoy (piso seguro de 1 tesela, jamás negra).
- [ ] Misma rutina en VERTICAL (vertical discontinuo EXPERIMENTAL): página alta nítida en reposo con la ventana de siempre (LongStripFitPolicy), sin volver a blando al deslizar; y el resto de páginas normales sin cambio alguno.
- [ ] El paginador horizontal (L2R/R2L): SIN cambios — gigantes NÍTIDAS nativas como desde el P2 (V9); la opción no les afecta (sin garantía de 1 tesela, sin piso).
- [ ] Con la opción APAGADA (default): TODO bit a bit como hoy — gigantes blandas visibles, jamás negras, cero líneas nuevas en el S1DIAG.
- [ ] Jamás pantalla negra en ningún caso: el piso seguro no desaparece ni al aplicar, ni al fallar, ni en movimiento — si el re-render falla, la página sigue visible blanda (línea «hi-res … falló … el piso se queda» en S1DIAG) y reintenta en el próximo asentamiento.
- [ ] Zoom (Fallo A): con zoom activo NO hay piso hi-res (la nitidez del zoom sigue siendo la textura nativa del piso); al volver a fit y parar, el piso hi-res reaparece.
- [ ] Marca de leído y restore sin drift: el overlay no cambia la colocación ni el reporte P1/P2 (misma tira, mismo anclaje).
- [ ] Regresiones: V9 (gigantes nítidas L2R/R2L + tira vertical visible jamás negra + S1DIAG coherente por modo — «hi-res … (doble piso)» solo con la flag ON) + circuit breaker T5 intacto (3 fallos → HQ) + STOCK/HQ sin cambios + V1–V8 del checklist unificado §2.
- Notas: ____________

**Calidad total de páginas altas (EN RAMA — `fix/calidad-alta-doble-piso`):** la V16 corre sobre la release del merge (fork.61): opción default OFF; ON = nitidez en reposo en los verticales con el piso seguro siempre debajo; OFF = bit a bit hoy. La fila de PROBLEMAS cierra SOLO con el OK del usuario. (2026-12-06)

**V16 — protocolo de 3 pasos del botón «Compartir diagnóstico S1» (code(62) CICLO 3, añade a la rutina S1DIAG de arriba):** la fila del botón SOLO existe con el título en modo WEBTOON o vertical CONTINUO (en modo paginado la hoja no la muestra) — (1) ajustes del lector (en modo tira) → «Diagnóstico S1: páginas largas» ON; (2) leer un capítulo con páginas largas unos segundos; (3) pulsar «Compartir diagnóstico S1» → el chooser SIEMPRE debería abrir (con el volcado, o con el texto de ayuda «nothing recorded yet…» si nada se grabó). Si NO abre nada: anótalo — es la confirmación del bug de UI y abre la corrección con serie roja. (2026-12-07)

## V16bis — CICLO 1 (code(62)): interruptor de páginas altas sin efecto en tira — volcado S1DIAG que discrimina H2/H3/H4

**Build:** la que incluya el doble piso (hoy `v0.21.3-fork.61`). **Estado previo [V usuario, 2026-12-06]:** flag ON verificado en dispositivo, página gigante generada a los ~2 s, 20 s quieto, SIN cambio → H1 (flag OFF) DESCARTADA. **Protocolo (en orden):**

- [ ] 1. Activar «Diagnóstico S1: páginas largas» (ajustes del lector, modo tira — nace OFF) y «Páginas altas nítidas en reposo» ON (Ajustes → Avanzado → Lector).
- [ ] 2. Abrir el título con páginas gigantes (repro: cap. 373 «Subiendo de Nivel 10.000 años en el futuro») en EXPERIMENTAL → WEBTOON, dejarlo QUIETO >350 ms a fit (sin zoom).
- [ ] 3. «Compartir diagnóstico S1» → pegar el volcado. **Lectura (cada resultado cierra una hipótesis):** SIN línea «hi-res» (ni ok ni falló) en esa página → **H2**: la página guardada cabe en UNA textura y el interruptor NO aplica POR DISEÑO (solo cambia las que no caben — la fila se cierra como comportamiento esperado con esta evidencia); línea «hi-res … -> falló (…)» → **H4**: fallo silencioso del decode (abre fix del camino de decode, serie roja, patrón PR #71); línea «hi-res … -> textura ok (doble piso)» PERO se ve borrosa → **resolución/techo**: la región se corta a 1 tesela del techo efectivo HQ (anexar evidencia; evaluación de techo SIN romper RUTA B); líneas «zoom=…»/«double-tap…» presentes → **H3**: había zoom activo y `settled()` exige zoom<=1 — NO es bug (si quiere piso hi-res con zoom, orden aparte de mejora).
- [ ] 4. Regresión mínima: páginas normales bit a bit; opción OFF = bit a bit hoy.
- Notas: ____________

## V17 — CICLO 2 (code(62)): paginado L2R/R2L salta las gigantes sin marco ni error — repro + volcado + DECISIÓN A/B

**Build:** `v0.21.3-fork.61` (o la vigente). **[V estático]** NO existe código de «marco/espacio reservado» (el overlay del paginado ES la tesela hi-res o nada — `AndroidxWebGpuViewer.kt:216`): el síntoma es una expectativa NO implementada, y la pregunta de fondo es de DISEÑO. El «salto» es `moveBy` avanzando la página sin transición visible.

- [ ] 1. **Repro por modo:** repro en L2R y luego R2L (por separado): al llegar a la gigante, ¿salta sin dibujar, sin espacio vacío, sin marco, sin error? Anotar si fue en AMBOS modos o solo uno. Si además lo comparaste en fork.60 o antes: ¿regresión nueva o preexistente?
- [ ] 2. **Volcado S1DIAG (diagnóstico de ruta):** con «Diagnóstico S1» ON, abrir el capítulo en L2R → compartir → las líneas `mode=l2r decode route=region|full-frame tiles=N …` dicen si la gigante ENTRÓ a la ruta por regiones (debería: `route=region tiles=13/12` — dibujada nítida es el contrato V9). Si `route=region` y aún así NO dibuja → familia Fallo I (tramo multi-tesela) en el horizontal: anótalo para ESA fila. Si dibuja nítida y el «salto» era otra cosa, describir qué se vio.
- [ ] 3. **DECISIÓN del usuario (A/B):** **OPCIÓN A** — implementar «marco/espacio reservado» (feature nueva: la página fallida/pendiente ocupa su sitio, como la tira hacía); **OPCIÓN B (recomendación del agente, por escrito con anclas en la fila D2)** — cerrar como expectativa no implementada exigiendo que la gigante falle VISIBLE (error + Reintento, contrato T6a) en vez de saltarse en silencio.
- [ ] 4. Con la decisión: si B → el ciclo de código es «salto silencioso → estado visible» (serie roja + fix); si A → orden nueva de feature (la recomendación es B como base y A como mejora posterior si la pide).
- Notas: ____________

## V18 — FALLO J: «reparar enlaces» con fuentes en 404 NO tumba la app (binaria, EN DISPOSITIVO)

**Build:** `v0.21.3-fork.62` (merge-commit `50bfb2caf` con bump 61→62; fix-up de marcador `a2dcd595b` — la release es la TRIPLE verificada). **Encargo:** ORDEN FALLO J (2026-12-07, Prioridad ALTA — tumba la app). **Diagnóstico [V anclas]:** `RepairLinksViewModel.crossSourceSearch` llamaba `getSearchManga` directo (`RepairLinksViewModel.kt:314-315`) dentro de `async` + `coroutineScope` plano SIN try/catch → el 404 cancelaba los hermanos y alcanzaba la corrutina padre sin handler → crash. **Fix (PR #72):** `SourceSearchIsolationPolicy` (un fallo de UNA fuente = «esa fuente no aporta candidatos», WARN `CrossSourceResolver:` + el ítem pliega SEARCH_ERROR reintentable) + `supervisorScope` en los dos lotes + guard per-ítem. `withTimeoutOrNull` intacto; filtro P6/pacing/RUTA B/doble piso/HQ/STOCK intactos. **Protocolo (repro de 3 pasos de la orden §4, en orden):**

- [ ] 1. **Con auto-update corriendo:** dejar que una actualización de biblioteca esté en marcha (o lanzarla) y, con los 3 títulos en 404 presentes, abrir «Reparar enlaces» → esperar >10 s (el crash original ocurría a los 3–5 s). **OK =** NINGÚN crash; el reparador termina su pasada y reporta los ítems como «Error de búsqueda» (reintentable), con las fuentes caídas visibles como no disponibles.
- [ ] 2. **Sin auto-update:** reproducir el mismo escenario con la app en reposo (ninguna actualización corriendo) → «Reparar enlaces». **OK =** NINGÚN crash; mismo reporte que en 1.
- [ ] 3. **Con logs detallados (opcional pero recomendado):** conectar `adb logcat` (o leer el volcado de diagnóstico si lo comparte) y repetir el paso 2 — buscar las líneas `CrossSourceResolver: source <id> (<nombre>) unavailable …` (WARN): cada una es una fuente en 404 que antes mataba la app y hoy se registra y se sigue. **OK =** líneas presentes, app viva, las fuentes sanas siguen entregando candidatos.
- [ ] 4. Regresión mínima: un «Reparar» individual sobre un ítem con candidato sigue migrando bien; un ítem en SEARCH_ERROR con «Reintentar» se reintenta sin crash; cerrar y reabrir la pantalla del reparador sin estados pegados.
- Notas: ____________

**NO OK →** ciclo aparte (R9): anotar el log del crash en la fila Fallo J de `docs/PROBLEMAS.md` y abrir el ciclo correctivo con esa evidencia. **OK →** cerrar la fila Fallo J como Cerrado — confirmación del usuario (V18).


## Doble página (A11 — visor experimental del paginado horizontal, MERGEADO en fork.63 / build `v0.21.3-fork.63`)

**Requisito:** backend STOCK (Ajustes de la app → el selector de visor que no sea HQ/EXPERIMENTAL) y un título en modo L2R o R2L. El diseño se elige en los ajustes del lector (abanico → Visor paginado) → «Diseño de página» → **Doble página**.

- [ ] 1. **Emparejado básico:** abrir un capítulo de manga con páginas normales → cada pantalla muestra DOS páginas (L2R: la impar a la izquierda; R2L: la impar a la derecha). **OK =** el orden de lectura es el correcto en ambos modos y el número de página inferior sigue a la página líder.
- [ ] 2. **Página ancha (spread):** un capítulo con una página doble ancha (portada interior) → esa página ocupa la pantalla ENTERA y el emparejado de las siguientes se realinea (no queda ninguna pareja descompensada). El cambio NO mueve la página que estás leyendo.
- [ ] 3. **Desplazar el emparejado:** con doble página activo, activar «Desplazar el emparejado» en los ajustes → el emparejado cambia en vivo (la primera página pasa sola) SIN cerrar el capítulo ni perder la posición.
- [ ] 4. **Progreso:** leer hasta una pantalla intermedia, salir del capítulo y volver → reabre en la MISMA pantalla (la página guardada es la líder del par). Saltar con el selector de páginas del menú inferior aterriza en la pantalla que contiene esa página.
- [ ] 5. **Transiciones:** cruzar al capítulo siguiente/anterior → la transición ocupa su pantalla completa y el emparejado NO cruza capítulos (la última página sola si el capítulo tiene nº impar).
- [ ] 6. **Regresión:** volver el diseño a «Página única» → el lector queda idéntico a hoy (bit a bit); los otros modos (vertical, webtoon, continuo) y los backends HQ/EXPERIMENTAL no muestran la opción ni cambian nada.
- Notas: ____________

**NO OK →** ciclo aparte con la pantalla y el paso exactos en la fila «Visor experimental de doble página (A11…)» de `docs/PROBLEMAS.md`. **OK →** la fila se cierra con la confirmación del usuario.

### Ampliación «Doble página» × 3 visores (DUAL UNIFICADO, TAREA 2 — corre sobre `v0.21.3-fork.70`)

**Requisito:** la build fork.70. El ajuste es ahora UNO solo — «Diseño de página» (OFF = Página única / ON = Doble página / AUTO = doble solo en apaisado) — en los ajustes del lector, y vale para STOCK, HQ y EXPERIMENTAL paginado. Repetir los puntos 1–6 en cada visor, más los nuevos:

- [ ] 7. **Tira larga sola:** un capítulo con una tira larga (p. ej. «Regresión Eterna» cap. 20) → la tira ocupa su pantalla SOLA, sin aplastarse a media anchura junto a otra página, en los TRES visores. **OK =** la tira se ve entera a lo ancho, sin bandas negras laterales ni compañera aplastada.
- [ ] 8. **Giro con AUTO:** con «Diseño de página» en AUTO, leer un capítulo en vertical (página única) y girar a horizontal → el lector pasa a doble página SOLO; girar de vuelta → página única. **OK =** el cambio es en vivo, sin perder la página ni cerrar el capítulo, en los TRES visores.
- [ ] 9. **Spread real en medio del capítulo:** una página doble ancha a mitad de capítulo → ocupa la pantalla entera y el emparejado posterior se realinea (la siguiente pantalla empieza con la página que sigue al spread), en los TRES visores. **OK =** ninguna pareja queda descompensada tras el spread.
- [ ] 10. **Spread R2L en tablet:** en tablet, modo R2L con doble página → la PRIMERA página del par va a la DERECHA y la segunda a la izquierda (lectura de manga), en los TRES visores. **OK =** p.1 derecha, p.2 izquierda; en L2R, al revés.
- [ ] 11. **Página completa visible en tablet:** en tablet, modo por página, horizontal Y vertical → cada página (única o cada mitad del par) se ve ENTERA en pantalla, sin recorte arriba/abajo, en los TRES visores. **OK =** no hay que panear para ver el contenido; el zoom con pellizco sigue funcionando.
- [ ] 12. **HQ sin regresión:** en HQ, la portada empareja por defecto (antes iba sola); activar «Desplazar el emparejado» la deja sola de nuevo, en vivo. El número de página inferior sigue a la página líder del par.
- Notas: ____________

**NO OK en cualquier punto →** ciclo aparte con la pantalla, el visor y el paso exactos en la fila «Visor experimental de doble página (A11…)» de `docs/PROBLEMAS.md`. **OK →** la fila se cierra con la confirmación del usuario.


## Ronda «GLES» (EXPERIMENTAL: backend GLES nativo en sustitución de androidx.webgpu — MERGEADO en fork.64 + fix R9 en fork.65 + CALIDAD TOTAL en fork.66 + CICLO LIVE con su fix-up de cable en fork.68 + ciclo 2 (marco del archivo) en fork.69 / corre sobre `v0.21.3-fork.69`)

> **Estado (2026-12-09, CICLO LIVE):** la ronda sobre fork.66 FALLÓ en su punto 3 — el usuario reportó «Páginas negras… sin esa función el visor dibuja las páginas pequeñas… pero las grandes quedan en negro» (volcado S1DIAG 2026-12-08 18:32: 24/24 bandas «texture ok», colocación correcta, NEGRO persistente mientras los full-frames de 1 tesela dibujaban) — el draw multi-tesela está muerto en los verticales de este dispositivo a través de DOS backends (Fallo I androidx.webgpu · fork.66 GLES). Fix en rama `fix/gles-gigantes-negro-live` (PR #77 → fork.67) + fix-up del cable del kill-switch (PR #78 → fork.68, detectado contra el dex de fork.67): piso de 1 tesela UNIVERSAL (gigantes siempre visibles, jamás negras) + la capa hi-res LIVE (el overlay sigue el scroll y mantiene la región de lectura a resolución nativa, default ON). **La ronda vuelve a CERO y corre completa sobre `v0.21.3-fork.69`** (CICLO LIVE ciclo 2, PR #79 `5df3d32b3` — reporte fork.68 del 2026-12-09: «ya probé la build no hay más negro pero la calidad baja aún continúa» — la capa live estaba MUERTA para los gigantes: su candidato leía las dims de la imagen GUARDADA, que caben en una textura POR DISEÑO de la garantía de 1 tesela; ahora el candidato y la geometría corren en el marco del ARCHIVO vía `pageFrameRefs` + `needsOverlay`/`overlayFrame`/`placementRect`, y el paginado dispara el pulso después de la instantánea). **Historial de reinicios:** fork.65 (ciclo R9: el vertex shader no compilaba — coma final GLSL ES 3.00), fork.66 (CALIDAD TOTAL: la ruta por regiones revivió el negro multi-tesela).

**Requisito:** backend EXPERIMENTAL (Ajustes de la app → Renderizador del lector → **Experimental (GLES)**). Corre sobre `v0.21.3-fork.69` (CICLO LIVE ciclo 2 — PR #79 `5df3d32b3`, bump 68→69; antes fork.68 = CICLO LIVE + fix-up, PR #77 `eb694db7f` + PR #78 `859cd0c30`; sobre fork.65 = fix R9, PR #75, merge-commit `bf2ee27f2`, el vertex shader ya compila en el driver real, verificado contra el dex del APK liberado). La ronda puede ser la MISMA sesión de dispositivo pendiente (V18 + checklist unificado §2 + V9 + V15 + V16 + «Doble página») — las rondas pendientes del EXPERIMENTAL re-verifican SOBRE ESTE BACKEND NUEVO, que es justo el punto de esta fila.

- [ ] 1. **Los CUATRO modos dibujan:** abrir un capítulo en L2R, R2L, vertical y webtoon del EXPERIMENTAL → páginas nítidas, fondo del color del tema del lector (sin barras negras), sin pantallas negras ni saltos a HQ. **OK =** los cuatro modos leen normal.
- [ ] 2. **Calidad en fit (el tramo «mayor calidad»):** una página de alta resolución (≥1600 px de ancho) a fit en el modo continuo → al desplazarse NO hay shimmer/aliasing en líneas finas (la era WebGPU era bilineal puro; GLES genera mipmaps trilineales en minificado). A zoom ≥1x la nitidez es la de SIEMPRE (textura nativa completa, sin resampleo).
- [ ] 3. **Gigantes del cap. 373 («Subiendo de Nivel») — VISIBLES siempre + la región de lectura NÍTIDA (CICLO LIVE):** p2 800×50000 y p3 800×44615 → webtoon / vertical continuo / vertical paginado: la gigante JAMÁS sale negra (piso de 1 tesela universal — blanda pero visible) y la región que estás leyendo se dibuja a resolución NATIVA siguiendo el desplazamiento (la capa «Páginas altas nítidas», ahora default ON: el overlay se mantiene en movimiento y se re-decodifica al escapar la cobertura). **OK =** al abrir el capítulo la gigante aparece (blanda, un instante) y se afila la zona de lectura en ~0,5 s; al desplazarse la zona nítida SIGUE el scroll (sin negro, sin re-render visible en cada movimiento); en reposo, la pantalla entera de lectura está NÍTIDA. **NO OK =** pantalla negra (la gigante no aparece), o la zona nítida nunca llega → pantalla + volcado S1DIAG: la línea `route=full-frame (kill-switch RUTA B)` debe aparecer para las gigantes y la línea nueva `hi-res live marco=WxH (piso WxH) región WxH@X,Y -> textura ok (visible WxH nítida)` debe aparecer para las gigantes (marco del archivo, no del piso) y repetirse al desplazarse — ciclo aparte en la fila «EXPERIMENTAL/GLES — páginas altas aún en BAJA CALIDAD…». Nota: apagar el ajuste restaura el piso blando puro (visible, nunca nítida) — sin build nueva.
- [ ] 4. **Zoom:** paginado (pellizco + doble toque 2,5×) y continuo con la opción «Zoom en el lector continuo experimental» ON → anclado al centroide, pan acotado, colapso a fit. Misma semántica que fork.60.
- [ ] 5. **Escala de grises / invertidos:** activar ambos ajustes del lector en el EXPERIMENTAL → TODAS las páginas los aplican EN VIVO (mismo orden gris→inversión que el stock).
- [ ] 6. **Sin fuga al cambiar de modo (la lección del Fallo H):** alternar el modo de lectura (L2R→webtoon→vertical→R2L→…) 10+ veces seguidas y salir/entrar al lector → los gestos de salida responden igual que al principio (GLES reutiliza UN contexto GL por sesión). Con S1DIAG ON, las líneas «H-fuga: start … (source=gles-pool)» deben decir «device reusado» tras el primer arranque.
- [ ] 7. **HQ y STOCK intactos (regresión R10):** leer un capítulo en HQ y en STOCK (incluida la doble página del A11) → conducta bit a bit con fork.63 (nada de este cambio los toca).

**NO OK en cualquier punto →** ciclo aparte (R9): pantalla + paso exacto + volcado S1DIAG en la fila «EXPERIMENTAL — backend GLES nativo…» de `docs/PROBLEMAS.md`. **OK →** cerrar la fila como Cerrado — confirmación del usuario (ronda «GLES»).
