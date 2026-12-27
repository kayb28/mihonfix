package eu.kanade.tachiyomi.ui.reader.viewer

import android.graphics.Color
import android.view.View
import eu.kanade.tachiyomi.TestApplication
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.system.createReaderThemeContext
import eu.kanade.tachiyomi.util.system.readerBackgroundColor
import mihon.app.di.appGraph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Regression test for the invisible-text bug of PR #220 (2026-12-26): a text chapter page
 * rendered its prose in a garbage, near-transparent colour — black page in the reader.
 *
 * The view's `init` resolves its text colour from the reader-themed context AND reads the
 * reader theme back through `Context.appGraph` for its contrast safety net, so this test
 * runs the REAL [ReaderTextPageView] under Robolectric with the reduced test graph
 * ([TestApplication] + `TestAppGraph`: real reader/ui preferences over an in-memory store,
 * reader theme at its production default, black). It binds a long prose page, measures and
 * lays it out, and asserts (a) the bound text stuck, (b) the measured height is positive,
 * and (c) the effective text colour contrasts with the reader background by at least
 * [MIN_CONTRAST_RATIO] — the same 3.0 threshold the view's own safety net uses.
 *
 * Honest scope: the OLD, broken colour resolution cannot be run inside this repo anymore
 * (it is already fixed), so the failing direction of this regression is not re-proven here.
 * It was demonstrated on the prototype bench that validated the fix (Robolectric replica of
 * the view, SDK 35: contrast 1.00 with the old logic, 21.00 with the new one) — see
 * `~/workspace/tasks/novelas-mihonfix/proto/INFORME.md`. What this test pins is the fixed
 * behaviour against the real view: if the colour resolution or the safety net regresses,
 * assertion (c) goes red.
 *
 * JUnit 4 (`org.junit.Test` / `org.junit.Assert`) because [RobolectricTestRunner] is a
 * JUnit 4 runner, unlike the module's pure-JVM tests, which use JUnit Jupiter.
 *
 * Graphics mode is LEGACY on purpose. This regression's assertions — the bound text
 * stuck, the measured height is positive, and the effective text colour contrasts
 * with the reader background — do not need native layout, so the test does not depend
 * on Robolectric's native graphics runtime. In LEGACY mode measurement runs on
 * Robolectric's shadows, so "measured height > 0" remains a real assertion (the
 * broken view measured fine too; it was the colour that was garbage), just not a
 * native-rendering one.
 *
 * The red that held PR #221 was not graphics: the test died in CI with
 * `UnsatisfiedLinkError: no conscrypt_jni in java.library.path` before any assertion,
 * in BOTH graphics modes, because Robolectric installs the Conscrypt provider before
 * each test and the app module's production `conscrypt-android` variant shadowed the
 * `conscrypt-openjdk-uber` Robolectric brings (its native library does not load from
 * a JVM test runtime). Round 5 fixed it by excluding `conscrypt-android` from the
 * unit-test runtime only (production untouched); the full trace and mechanism live
 * in `docs/REGISTRO.md` (round 5 entry, 2026-12-26).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApplication::class, sdk = [35])
@GraphicsMode(GraphicsMode.Mode.LEGACY)
class ReaderTextPageViewTest {

    @Test
    fun `bound prose is measured with a readable colour over the reader background`() {
        val appContext = RuntimeEnvironment.getApplication()
        val themedContext = appContext.createReaderThemeContext()

        val view = ReaderTextPageView(themedContext)
        view.bind(TextReaderPage(index = 0, url = "https://example.org/chapter", text = PROSE))

        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)

        assertEquals(PROSE, view.text.toString())
        assertTrue("measuredHeight must be > 0, was ${view.measuredHeight}", view.measuredHeight > 0)

        // The background the view will actually be drawn on, resolved through the same
        // helper and the same preference the view itself uses (fresh store => BLACK).
        val readerTheme = ReaderPreferences.ReaderTheme.fromValue(
            appContext.appGraph.readerPreferences.readerTheme.get(),
        )
        val backgroundColor = appContext.readerBackgroundColor(readerTheme)
        val effectiveTextColor = compositeOver(view.currentTextColor, backgroundColor)
        val ratio = contrastRatio(effectiveTextColor, backgroundColor)
        assertTrue(
            "contrast of effective text colour over the reader background must be >= " +
                "$MIN_CONTRAST_RATIO, was $ratio",
            ratio >= MIN_CONTRAST_RATIO,
        )
    }

    /** [foreground] as it will actually appear drawn over [background] (WCAG compositing). */
    private fun compositeOver(foreground: Int, background: Int): Int {
        val alpha = Color.alpha(foreground)
        if (alpha == 0xFF) return foreground
        val backgroundWeight = 0xFF - alpha
        fun blend(foregroundChannel: Int, backgroundChannel: Int): Int =
            (foregroundChannel * alpha + backgroundChannel * backgroundWeight) / 0xFF
        return Color.rgb(
            blend(Color.red(foreground), Color.red(background)),
            blend(Color.green(foreground), Color.green(background)),
            blend(Color.blue(foreground), Color.blue(background)),
        )
    }

    private fun contrastRatio(first: Int, second: Int): Double {
        val firstLuminance = relativeLuminance(first)
        val secondLuminance = relativeLuminance(second)
        return (max(firstLuminance, secondLuminance) + 0.05) / (min(firstLuminance, secondLuminance) + 0.05)
    }

    private fun relativeLuminance(color: Int): Double {
        fun linearize(channel: Int): Double {
            val srgb = channel / 255.0
            return if (srgb <= 0.03928) srgb / 12.92 else ((srgb + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(Color.red(color)) +
            0.7152 * linearize(Color.green(color)) +
            0.0722 * linearize(Color.blue(color))
    }

    private companion object {
        const val MIN_CONTRAST_RATIO = 3.0

        const val PROSE = "La primera vez que vio el mar, Elena contó los barcos dos veces " +
            "porque no se fiaba de su propia memoria. Eran siete, y el viento le llenaba " +
            "los bolsillos de arena mientras el faro, todavía apagado, esperaba su hora.\n\n" +
            "El pueblo entero parecía hecho de la misma piedra gris, pero cada casa guardaba " +
            "una historia distinta: la del carpintero que talló una sirena para la proa de un " +
            "barco que nunca zarpó, la de la maestra que enseñaba a leer a los pescadores " +
            "después de la faena, la del viejo farero que juraba haber visto una luz verde " +
            "sobre las olas la noche del gran temporal.\n\n" +
            "Cuando cayó la tarde, Elena subió los ciento doce escalones del faro con la " +
            "linterna apretada contra el pecho. Desde arriba, el mar era una página oscura " +
            "y las casas, palabras sueltas que alguien había dejado a medio escribir. " +
            "Entendió entonces que volvería cada verano, aunque solo fuera para comprobar " +
            "que el faro seguía encendiéndose a la misma hora y que los barcos, contados " +
            "dos veces, seguían siendo siete."
    }
}
