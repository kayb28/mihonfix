# PROPUESTAS — ciclo posterior a fork.87

Preparadas por Namu (Muse) a pedido del dueño, 2026-12-16. Son PROPUESTAS: nada de
esto está aprobado ni construido. Cada frente trae qué se haría, cómo, cómo se prueba
y qué riesgo o límite tiene. Método general del ciclo: cambios chicos, una PR por
frente, medición antes/después con números que el dueño pueda comprobar en su
teléfono, y documentos al día en cada paso.

## 1. Experimento del modo en migrar uno (decisión de diseño abierta)

**Qué.** Un modo experimental en migrar uno con dos posiciones: el actual
(descripción + título fusionados) y «solo descripción». Sirve para medir, con los
mismos títulos en ambos modos: cuántos candidatos trae cada uno, cuántos trae solo
el título, y de esos cuántos eran buenos al abrirlos.

**Cómo.** Una preferencia experimental leída solo por `MigrateSearchViewModel`
(mismo patrón que `descriptionFirstMigration`); el modo «solo descripción» salta el
flujo de título salvo cuando la ficha no se pudo obtener (error de red/desafío), que
es el caso donde el rescate es legítimo. Sin tocar migrar varios ni la global.

**Cómo se prueba.** El dueño corre 5–10 títulos conocidos en ambos modos y compara
conteos; el veredicto decide el diseño fijo (y el botón se retira o se queda, según
lo que él decida con los números).

**Riesgo.** Bajo: es una preferencia acotada a un flujo. El costo es una build de
prueba más.

## 2. Detector de dominios tomados (afinado del probador)

**Qué.** El probador dice OK cuando la puerta responde; los dominios vencidos
recomprados responden con una página que ya no es el scan (el dueño desactivó varios
a mano tras fork.87). Hay que distinguir «la puerta responde» de «la casa sigue
siendo la misma».

**Cómo (señales candidatas, por capas).** (a) La búsqueda de prueba devuelve cero
resultados Y la puerta directa también: sospecha. (b) La puerta directa devuelve una
página cuyo título/nombre no se parece en nada al nombre de la fuente: sospecha
fuerte (los parking y las páginas de «dominio en venta» tienen firmas conocidas).
(c) La respuesta es HTML genérico donde la extensión espera datos estructurados.
Veredicto nuevo en la política del probador: `SUSPECT_TAKEN_OVER`, separado de OK y
de caída; «Aplicar resultados» NO lo desactiva solo — lo lista para que el dueño
decida (un falso positivo aquí apagaría una fuente viva que cambió de diseño).

**Cómo se prueba.** Corrida del probador: los dominios que el dueño ya desactivó a
mano deben salir marcados como sospechosos, y ninguna de las ~299 OK conocidas debe
marcarse.

**Riesgo.** Falsos positivos si una fuente viva rediseña su portada; por eso el
veredicto es «sospecha para revisión», nunca desactivación automática.

## 3. Auditoría de funciones (conflictos y superposiciones)

**Qué.** Asegurar que ninguna función del fork entre en conflicto con otra ni se
superponga, y que el código base respete los cambios añadidos encima — pedido
expreso del dueño tras fork.87.

**Cómo.** (1) Inventario: lista de las funciones propias del fork (búsquedas,
rescates, probador, respaldo WebView, reparador, visores, dual, descargas) y qué
flujo toca cada una. (2) Matriz de cruces: qué pasa cuando dos actúan sobre el mismo
flujo (p. ej. pasada tranquila × respaldo WebView × filtro, en ese orden). (3)
Revisión de código de los puntos de cruce, buscando dobles aplicaciones, órdenes
invertidos y estados compartidos. (4) Cada hallazgo: fila en PROBLEMAS con su
veredicto (conflicto real / superposición inofensiva / duplicación a fusionar) y
corrección en PR chica separada, nunca una mega-PR de auditoría.

**Cómo se prueba.** La CI completa por PR, más una lista corta de regresión por
flujo que el dueño corre en su teléfono (buscar, migrar uno, migrar varios, reparar,
leer). La auditoría se nombra por su alcance real: si es parcial, se dice parcial.

**Riesgo.** Es trabajo de lectura, no de funciones nuevas: el riesgo es el tiempo, y
encontrar algo que obligue a decidir. Ningún arreglo sin la orden del dueño cuando
cambie un comportamiento visible.

## 4. Los dos motores de dibujo (visor HQ WebGPU y experimental)

**Qué.** Revisarlos y pulirlos: carga, precisión y consumo de RAM — pedido del
dueño.

**Cómo.** Primero medir, después tocar: (1) línea base con títulos problema
conocidos (páginas gigantes, el caso del ciclo LIVE) — tiempo hasta ver la página,
RAM durante la lectura, nitidez en reposo y al hacer zoom. (2) Revisión de código de
cada motor contra esa línea base: dónde se asigna memoria por página, qué se
cachea, qué se libera. (3) Optimizaciones candidatas una por una, cada una con su
medición antes/después; si una no mejora el número, se descarta.

**Cómo se prueba.** Los números salen del teléfono del dueño (los motores se
comportan distinto según el aparato; el Poco F6 con HyperOS es el banco real). Yo
puedo verificar código y tests; la medición de fluidez es suya.

