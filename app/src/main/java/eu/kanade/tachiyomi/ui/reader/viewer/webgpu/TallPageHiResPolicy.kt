package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * DOCUMENTO INSTRUCTIVO del usuario 2026-12-06 «Restaurar la calidad total de páginas
 * altas en el EXPERIMENTAL (sin pantalla negra)» — the DOBLE PISO de presentación (§5
 * Paso 3, opción 2): the RUTA B single-tile guarantee stays the ALWAYS-PRESENT safe floor
 * (jamás negras — no se elimina, R10/§4), and the VISIBLE REGION re-renders at FULL
 * resolution via the maquinaria de regiones. CICLO LIVE (reporte de dispositivo del
 * 2026-12-09 sobre fork.66, «las grandes quedan en negro… cada que muevo la pantalla
 * deba de hacerlo»): the re-render is no longer a REST floor — it is a LIVE layer that
 * FOLLOWS the scroll: the overlay is KEPT in motion (it stays aligned to its page, so
 * it keeps drawing valid native pixels while it lasts), and a fresh one decodes whenever
 * the viewport escapes the region the current overlay covers ([needsRefresh]) — the
 * sharp region tracks the reader instead of waiting for a 350 ms rest. The floor under
 * it is what the device PROVES: the single-tile soft giant (fork.55–65 conduct), never
 * the multi-tile draw that stayed black through TWO backends (Fallo I androidx.webgpu ·
 * fork.66 GLES, volcado 2026-12-08 18:32: 13/13 y 11/11 bandas «texture ok», colocación
 * correcta aspect=0.016 pageHeight=76250, NEGRO persistente mientras p1/p4/p5 de 1 tesela
 * sí dibujaban en la MISMA sesión).
 *
 * Pure decisions, JVM-testable (same pattern as SingleTileFramePolicy /
 * ContinuousZoomPolicy). The wiring — the viewers' motion pulses and the hi-res overlay
 * tile — is the only caller; on any failure the floor stays and the page NEVER goes
 * multi-tile, never black.
 */
object TallPageHiResPolicy {

    /**
     * The settle window the LIVE layer's exact catch waits for: motion pulses reset it, and
     * past it the resting viewport gets one final refresh ([regionForLive] re-cuts around
     * the resting position — the scroll-time refreshes run with margins, this one lands
     * the reading spot exactly). [I] scope decision (instructive §5 does not fix a number):
     * 350 ms — imperceptible as latency, far above the frame pace.
     */
    const val REST_SETTLE_MS = 350L

    /**
     * Whether the live hi-res layer is ON for this viewer: the user's opt-in flag AND the
     * single-tile guarantee ([RegionDecodePolicy.singleTileGuaranteed] — universal since the
     * 2026-12-09 black-pages report: the multi-tile draw is unproven on the device in EVERY
     * mode, so every mode's giants ride the soft floor plus this layer).
     */
    fun enabled(flagOn: Boolean, singleTileGuarantee: Boolean): Boolean =
        flagOn && singleTileGuarantee

    /**
     * CALIDAD TOTAL (orden del usuario 2026-12-09): whether a stored page still needs the
     * hi-res layer at all — only a RUTA B floor page does (single texture, frame over the
     * one-texture limit → soft). A page the region route stored AS TILES already draws at
     * full resolution in every frame (nítida in motion and at rest), so its layer would only
     * re-decode pixels the strip already shows; a page that fits one texture was always full
     * resolution (bit for bit today). The wiring's skip guard is the only caller.
     */
    fun floorNeeded(frameExceedsOneTexture: Boolean, storedAsTiles: Boolean): Boolean =
        frameExceedsOneTexture && !storedAsTiles

