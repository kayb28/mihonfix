package eu.kanade.tachiyomi.util.manga

/**
 * Política pura de selección de los destinos de los atajos dinámicos del launcher.
 *
 * Portado de TachiyomiJ2K (`MangaShortcutManager.kt:32-40`, commit
 * `b83defe42b2ac9f460667bda3a42fdd9d12e767e`, licencia Apache-2.0): J2K fusionaba
 * la selección (series recientes + fuentes recientes, ordenadas por timestamp,
 * `take(maxShortcutCountPerActivity)`) dentro del propio manager con acceso a BD;
 * aquí la selección es una política pura sin dependencias, testeable por
 * comportamiento, y adaptada al registro del fork (una única «última fuente»
 * persistida por `SourcePreferences.lastUsedSource`, sin lista de timestamps).
 *
 * Desviación deliberada respecto a J2K: los atajos ESTÁTICOS del manifest
 * (`shortcuts.xml`, 4 en el fork) consumen hueco del mismo presupuesto que
 * `maxShortcutCountPerActivity`; la capacidad de los dinámicos es el hueco LIBRE
 * (`maxShortcutCountPerActivity - manifestShortcuts.size`), que el integrador
 * calcula y pasa como `maxDynamicShortcuts`. Con hueco libre <= 0 no se publica
 * ninguno (y el manager retira los anteriores).
 */
object ShortcutDestinationsPolicy {

    /** Destino de un atajo dinámico del launcher. */
    sealed interface Destination {
        /** Id estable del atajo (reusa el slot del mismo destino entre actualizaciones). */
        val shortcutId: String

        /** Último manga leído («Seguir leyendo»): abre sus detalles. */
        data class ResumeManga(val mangaId: Long, val title: String) : Destination {
            // Id FIJO por tipo de destino, sin el id del manga: el destino cambia
            // con cada lectura, y un id que cambia con él deja huérfano el atajo
            // que el usuario fijó en el launcher (seguía abriendo el manga viejo).
            override val shortcutId: String = "resume-manga"
        }

        /** Fuente usada más recientemente («Última fuente»): abre su catálogo. */
        data class LastSource(val sourceId: Long, val name: String) : Destination {
            override val shortcutId: String = "last-source"
        }
    }

    /** Largo máximo de la etiqueta corta (la recomendación del sistema es ~25). */
    const val MAX_SHORT_LABEL_LENGTH = 25

    /**
     * Etiqueta corta del atajo: el texto propio del destino (título/nombre),
     * recortado al máximo, con [fallback] genérico si viene vacío. Antes las
     * etiquetas cortas eran cadenas genéricas fijas e indistinguibles entre
     * destinos; la larga sigue llevando el texto completo.
     */
    fun shortLabel(text: String, fallback: String): String {
        return text.ifBlank { fallback }.take(MAX_SHORT_LABEL_LENGTH)
    }

    /**
     * Selecciona los atajos dinámicos a publicar.
     *
     * @param lastRead manga leído más recientemente (historial), o null si nunca se leyó.
     * @param lastSource última fuente usada (navegación del catálogo), o null si nunca se navegó.
     * @param installedSourceIds fuentes instaladas y habilitadas; la última fuente solo
     *   publica atajo si sigue estando entre ellas (J2K hacía `getOrStub` y publicaba igual:
     *   aquí no se publica un atajo a una fuente que ya no existe).
     * @param maxDynamicShortcuts hueco libre para atajos dinámicos (ver KDoc del objeto).
     * @return destinos en orden de publicación («Seguir leyendo» primero), sin duplicados,
     *   acotados al hueco libre.
     */
    fun destinations(
        lastRead: Destination.ResumeManga?,
        lastSource: Destination.LastSource?,
        installedSourceIds: Set<Long>,
        maxDynamicShortcuts: Int,
    ): List<Destination> {
        if (maxDynamicShortcuts <= 0) return emptyList()
        val selected = ArrayList<Destination>(2)
        if (lastRead != null) {
            selected += lastRead
        }
        if (lastSource != null && lastSource.sourceId in installedSourceIds) {
            selected += lastSource
        }
        return selected.take(maxDynamicShortcuts)
    }
}
