package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.util.system.dpToPx
import eu.kanade.tachiyomi.util.system.readerBackgroundColor
import mihon.app.di.appGraph
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The text of a [TextReaderPage], drawn as plain readable prose instead of an image.
 *
 * The view is created with the reader-themed context the holders already receive, so its
 * text colour comes from that theme: [android.R.attr.textColorPrimary] of the themed
 * context, which [eu.kanade.tachiyomi.util.system.createReaderThemeContext] flips between
 * light and dark following the reader background setting. The page background itself is
 * the reader's, painted by the viewer behind this view.
 */
class ReaderTextPageView(context: Context) : AppCompatTextView(context) {

    init {
        val horizontalPadding = 24.dpToPx
        setPadding(horizontalPadding, 32.dpToPx, horizontalPadding, 32.dpToPx)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SIZE_SP)
        setLineSpacing(0f, LINE_SPACING_MULTIPLIER)
        setTextColor(ensureReadableTextColor(resolveThemeTextColor()))
    }

    fun bind(page: TextReaderPage) {
        text = page.text
        // D-14: background may have changed since init; re-resolve colour.
        setTextColor(ensureReadableTextColor(resolveThemeTextColor()))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setTextColor(ensureReadableTextColor(resolveThemeTextColor()))
    }

    /**
     * Resolves [android.R.attr.textColorPrimary] of the reader-themed context to a colour.
     *
     * In the app's Material3 themes that attribute is not a colour integer: it points to a
     * ColorStateList resource, and the resolved [TypedValue] then carries the reference in
     * [TypedValue.resourceId] while [TypedValue.data] is not a colour at all (the value even
     * arrives as TYPE_STRING, so checking for TYPE_REFERENCE is not enough — the resource id
     * is the reliable signal). Returning [TypedValue.data] blindly painted the text in a
     * garbage, near-transparent colour: invisible prose on the reader's dark background.
     * So a resource behind the value is read as the state list's default colour, [TypedValue.data]
     * is only trusted when it is a plain colour integer, and anything else keeps the view's
     * current text colour.
     */
    private fun resolveThemeTextColor(): Int {
        val typedValue = TypedValue()
        if (!context.theme.resolveAttribute(android.R.attr.textColorPrimary, typedValue, true)) {
            return currentTextColor
        }
        return when {
            typedValue.resourceId != 0 ->
                ContextCompat.getColorStateList(context, typedValue.resourceId)?.defaultColor ?: currentTextColor
            typedValue.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT -> typedValue.data
            else -> currentTextColor
        }
    }

    /**
     * Safety net against a relapse of the invisible-text bug: checks the WCAG contrast
     * ratio of [textColor] against the background this view will actually be drawn on and
     * swaps in plain white or black (whichever contrasts more) when the ratio is too low.
     *
     * This view paints no background of its own and neither do its holders, so the effective
     * background is the reader's, painted behind the viewer by ReaderActivity with
     * [readerBackgroundColor] for the current reader theme (white, black, gray #202125, or
     * automatic following night mode) — resolved here through that same helper and the same
     * preference. A translucent colour is first composited over that background, because a
     * garbage alpha is exactly how the original bug hid the text.
     *
     * The threshold is [MIN_CONTRAST_RATIO]: below 3:1 an 18sp text is unreadable, the broken
     * resolution measured 1.00, and a healthy one measures 12–21, so 3.0 separates the two
     * without false positives.
     */
    private fun ensureReadableTextColor(textColor: Int): Int {
        val backgroundColor = resolveReaderBackgroundColor()
        val effectiveTextColor = compositeOver(textColor, backgroundColor)
        if (contrastRatio(effectiveTextColor, backgroundColor) >= MIN_CONTRAST_RATIO) {
            return textColor
        }
        return if (contrastRatio(Color.WHITE, backgroundColor) >= contrastRatio(Color.BLACK, backgroundColor)) {
            Color.WHITE
        } else {
            Color.BLACK
        }
    }

    private fun resolveReaderBackgroundColor(): Int {
        val readerTheme = ReaderPreferences.ReaderTheme.fromValue(
            context.appGraph.readerPreferences.readerTheme.get(),
        )
        return context.readerBackgroundColor(readerTheme)
    }

    /** [foreground] as it will actually appear drawn over [background]. */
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
        const val TEXT_SIZE_SP = 18f
        const val LINE_SPACING_MULTIPLIER = 1.5f
        const val MIN_CONTRAST_RATIO = 3.0
    }
}
