package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.util.TypedValue
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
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

    private companion object {
        const val TEXT_SIZE_SP = 18f
        const val LINE_SPACING_MULTIPLIER = 1.5f
    }
}
