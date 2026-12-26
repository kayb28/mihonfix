package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatTextView
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import eu.kanade.tachiyomi.util.system.dpToPx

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
        setTextColor(resolveThemeTextColor())
    }

    fun bind(page: TextReaderPage) {
        text = page.text
    }

    private fun resolveThemeTextColor(): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(android.R.attr.textColorPrimary, typedValue, true)) {
            typedValue.data
        } else {
            currentTextColor
        }
    }

    private companion object {
        const val TEXT_SIZE_SP = 18f
        const val LINE_SPACING_MULTIPLIER = 1.5f
    }
}
