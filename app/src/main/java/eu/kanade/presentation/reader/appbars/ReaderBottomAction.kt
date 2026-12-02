package eu.kanade.presentation.reader.appbars

import tachiyomi.i18n.MR
import dev.icerock.moko.resources.StringResource

/**
 * Catálogo de acciones de la barra inferior del lector (A4 del traspaso tramo 1).
 *
 * Adaptado de TachiyomiJ2K (`ReaderBottomButton.kt:10-24`, commit
 * `b83defe42b2ac9f460667bda3a42fdd9d12e767e`, licencia Apache-2.0), acotado a las
 * acciones que el lector del fork TIENE (orden del usuario B.2-A4: «sin prometer
 * acciones inexistentes»): el J2K ofrece además ReadingMode de doble página y
 * desplazamiento de páginas dobles (PageLayout/ShiftDoublePage) que el lector del
 * fork NO tiene (A11 fuera de alcance), y su ViewChapters abría una hoja de
 * capítulos que el fork tampoco tiene (A8); aquí el catálogo ofrece navegación
 * de capítulo anterior/siguiente y WebView, que sí existen. Los cuatro primeros
 * valores son la barra ACTUAL del fork: [DEFAULT_VALUES] = cero cambios si no se
 * toca la preferencia.
 */
enum class ReaderBottomAction(val value: String, val labelRes: StringResource) {
    ReadingMode("rm", MR.strings.viewer),
    Rotation("rot", MR.strings.rotation_type),
    CropBorders("cb", MR.strings.pref_crop_borders),
    Settings("st", MR.strings.action_settings),
    WebView("wv", MR.strings.action_open_in_web_view),
    PrevChapter("prev", MR.strings.action_previous_chapter),
    NextChapter("next", MR.strings.action_next_chapter),

    ;

    fun isIn(values: Set<String>) = value in values

    companion object {
        /** Barra por defecto = la barra actual del fork (cero cambios si no se toca). */
        val DEFAULT_VALUES: Set<String> = setOf(ReadingMode, Rotation, CropBorders, Settings)
            .map { it.value }
            .toSet()

        /**
         * Resuelve la preferencia a la lista de acciones a mostrar, en el ORDEN del
         * catálogo (estable entre versiones) e ignorando valores desconocidos (de
         * preferencias viejas o editadas a mano). Un set vacío (el usuario
         * deseleccionó todo) deja la barra sin botones — decisión respetada.
         */
        fun resolve(values: Set<String>): List<ReaderBottomAction> =
            entries.filter { it.isIn(values) }
    }
}