**Riesgo.** Es el código más delicado del fork (historial del ciclo LIVE): cambios
de a uno, reversibles, y el selector manual de visor no se toca.

## 5. Mejoras visuales y animaciones

**Qué.** Que la app se vea más bonita y se sienta más cómoda — pedido del dueño,
con sus ejemplos: fondo de la ficha con la portada del título, temas más dinámicos,
mejores animaciones.

**Cómo (propuestas concretas, cada una independiente).**
- **Ficha con fondo de portada**: la portada del título como fondo superior de la
  ficha, desenfocada y con degradado hacia el fondo del tema, para que el texto
  siga legible. Costo: una imagen ya cacheada; sin red extra.
- **Tema dinámico por título**: extraer el color dominante de la portada y teñir
  los acentos de esa ficha (botones, chips). Solo dentro de la ficha; el tema
  global no cambia.
- **Transición portada → ficha**: la portada «viaja» de la grilla a la ficha
  (transición de elemento compartido) en vez del corte seco actual.
- **Aparición de resultados**: en búsqueda y migración, las filas nuevas entran
  con un fundido corto en vez de aparecer de golpe; cuidado de no animar en las
  actualizaciones masivas (la oleada inicial), solo en los cambios chicos.
- Cada mejora con su interruptor en Ajustes → Apariencia, apagable: lo visual es
  gusto del dueño, y lo que no le guste se apaga sin tocar código.

**Cómo se prueba.** En su teléfono, con sus títulos: legibilidad de la ficha con
portadas claras y oscuras, fluidez de las transiciones en su aparato, y que nada
de esto encarezca el tiempo de búsqueda que ya subió en fork.87.

**Riesgo.** El gusto manda: por eso todo va detrás de interruptores y de a una
pieza. Ninguna animación sobre flujos de trabajo pesado (migración masiva) sin
medir antes.

## 6. Peso de la app y consumo de RAM

**Qué.** Disminuir el tamaño del APK y el consumo de memoria — pedido del dueño.

**Cómo.** Medir primero: (1) anatomía del APK (qué ocupan código, librerías
nativas, recursos e idiomas) y comparación contra el Mihon oficial. (2) Sospechosos
habituales: recursos sin uso, librerías duplicadas, assets pesados. (3) RAM en
reposo y leyendo: dónde crece (caché de portadas, motores de dibujo, WebViews en
espera del respaldo — el pool caliente tiene costo y se puede revisar su tamaño y
su tiempo de vida).

**Cómo se prueba.** Números antes/después: tamaño del APK de la release y memoria
medida en su teléfono con la misma rutina (abrir, buscar, leer un capítulo largo).

**Riesgo.** Recortar a ciegas rompe funciones: cada recorte con su prueba. El
margen realista es modesto; si la medición dice que no hay grasa seria, se dice y
no se toca.

## 7. Programa de caza de bugs (issues de upstream + rompedor automático)

**Qué.** Dos fuentes de bugs, atacadas de a uno, como propuso el dueño: los issues
del repo original y el uso intensivo automático.

**Cómo.**
- **Issues de upstream**: barrido de los issues abiertos de mihonapp/mihon;
  para cada uno, veredicto contra nuestra base (v0.21.3 + cambios del fork):
  ¿nos afecta? Los que sí: fila en PROBLEMAS, reproducción, arreglo en su PR.
  De a uno, con su registro.
- **El rompedor en CI** (ver §8): un job de GitHub Actions con emulador Android
  que instala el APK, abre la app y la somete a una sesión de toques y eventos
  aleatorios (la herramienta `monkey` de Android) más un puñado de flujos
  guionados (abrir la biblioteca, buscar un título, entrar a una ficha). Los
  cierres inesperados y ANRs quedan como artefactos descargables con su registro.
  Corre a pedido, no en cada push (tarda y no debe frenar la CI normal).

**Cómo se prueba.** El programa se prueba a sí mismo: la primera corrida debe
terminar con su informe (aunque sea «sin cierres en N eventos»), y cada bug
cazado entra al circuito normal (PROBLEMAS → PR → CI → su teléfono).

**Límites honestos.** El emulador no es su teléfono: no reproduce HyperOS, ni la
presión de RAM real, ni las fuentes de verdad. El rompedor encuentra cierres y
congelamientos, no errores de criterio (eso lo sigue encontrando el dueño). Es un
complemento que acelera lo mecánico, no un reemplazo de sus 4–5 años de uso.

## 8. ¿Un emulador Android dentro del entorno de Namu?

**Veredicto: acá no; en la CI sí.** Verificado el 2026-12-16 en esta máquina:
- No hay `/dev/kvm` ni banderas de virtualización: el emulador correría por
  emulación pura de CPU, a una fracción de la velocidad, sobre núcleos
  compartidos.
- Memoria libre real: ~300 MB de 8 GB (el propio entorno ocupa el resto; el
  daemon de Gradle ya muere por esto). Un emulador necesita 2–4 GB solo para
  arrancar.
- El SDK local no tiene paquete de emulador ni imágenes de sistema.
Conclusión: instalarlo acá daría un aparato que no arranca o que tarda minutos
por toque — no serviría para romper nada. La vía real es el emulador de GitHub
Actions (§7): los runners públicos tienen virtualización, el repo es público
(minutos sin costo) y el job queda guardado en el repo para correrlo cuando se
quiera.
