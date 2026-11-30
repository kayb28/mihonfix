# VALIDACIÓN EN DISPOSITIVO — T6 (máquina de estados de página)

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

# RONDA 3 (pendiente) — rutas WebView del reparador: W1/W2/W4 (correctivo I1, 2026-11-30)

**Estado (orden del usuario, firmada 2026-12-01 UTC, §6.1):** APROBADA tal cual — checklist definitivo y ejecutable, anclado a la build de abajo. El USUARIO la ejecutará en su teléfono y reportará resultados; las 2 filas F4 de `docs/PROBLEMAS.md` se cierran SOLO con su OK explícito. Si la ronda destapa un fallo de código, se escala con propuesta — no se parchea nada sin orden.

**Build de esta ronda:** la consolidada vigente de `main` — `MihonFix-0.21.3-build-df543f9-20261130-0159-arm64.apk` (merge #39, artefacto `INSTALAR-df543f903…`, run 46338078873, sha256 terminación `…1a659835`, 35.252.254 bytes, cert `DE7889F3…D1296AD0` ESTABLE — instala ENCIMA, sin desinstalar). Incluye el PR #1 (rutas del fallback) y el PR #14 (P7, motor web secundario con gatillo «todos los fallos»), ambos mergeados.

**Por qué esta ronda:** las dos filas F4 de `docs/PROBLEMAS.md` — «Reparador: rutas WebView sin validar en dispositivo» y «Reparador: pasada en calma sin validación en dispositivo» — solo cierran con prueba en el teléfono del usuario; el checklist original vivía en `docs/INFORME_MOTOR_WEB_REFORZADO.md` (rama P7) y se repliega aquí sobre la build vigente para ejecutarlo con el dedo, sin leer código. Sin el OK explícito del usuario sobre esta ronda, las filas siguen ABIERTAS (nada queda «verificado» por este documento).

**Reglas antes de empezar:** instalar sin desinstalar la build anterior (misma firma; si el instalador pide desinstalar, NO continuar y anotarlo); cada punto se marca OK o FALLO con notas; un FALLO abre ciclo correctivo aparte — no se parchea sobre la marcha.

## 1. W1 — gatillo ampliado del fallback WebView

- [ ] Una fuente que devuelva **404, 429 o 520** en el primer intento muestra el toast «fallback WebView activo» (o la carga termina bien) — antes esos códigos ni probaban el WebView.
- [ ] Una fuente **403/503** sigue reintentando por WebView igual que siempre (sin regresión en los códigos que ya disparaban).
- Notas: ____________

## 2. W2 — rama de excepción de red

- [ ] Con una fuente caída (timeout de conexión): la app tarda el extra del intento WebView y LUEGO muestra el **error original** de red (el mismo mensaje de siempre, nunca uno nuevo).
- Notas: ____________

## 3. W4 — guardas (cooldown por host)

- [ ] Tras un fallo del fallback en un host, las peticiones siguientes a ese host **NO** reintentan WebView durante el cooldown (~10 min): sin desfile de WebViews ni picos de batería.
- [ ] El cooldown es configurable en Ajustes → Avanzado (minutos de enfriamiento del fallback WebView).
- Notas: ____________

## 4. Pasada en calma (actualización masiva con errores de ráfaga)

- [ ] La pasada en calma reintenta transitorios con pacing (presupuesto 20 min/fuente) y **lo no intentado conserva su error** en el resumen; los conteos finales son coherentes (intentados = candidatos reales).
- Notas: ____________

## 5. Sin regresión

- [ ] Fuentes sanas cargan igual que siempre (el fallback solo actúa tras fallo); la biblioteca y el progreso quedan intactos tras instalar encima.
- Notas: ____________

**Resultado global:** ☐ todo OK (→ se cierran las dos filas F4) · ☐ hay fallos (números de punto) · Fecha: ______ · Build probada: sha256 terminación `…1a659835`