    /** The visible portion of a frame, in frame pixels (top-down). */
    data class VisibleRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    /**
     * The part of the frame the viewport currently shows, from the SAME NDC placement the
     * frame draws with ([fork.core.reader.LongStripFitPolicy.Fit] for the paged viewer, the
     * placed [GlesSurfaceRenderer.PageDraw] transform for the continuous one —
     * both are NDC half-extents + center). NDC y is up while frames are top-first (the
     * shader flips: uv.y = 0.5 − y·0.5), and the page's own NDC extent maps to
     * [0, frameHeight], so the top edge of the visible window maps from the LARGEST NDC y.
     * Nothing visible, or a degenerate placement → null.
     */
    fun visibleFrameRect(
        scaleX: Float,
        scaleY: Float,
        offsetX: Float,
        offsetY: Float,
        frameWidth: Int,
        frameHeight: Int,
    ): VisibleRect? {
        if (!scaleX.isFinite() || !scaleY.isFinite() || !offsetX.isFinite() || !offsetY.isFinite()) return null
        if (scaleX <= 0f || scaleY <= 0f || frameWidth <= 0 || frameHeight <= 0) return null
        // FIJO-255-04 R5: Float.MAX_VALUE is finite but offset+scale
        // overflows to Infinity; clamp to a sane NDC neighbourhood first.
        val scaleX = scaleX.coerceAtMost(1e6f)
        val scaleY = scaleY.coerceAtMost(1e6f)
        val offsetX = offsetX.coerceIn(-1e6f, 1e6f)
        val offsetY = offsetY.coerceIn(-1e6f, 1e6f)
        val leftNdc = maxOf(-1f, offsetX - scaleX)
        val rightNdc = minOf(1f, offsetX + scaleX)
        val topNdc = minOf(1f, offsetY + scaleY)
        val bottomNdc = maxOf(-1f, offsetY - scaleY)
        if (rightNdc <= leftNdc || topNdc <= bottomNdc) return null
        val left = (((leftNdc - offsetX) / scaleX + 1f) / 2f * frameWidth).roundToInt()
            .coerceIn(0, frameWidth)
        val right = (((rightNdc - offsetX) / scaleX + 1f) / 2f * frameWidth).roundToInt()
            .coerceIn(0, frameWidth)
        val top = ((offsetY + scaleY - topNdc) / (2f * scaleY) * frameHeight).roundToInt()
            .coerceIn(0, frameHeight)
        val bottom = ((offsetY + scaleY - bottomNdc) / (2f * scaleY) * frameHeight).roundToInt()
            .coerceIn(0, frameHeight)
        if (right <= left || bottom <= top) return null
        return VisibleRect(left, top, right, bottom)
    }

