package eu.kanade.presentation.reader.appbars

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import eu.kanade.tachiyomi.ui.reader.setting.ReaderOrientation
import eu.kanade.tachiyomi.ui.reader.setting.ReadingMode
import mihon.icons.custommaterialsymbols.CustomMaterialSymbols
import mihon.icons.custommaterialsymbols.rounded.CropOff
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Crop
import mihon.icons.materialsymbols.rounded.Public
import mihon.icons.materialsymbols.rounded.Settings
import mihon.icons.materialsymbols.rounded.SkipNext
import mihon.icons.materialsymbols.rounded.SkipPrevious
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Barra inferior del lector, CONFIGURABLE (A4 del traspaso tramo 1).
 *
 * Adaptado de TachiyomiJ2K (`ReaderBottomButton.kt:10-24` + uso en
 * `ReaderActivity.kt:804-821`, commit b83defe42b2ac9f460667bda3a42fdd9d12e767e,
 * licencia Apache-2.0): el J2K mostraba/ocultaba botones según su preferencia
 * `readerBottomButtons`; aquí el catálogo está acotado a las acciones del lector
 * del fork (ver [ReaderBottomAction]) y la barra se pinta en el ORDEN del catálogo
 * según la preferencia (default = barra actual: cero cambios si no se toca).
 * Común a los tres visores (STOCK/HQ/EXPERIMENTAL): vive fuera de ellos y no los
 * toca — el wiring es solo de esta barra.
 */
@Composable
fun ReaderBottomBar(
    actions: List<ReaderBottomAction>,
    readingMode: ReadingMode,
    onClickReadingMode: () -> Unit,
    orientation: ReaderOrientation,
    onClickOrientation: () -> Unit,
    cropEnabled: Boolean,
    onClickCropBorder: () -> Unit,
    onClickSettings: () -> Unit,
    onClickWebView: (() -> Unit)?,
    onClickPrevChapter: () -> Unit,
    onClickNextChapter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .pointerInput(Unit) {},
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { action ->
            when (action) {
                ReaderBottomAction.ReadingMode -> IconButton(onClick = onClickReadingMode) {
                    Icon(
                        imageVector = readingMode.icon,
                        contentDescription = stringResource(MR.strings.viewer),
                    )
                }

                ReaderBottomAction.Rotation -> IconButton(onClick = onClickOrientation) {
                    Icon(
                        imageVector = orientation.icon,
                        contentDescription = stringResource(MR.strings.rotation_type),
                    )
                }

                ReaderBottomAction.CropBorders -> IconButton(onClick = onClickCropBorder) {
                    Icon(
                        imageVector = if (cropEnabled) {
                            MaterialSymbols.Rounded.Crop
                        } else {
                            CustomMaterialSymbols.Rounded.CropOff
                        },
                        contentDescription = stringResource(MR.strings.pref_crop_borders),
                    )
                }

                ReaderBottomAction.Settings -> IconButton(onClick = onClickSettings) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Settings,
                        contentDescription = stringResource(MR.strings.action_settings),
                    )
                }

                ReaderBottomAction.WebView -> onClickWebView?.let { onClick ->
                    IconButton(onClick = onClick) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Public,
                            contentDescription = stringResource(MR.strings.action_open_in_web_view),
                        )
                    }
                }

                ReaderBottomAction.PrevChapter -> IconButton(onClick = onClickPrevChapter) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.SkipPrevious,
                        contentDescription = stringResource(MR.strings.action_previous_chapter),
                    )
                }

                ReaderBottomAction.NextChapter -> IconButton(onClick = onClickNextChapter) {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.SkipNext,
                        contentDescription = stringResource(MR.strings.action_next_chapter),
                    )
                }
            }
        }
    }
}