    /**
     * The hi-res region to decode for [rect]: clamped inside the frame and CUT to ONE
     * texture at the HQ-effective band ceiling ([DeviceTextureLimitPolicy.regionBandCeiling]
     * — ENMIENDA v1: bands planned above it were created «texture ok» but never rendered on
     * the user's device, while the HQ draws these same pages at its 4096 default). The shape
     * is the layer's own guarantee: EXACTLY one texture — the only draw path proven on this
     * device (RUTA B §1.2) — so the overlay can never become the multi-tile draw that
     * never drew, never a black page. The cut keeps the region's TOP (the reading position);
     * whatever the cut leaves stays on the safe floor. Degenerate → null.
     */
    fun regionFor(
        rect: VisibleRect,
        frameWidth: Int,
        frameHeight: Int,
        deviceLimit: Int,
    ): GpuTilePlanPolicy.Tile? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        if (rect.right <= rect.left || rect.bottom <= rect.top) return null
        // A rect entirely outside the frame has no region; do not fabricate an edge tile.
        if (rect.right <= 0 || rect.left >= frameWidth || rect.bottom <= 0 || rect.top >= frameHeight) return null
        val limit = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit)
        val left = rect.left.coerceIn(0, frameWidth - 1)
        val top = rect.top.coerceIn(0, frameHeight - 1)
        val right = rect.right.coerceIn(left + 1, frameWidth).coerceAtMost(left + limit)
        val bottom = rect.bottom.coerceIn(top + 1, frameHeight).coerceAtMost(top + limit)
        val width = right - left
        val height = bottom - top
        if (width <= 0 || height <= 0) return null
        val region = GpuTilePlanPolicy.Tile(sourceX = left, sourceY = top, width = width, height = height)
        // The single-tile shape is the floor's own guarantee — assert it at the policy level.
        if (!SingleTileFramePolicy.fitsOneTexture(width, height, deviceLimit)) return null
        return region
    }

    /**
     * CICLO LIVE: the region [needsRefresh] demands covered — the visible rect cut to the
     * layer's own single-tile ceiling, keeping its TOP-LEFT (the reading position). The cut
     * only bites when the visible rect itself is wider/taller than one texture (a heavily
     * minified giant): there the layer covers the reading edge nítida and the rest stays on
     * the floor, and the coverage check stays satisfiable — a target larger than the ceiling
     * could never be covered and the refresh would spin. Pure; [regionForLive] and
     * [needsRefresh] both read it, so they can never disagree about what "covered" means.
     */
    fun coverageTarget(visible: VisibleRect, deviceLimit: Int): VisibleRect {
        val limit = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit)
        // Long math: left/top near Int.MAX_VALUE must not overflow the limit cap.
        val left = visible.left.coerceAtLeast(0)
        val top = visible.top.coerceAtLeast(0)
        val right = visible.right.toLong().coerceAtMost(left.toLong() + limit)
            .coerceAtLeast(left.toLong() + 1).toInt()
        val bottom = visible.bottom.toLong().coerceAtMost(top.toLong() + limit)
            .coerceAtLeast(top.toLong() + 1).toInt()
        return VisibleRect(left, top, right, bottom)
    }

    /**
     * CICLO LIVE (reporte de dispositivo del 2026-12-09): whether the live layer must
     * re-decode — [covered] is the region the page's CURRENT overlay carries (null: nothing
     * yet). The viewport escaped the covered region when any of the coverage target's edges
     * sits outside it by more than the tolerance — a couple of pixels, so rounding never
     * ping-pongs a refresh loop. The covered region's margins ([regionForLive]) mean an
     * ordinary scroll stays «covered» for a couple of screens: the refresh only fires when
     * the reader genuinely reaches for uncovered pixels.
     */
    fun needsRefresh(
        covered: GpuTilePlanPolicy.Tile?,
        visible: VisibleRect,
        deviceLimit: Int,
    ): Boolean {
        val target = coverageTarget(visible, deviceLimit)
        if (covered == null) return true
        val tolerance = COVERAGE_TOLERANCE_PX
        if (target.left.toLong() < covered.sourceX.toLong() - tolerance) return true
        if (target.right.toLong() > covered.sourceX.toLong() + covered.width + tolerance) return true
        if (target.top.toLong() < covered.sourceY.toLong() - tolerance) return true
        if (target.bottom.toLong() > covered.sourceY.toLong() + covered.height + tolerance) return true
        return false
    }

    /**
     * CICLO LIVE: the region a refresh decodes — the [coverageTarget] of the visible rect
     * expanded with a read-ahead margin ([LIVE_MARGIN_VIEWPORTS] viewports above and below,
     * clamped to the frame), so one decode covers several screens of ordinary scroll instead
     * of one viewport per refresh. The ceiling cut is [regionFor]'s own (ONE texture at the
     * HQ-effective band ceiling, the shape proven on this device), applied after the margin:
     * the cut bites FIRST on the trailing (top) margin, keeping the target and the forward
     * margin — reading order. Degenerate → null.
     */
    fun regionForLive(
        visible: VisibleRect,
        frameWidth: Int,
        frameHeight: Int,
        deviceLimit: Int,
    ): GpuTilePlanPolicy.Tile? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        if (visible.right <= 0 || visible.left >= frameWidth ||
            visible.bottom <= 0 || visible.top >= frameHeight
        ) {
            return null
        }
        val target = coverageTarget(visible, deviceLimit)
        val limit = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit)
        val margin = (target.height.toFloat() * LIVE_MARGIN_VIEWPORTS).roundToInt()
        val topMargin = margin.coerceAtMost(target.top).coerceAtLeast(0)
        val bottomMargin = margin.coerceAtMost(frameHeight - target.bottom).coerceAtLeast(0)
        // The ceiling bites first on the TRAILING margin — the target and the forward
        // margin survive the cut in reading order.
        val over = (target.height + topMargin + bottomMargin - limit).coerceAtLeast(0)
        val trailingCut = over.coerceAtMost(topMargin)
        val leadCut = over - trailingCut
        val top = target.top - topMargin + trailingCut
        val bottom = target.bottom + bottomMargin - leadCut
        return regionFor(
            VisibleRect(target.left, top, target.right, bottom),
            frameWidth,
            frameHeight,
            deviceLimit,
        )
    }

    /** [I] The coverage escape tolerance in source pixels — rounding slack, nothing visual. */
    private const val COVERAGE_TOLERANCE_PX = 2

    /**
     * [I] The live layer's read-ahead margin, in viewports of the target's own height (each
     * side): one screen of scroll in either direction stays covered by a single decode. The
     * value trades decode churn against sharp-content reach: 1.0 keeps a refresh to roughly
     * every two viewports of forward reading.
     */
    private const val LIVE_MARGIN_VIEWPORTS = 1.0f

    /**
     * CICLO LIVE ciclo 2 (reporte de dispositivo del 2026-12-09 sobre fork.68: «ya probé
     * la build no hay más negro pero la calidad baja aún continúa»): whether a stored page
     * needs the live layer at all — [floorNeeded] fed with the FILE frame ([overlayFrame]),
     * never the stored image's own dims. The single-tile guarantee downsamples every giant
     * until it FITS one texture (that is exactly what makes it a single tile — p2 800x49740
     * → 200x12435), so the STORED dims of a soft floor can never say "this page is taller
     * than one texture": fork.68 fed [floorNeeded] the stored dims and the layer NEVER
     * engaged for precisely the pages it was built for — the giants stayed at the sample's
     * resolution forever, with the toggle ON or OFF. The wiring's only caller is
     * [AndroidxWebGpuBaseViewer.refreshHiResFloorsOnce].
     */
    fun needsOverlay(
        frameWidth: Int,
        frameHeight: Int,
        storedAsTiles: Boolean,
        deviceLimit: Int,
    ): Boolean = floorNeeded(
        frameExceedsOneTexture = !SingleTileFramePolicy.fitsOneTexture(
            frameWidth,
            frameHeight,
            deviceLimit,
        ),
        storedAsTiles = storedAsTiles,
    )

    /**
     * CICLO LIVE ciclo 2: the frame the layer's region math runs in — the FILE reference
     * the decode recorded for the page (the file's own header parse, the decoder's header
     * without one), EXIF-orientated to match the stored frame, when the two are
     * proportional (the trust ladder's own check — the stored frame is a proportional rung
     * of the reference, or the reference itself); the stored frame's own dims otherwise
     * (no reference, or an inconsistent one — fork.68's conduct, never worse). The
     * orientation matters because `decode(region)` cuts in the DECODER's oriented space,
     * the same space the stored frame lives in, while a raw header parse can still carry
     * the pre-EXIF turn.
     */
    fun overlayFrame(
        referenceWidth: Int?,
        referenceHeight: Int?,
        storedWidth: Int,
        storedHeight: Int,
    ): FrameDecodeTrustPolicy.Size {
        if (referenceWidth == null || referenceHeight == null ||
            referenceWidth <= 0 || referenceHeight <= 0 ||
            storedWidth <= 0 || storedHeight <= 0
        ) {
            return FrameDecodeTrustPolicy.Size(storedWidth, storedHeight)
        }
        if (!FrameDecodeTrustPolicy.acceptsDeliveredFrame(
                referenceWidth = referenceWidth,
                referenceHeight = referenceHeight,
                frameWidth = storedWidth,
                frameHeight = storedHeight,
            )
        ) {
            return FrameDecodeTrustPolicy.Size(storedWidth, storedHeight)
        }
        // EXIF quarter turn: keep the orientation whose aspect matches the stored frame's.
        val storedAspect = storedWidth.toFloat() / storedHeight
        val referenceAspect = referenceWidth.toFloat() / referenceHeight
        val directDrift = abs(referenceAspect / storedAspect - 1f)
        val turnedDrift = abs(referenceAspect * storedAspect - 1f)
        return if (directDrift <= turnedDrift) {
            FrameDecodeTrustPolicy.Size(referenceWidth, referenceHeight)
        } else {
            FrameDecodeTrustPolicy.Size(referenceHeight, referenceWidth)
        }
    }

    /**
     * CICLO LIVE ciclo 2: the overlay tile's SOURCE RECT, in the STORED frame's
     * coordinates — the space the wrapper's own placement maps (the renderer's
     * tileQuad), while [region] is the decode's rectangle in the FILE frame. Proportional
     * and clamped: the ceil rounding of a sample rung leaves the two frames' aspects a
     * hair apart, and the sub-pixel placement drift that costs is invisible.
     */
    fun placementRect(
        region: GpuTilePlanPolicy.Tile,
        frameWidth: Int,
        frameHeight: Int,
        storedWidth: Int,
        storedHeight: Int,
    ): GpuTilePlanPolicy.Tile {
        if (frameWidth <= 0 || frameHeight <= 0 || storedWidth <= 0 || storedHeight <= 0) {
            return region
        }
        // Entirely outside the frame: keep the region as-is instead of an edge tile.
        if (region.width <= 0 || region.height <= 0 ||
            region.sourceX.toLong() + region.width <= 0 || region.sourceX >= frameWidth ||
            region.sourceY.toLong() + region.height <= 0 || region.sourceY >= frameHeight
        ) {
            return region
        }
        val sx = storedWidth.toFloat() / frameWidth
        val sy = storedHeight.toFloat() / frameHeight
        val left = (region.sourceX * sx).roundToInt().coerceIn(0, storedWidth - 1)
        val top = (region.sourceY * sy).roundToInt().coerceIn(0, storedHeight - 1)
        val right = ((region.sourceX.toFloat() + region.width) * sx).roundToInt()
            .coerceIn(left + 1, storedWidth)
        val bottom = ((region.sourceY.toFloat() + region.height) * sy).roundToInt()
            .coerceIn(top + 1, storedHeight)
        return GpuTilePlanPolicy.Tile(
            sourceX = left,
            sourceY = top,
            width = right - left,
            height = bottom - top,
        )
    }
}
