package com.widgetshub.app.widgets.vitals

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.WidgetCanvasUtils
import com.widgetshub.app.widgets.WidgetSizeUtils
import com.widgetshub.app.widgets.WidgetThemeStyle
import com.widgetshub.app.widgets.boost.BoostController
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * System Info (Material 3 Expressive): a bold hero block for the battery (big percentage, thick
 * gauge, charging power) and donut rings for memory, storage and CPU heat.
 * Layouts: pill (2×1 / 4×1), square (2×2), wide (4×2) and tall (2×3+).
 */
object VitalsRenderer {

    data class RenderedVitals(
        val bitmap: Bitmap,
        val isPill: Boolean,
        val padLeftPx: Int,
        val padTopPx: Int,
        val padRightPx: Int,
        val padBottomPx: Int,
    )

    /** One reading. [fraction] drives the gauge. */
    private class Metric(
        val label: String,
        val value: String,
        val ring: String,
        val sub: String,
        val fraction: Float,
        val color: Int,
        val icon: Path,
    )

    private class Ink(
        val base: Int,
        val hero: Int,
        val heroInk: Int,
        val heroSub: Int,
        val heroTrack: Int,
        val ink: Int,
        val sub: Int,
        val track: Int,
    )

    fun render(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        boxWidthDp: Float,
        boxHeightDp: Float,
        waveProgress: Float = 1f,
        haloProgress: Float = 1f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
        snapshot: VitalsController.VitalsSnapshot? = null,
    ): Bitmap = renderWithBounds(
        context, themeStyle, widgetId, boxWidthDp, boxHeightDp,
        waveProgress, haloProgress, pressScale, maxDimPx, snapshot,
    ).bitmap

    fun renderWithBounds(
        context: Context,
        themeStyle: WidgetThemeStyle,
        widgetId: Int = -1,
        boxWidthDp: Float,
        boxHeightDp: Float,
        waveProgress: Float = 1f,
        haloProgress: Float = 1f,
        pressScale: Float = 1f,
        maxDimPx: Int = 960,
        snapshot: VitalsController.VitalsSnapshot? = null,
    ): RenderedVitals {
        val isPill = boxHeightDp < 92f
        val bounds = WidgetSizeUtils.computeCanvasBounds(
            context = context,
            boxWidthDp = boxWidthDp,
            boxHeightDp = boxHeightDp,
            minWidthDp = 110f,
            minHeightDp = if (isPill) 44f else 92f,
            maxDimPx = maxDimPx,
        )
        val w = bounds.widthPx.toFloat()
        val h = bounds.heightPx.toFloat()
        val d = bounds.density
        val bitmap = Bitmap.createBitmap(bounds.widthPx, bounds.heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scratch = WidgetCanvasUtils.scratch()

        val snap = snapshot ?: VitalsController.readLocalSnapshot(context).also {
            if (waveProgress >= 1f && haloProgress >= 1f) VitalsController.markRendered(it)
        }
        val surface = WidgetCanvasUtils.resolveSurfaceColors(context, themeStyle, widgetId)
        val ink = resolveInk(themeStyle, surface, snap)
        val grow = waveProgress.coerceIn(0f, 1f)
        val (hero, rings) = buildMetrics(context, snap, themeStyle, surface, grow)

        val touch = RectF()
        canvas.save()
        canvas.scale(pressScale, pressScale, w / 2f, h / 2f)
        if (isPill) {
            renderPill(context, canvas, w, h, d, hero, rings, ink, surface, scratch, touch)
        } else {
            renderCard(context, canvas, w, h, d, hero, rings, ink, surface, scratch, touch)
        }
        if (haloProgress < 1f) {
            val alpha = ((1f - haloProgress) * 140).roundToInt().coerceIn(0, 255)
            WidgetCanvasUtils.drawDotHalo(
                canvas, touch.centerX(), touch.centerY(), min(touch.width(), touch.height()) / 2f - 2f * d,
                hero.color, alpha, d, scratch = scratch,
            )
        }
        canvas.restore()

        val inv = 1f / bounds.scaleDown
        return RenderedVitals(
            bitmap = bitmap,
            isPill = isPill,
            padLeftPx = (touch.left * inv).roundToInt().coerceAtLeast(0),
            padTopPx = (touch.top * inv).roundToInt().coerceAtLeast(0),
            padRightPx = ((w - touch.right) * inv).roundToInt().coerceAtLeast(0),
            padBottomPx = ((h - touch.bottom) * inv).roundToInt().coerceAtLeast(0),
        )
    }

    // ------------------------------------------------------------------------------------------
    // Layouts
    // ------------------------------------------------------------------------------------------

    private fun renderPill(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        hero: Metric,
        rings: List<Metric>,
        ink: Ink,
        surface: WidgetCanvasUtils.SurfaceColors,
        scratch: WidgetCanvasUtils.RenderScratch,
        touch: RectF,
    ) {
        val wide = w >= 230f * d
        val pill = WidgetCanvasUtils.computePillRect(
            w = w, h = h, d = d, padH = 4f * d, padV = 4f * d, maxPillHDp = 58f,
            maxWidthRatio = if (wide) 6.5f else 3.4f, minWidthRatio = 2.5f, outRect = RectF(),
        )
        touch.set(pill)
        val ph = pill.height()
        val cy = pill.centerY()
        drawBase(canvas, pill, ph / 2f, ink, surface, d, scratch)

        // Hero orb: ring gauge with the icon inside.
        val inset = (ph * 0.11f).coerceIn(4f * d, 6.5f * d)
        val orbR = ph / 2f - inset
        val orbCx = pill.left + inset + orbR
        WidgetCanvasUtils.drawInnerGlassPill(canvas, RectF(orbCx - orbR, cy - orbR, orbCx + orbR, cy + orbR), orbR, ink.hero, surface, d, scratch)
        val ringStroke = (orbR * 0.16f).coerceIn(2.2f * d, 3.6f * d)
        WidgetCanvasUtils.drawDonut(canvas, orbCx, cy, orbR - ringStroke / 2f - 2f * d, ringStroke, hero.fraction, hero.color, ink.heroTrack, scratch)
        WidgetCanvasUtils.drawVectorIcon(canvas, hero.icon, orbCx, cy, orbR * 0.95f, ink.heroInk, scratch = scratch)

        val textLeft = orbCx + orbR + 8f * d
        val ringsShown = if (wide) rings.take(3) else emptyList()
        val ringSlot = ph * 0.92f
        val textRight = pill.right - inset - 4f * d - ringsShown.size * ringSlot
        val maxW = (textRight - textLeft).coerceAtLeast(30f * d)
        val value = textPaint(context, 650, (ph * 0.40f).coerceIn(12f * d, 24f * d), ink.ink, surface, d)
        value.textSize = WidgetCanvasUtils.computeFitTextSize(hero.value, value, maxW, value.textSize, 10f * d)
        val sub = textPaint(context, 520, (ph * 0.18f).coerceIn(8f * d, 11f * d), ink.sub, surface, d)
        val vfm = value.fontMetrics
        val sfm = sub.fontMetrics
        val vH = (vfm.descent - vfm.ascent) * 0.9f
        val sH = sfm.descent - sfm.ascent
        val top = cy - (vH + sH) / 2f
        canvas.drawText(hero.value, textLeft, top - vfm.ascent * 0.92f, value)
        val subText = if (!wide && rings.isNotEmpty()) "${hero.sub} · ${rings[0].label} ${rings[0].ring}" else hero.sub
        canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(subText, sub, maxW), textLeft, top + vH - sfm.ascent, sub)

        // Wide pills: mini rings for the other readings.
        ringsShown.forEachIndexed { i, m ->
            val rcx = textRight + 4f * d + ringSlot * (i + 0.5f)
            val r = ringSlot * 0.32f
            val rcy = cy - ph * 0.09f
            WidgetCanvasUtils.drawDonut(canvas, rcx, rcy, r, (r * 0.22f).coerceAtLeast(2f * d), m.fraction, m.color, ink.track, scratch)
            val rp = textPaint(context, 650, (r * 0.62f).coerceIn(7f * d, 11f * d), ink.ink, surface, d, Paint.Align.CENTER)
            rp.textSize = WidgetCanvasUtils.computeFitTextSize(m.ring, rp, r * 1.45f, rp.textSize, 6.5f * d)
            val rfm = rp.fontMetrics
            canvas.drawText(m.ring, rcx, rcy - (rfm.ascent + rfm.descent) / 2f, rp)
            val lp = textPaint(context, 560, (ph * 0.14f).coerceIn(7f * d, 9.5f * d), ink.sub, surface, d, Paint.Align.CENTER)
            canvas.drawText(m.label, rcx, rcy + r + 2.5f * d - lp.fontMetrics.ascent, lp)
        }
    }

    private fun renderCard(
        context: Context,
        canvas: Canvas,
        w: Float,
        h: Float,
        d: Float,
        hero: Metric,
        rings: List<Metric>,
        ink: Ink,
        surface: WidgetCanvasUtils.SurfaceColors,
        scratch: WidgetCanvasUtils.RenderScratch,
        touch: RectF,
    ) {
        val pad = 4f * d
        val card = RectF(pad, pad, w - pad, h - pad)
        touch.set(card)
        val cw = card.width()
        val ch = card.height()
        val corner = (min(cw, ch) * 0.16f).coerceAtMost(30f * d)
        drawBase(canvas, card, corner, ink, surface, d, scratch)
        val gap = (min(cw, ch) * 0.045f).coerceIn(6f * d, 10f * d)
        val inner = RectF(card.left + gap, card.top + gap, card.right - gap, card.bottom - gap)
        val heroCorner = (corner - gap * 0.6f).coerceAtLeast(12f * d)

        when {
            cw >= ch * 1.45f -> {
                val heroRect = RectF(inner.left, inner.top, inner.left + inner.width() * 0.48f, inner.bottom)
                drawHero(context, canvas, heroRect, heroCorner, hero, ink, surface, d, scratch)
                val rest = RectF(heroRect.right + gap, inner.top, inner.right, inner.bottom)
                drawRingList(context, canvas, rest, rings, ink, surface, d, scratch)
            }
            ch >= cw * 1.35f -> {
                val heroRect = RectF(inner.left, inner.top, inner.right, inner.top + inner.height() * 0.40f)
                drawHero(context, canvas, heroRect, heroCorner, hero, ink, surface, d, scratch)
                drawRingList(context, canvas, RectF(inner.left, heroRect.bottom + gap, inner.right, inner.bottom), rings, ink, surface, d, scratch)
            }
            else -> {
                val split = if (rings.isEmpty()) inner.bottom else inner.top + inner.height() * 0.58f
                val heroRect = RectF(inner.left, inner.top, inner.right, split)
                drawHero(context, canvas, heroRect, heroCorner, hero, ink, surface, d, scratch)
                if (rings.isNotEmpty()) {
                    drawRingRow(context, canvas, RectF(inner.left, split + gap * 0.5f, inner.right, inner.bottom), rings, ink, surface, d, scratch, showSub = false)
                }
            }
        }
    }

    /** Hero block: label row, giant value, thick gauge, detail line. */
    private fun drawHero(
        context: Context,
        canvas: Canvas,
        rect: RectF,
        corner: Float,
        m: Metric,
        ink: Ink,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        WidgetCanvasUtils.drawInnerGlassPill(canvas, rect, corner, ink.hero, surface, d, scratch)
        val padX = (rect.width() * 0.08f).coerceIn(10f * d, 16f * d)
        val padY = (rect.height() * 0.10f).coerceIn(8f * d, 14f * d)
        val left = rect.left + padX
        val right = rect.right - padX
        val maxW = right - left

        val label = textPaint(context, 640, (rect.height() * 0.11f).coerceIn(9.5f * d, 13.5f * d), ink.heroInk, surface, d)
        val lfm = label.fontMetrics
        val labelH = lfm.descent - lfm.ascent
        val iconSize = labelH * 1.05f
        val labelCy = rect.top + padY + labelH / 2f
        WidgetCanvasUtils.drawVectorIcon(canvas, m.icon, left + iconSize / 2f, labelCy, iconSize, m.color, scratch = scratch)
        canvas.drawText(
            WidgetCanvasUtils.fitTextWithEllipsis(m.label, label, maxW - iconSize - 4f * d),
            left + iconSize + 4f * d,
            labelCy - (lfm.ascent + lfm.descent) / 2f,
            label,
        )

        val sub = textPaint(context, 520, (rect.height() * 0.095f).coerceIn(8.5f * d, 12.5f * d), ink.heroSub, surface, d)
        val sfm = sub.fontMetrics
        val subH = sfm.descent - sfm.ascent
        val barH = (rect.height() * 0.085f).coerceIn(6f * d, 12f * d)
        val bottomStack = barH + 6f * d + subH
        val valueTop = rect.top + padY + labelH + 2f * d
        val valueBottom = rect.bottom - padY - bottomStack - 4f * d
        val value = textPaint(context, 600, ((valueBottom - valueTop) * 1.15f).coerceIn(16f * d, 64f * d), ink.heroInk, surface, d)
        value.textSize = WidgetCanvasUtils.computeFitTextSize(m.value, value, maxW, value.textSize, 14f * d)
        val vfm = value.fontMetrics
        canvas.drawText(m.value, left - value.textSize * 0.03f, valueBottom - vfm.descent * 0.3f, value)

        val barTop = rect.bottom - padY - subH - 6f * d - barH
        WidgetCanvasUtils.drawM3TrackProgressBar(canvas, left, barTop, right, barH, m.fraction, m.color, ink.heroTrack, d, scratch)
        canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(m.sub, sub, maxW), left, rect.bottom - padY - sfm.descent, sub)
    }

    /** Readings as donuts side by side, label (and optional detail) underneath. */
    private fun drawRingRow(
        context: Context,
        canvas: Canvas,
        rect: RectF,
        rings: List<Metric>,
        ink: Ink,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
        showSub: Boolean,
    ) {
        if (rings.isEmpty()) return
        val n = rings.size
        val colW = rect.width() / n
        val label = textPaint(context, 600, (rect.height() * 0.13f).coerceIn(8.5f * d, 12.5f * d), ink.ink, surface, d, Paint.Align.CENTER)
        val sub = textPaint(context, 500, (rect.height() * 0.105f).coerceIn(7.5f * d, 11f * d), ink.sub, surface, d, Paint.Align.CENTER)
        val lfm = label.fontMetrics
        val sfm = sub.fontMetrics
        val textH = (lfm.descent - lfm.ascent) + if (showSub) sfm.descent - sfm.ascent else 0f
        val r = (min(colW * 0.40f, (rect.height() - textH - 6f * d) / 2f)).coerceAtLeast(10f * d)
        val stroke = (r * 0.20f).coerceIn(3f * d, 7f * d)
        val blockH = r * 2f + 4f * d + textH
        val top = rect.top + (rect.height() - blockH) / 2f
        rings.forEachIndexed { i, m ->
            val cx = rect.left + colW * (i + 0.5f)
            val cy = top + r
            WidgetCanvasUtils.drawDonut(canvas, cx, cy, r - stroke / 2f, stroke, m.fraction, m.color, ink.track, scratch)
            val vp = textPaint(context, 660, (r * 0.52f).coerceIn(8f * d, 18f * d), ink.ink, surface, d, Paint.Align.CENTER)
            vp.textSize = WidgetCanvasUtils.computeFitTextSize(m.ring, vp, (r - stroke) * 1.6f, vp.textSize, 7f * d)
            val vfm = vp.fontMetrics
            canvas.drawText(m.ring, cx, cy - (vfm.ascent + vfm.descent) / 2f, vp)
            var y = cy + r + 4f * d - lfm.ascent
            canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(m.label, label, colW - 4f * d), cx, y, label)
            if (showSub) {
                y += lfm.descent - sfm.ascent
                canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(m.sub, sub, colW - 4f * d), cx, y, sub)
            }
        }
    }

    /** Tall layout: one row per reading with a donut, label, value and detail. */
    private fun drawRingList(
        context: Context,
        canvas: Canvas,
        rect: RectF,
        rings: List<Metric>,
        ink: Ink,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        if (rings.isEmpty()) return
        val rowH = (rect.height() / rings.size).coerceAtMost(64f * d)
        val r = (rowH * 0.36f).coerceIn(10f * d, 22f * d)
        val top0 = rect.top + (rect.height() - rowH * rings.size) / 2f
        rings.forEachIndexed { i, m ->
            val cy = top0 + rowH * (i + 0.5f)
            val cx = rect.left + 6f * d + r
            val stroke = (r * 0.22f).coerceIn(3f * d, 6f * d)
            WidgetCanvasUtils.drawDonut(canvas, cx, cy, r - stroke / 2f, stroke, m.fraction, m.color, ink.track, scratch)
            val textLeft = cx + r + 12f * d
            val maxW = rect.right - textLeft
            val label = textPaint(context, 620, (rowH * 0.24f).coerceIn(10f * d, 14f * d), ink.ink, surface, d)
            val sub = textPaint(context, 500, (rowH * 0.19f).coerceIn(8.5f * d, 12f * d), ink.sub, surface, d)
            val lfm = label.fontMetrics
            val sfm = sub.fontMetrics
            val blockH = (lfm.descent - lfm.ascent) + (sfm.descent - sfm.ascent)
            val top = cy - blockH / 2f
            canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis("${m.label}  ${m.value}", label, maxW), textLeft, top - lfm.ascent, label)
            canvas.drawText(WidgetCanvasUtils.fitTextWithEllipsis(m.sub, sub, maxW), textLeft, top + (lfm.descent - lfm.ascent) - sfm.ascent, sub)
        }
    }

    // ------------------------------------------------------------------------------------------
    // Data and colours
    // ------------------------------------------------------------------------------------------

    private fun buildMetrics(
        context: Context,
        snap: VitalsController.VitalsSnapshot,
        style: WidgetThemeStyle,
        surface: WidgetCanvasUtils.SurfaceColors,
        grow: Float,
    ): Pair<Metric, List<Metric>> {
        val f = WidgetPrefs.isVitalsFahrenheit(context)
        val showPower = WidgetPrefs.isVitalsShowPower(context)
        val p = surface.palette
        val dark = if (surface.isTranslucent) !surface.textOnLight else surface.isDark
        val mono = style == WidgetThemeStyle.MONOCHROME
        fun pick(classic: Int, classicDark: Int, you: Int?): Int = when {
            mono -> surface.primaryText
            p != null && you != null -> you
            dark -> classicDark
            else -> classic
        }
        val pct = snap.batteryPct
        val batteryColor = when {
            mono -> surface.primaryText
            p != null -> if (pct < 20 && !snap.isCharging) p.tertiary else p.primary
            snap.isCharging || pct >= 50 -> if (dark) Color.rgb(110, 220, 150) else Color.rgb(24, 150, 80)
            pct >= 20 -> if (dark) Color.rgb(255, 196, 90) else Color.rgb(214, 130, 0)
            else -> if (dark) Color.rgb(255, 128, 118) else Color.rgb(210, 40, 40)
        }
        val watts = snap.batteryWatts
        val current = snap.currentMa
        val power = when {
            snap.isCharging && showPower && watts != null && watts > 0.05f ->
                context.getString(R.string.vitals_charging_watts, String.format(Locale.US, "%.1f", watts))
            snap.isCharging -> context.getString(R.string.vitals_charging)
            showPower && current != null -> context.getString(R.string.vitals_draw_ma, kotlin.math.abs(current))
            else -> context.getString(R.string.vitals_on_battery)
        }
        val battTemp = VitalsController.formatTemp(snap.batteryTempC, f)
        val battery = Metric(
            label = context.getString(if (snap.isCharging) R.string.vitals_label_charging else R.string.vitals_label_battery),
            value = "$pct%",
            ring = "$pct%",
            sub = "$power · $battTemp",
            fraction = pct / 100f * grow,
            color = batteryColor,
            icon = if (snap.isCharging) WidgetCanvasUtils.PATH_BOLT else WidgetCanvasUtils.PATH_BATTERY,
        )
        val ram = Metric(
            label = context.getString(R.string.vitals_label_ram),
            value = "${snap.ramUsedPct}%",
            ring = "${snap.ramUsedPct}%",
            sub = context.getString(R.string.vitals_free, BoostController.formatSizeShort(snap.ramFreeBytes)),
            fraction = snap.ramUsedPct / 100f * grow,
            color = pick(Color.rgb(124, 77, 255), Color.rgb(186, 160, 255), p?.tertiary),
            icon = WidgetCanvasUtils.PATH_CPU_CHIP,
        )
        val storage = Metric(
            label = context.getString(R.string.vitals_label_storage),
            value = "${snap.storageUsedPct}%",
            ring = "${snap.storageUsedPct}%",
            sub = context.getString(R.string.vitals_free, BoostController.formatSizeShort(snap.storageFreeBytes)),
            fraction = snap.storageUsedPct / 100f * grow,
            color = pick(Color.rgb(30, 136, 229), Color.rgb(128, 196, 255), p?.secondary),
            icon = WidgetCanvasUtils.PATH_STORAGE,
        )
        val heatC = snap.socTempC ?: snap.batteryTempC
        val heatShort = if (f) "${(heatC * 9f / 5f + 32f).roundToInt()}°" else "${heatC.roundToInt()}°"
        val cpu = Metric(
            label = context.getString(R.string.vitals_label_cpu),
            value = VitalsController.formatTemp(heatC, f),
            ring = heatShort,
            sub = if (snap.cpuMaxMhz > 0) {
                String.format(Locale.US, "%.1f GHz · %s", snap.cpuMaxMhz / 1000f, snap.thermalLabel)
            } else {
                snap.thermalLabel
            },
            fraction = ((heatC - 20f) / 70f).coerceIn(0.02f, 1f) * grow,
            color = pick(Color.rgb(245, 124, 0), Color.rgb(255, 178, 102), p?.primary),
            icon = WidgetCanvasUtils.PATH_THERMOSTAT,
        )
        val list = buildList {
            if (WidgetPrefs.isVitalsShowBattery(context)) add(battery)
            if (WidgetPrefs.isVitalsShowRam(context)) add(ram)
            if (WidgetPrefs.isVitalsShowStorage(context)) add(storage)
            if (WidgetPrefs.isVitalsShowCpu(context)) add(cpu)
        }.ifEmpty { listOf(battery) }
        return list.first() to list.drop(1)
    }

    private fun resolveInk(
        style: WidgetThemeStyle,
        s: WidgetCanvasUtils.SurfaceColors,
        snap: VitalsController.VitalsSnapshot,
    ): Ink {
        val p = s.palette
        val dark = if (s.isTranslucent) !s.textOnLight else s.isDark
        if (s.isTranslucent) {
            return Ink(
                base = Color.TRANSPARENT,
                hero = s.surfaceVariant,
                heroInk = s.primaryText,
                heroSub = s.secondaryText,
                heroTrack = ColorUtils.setAlphaComponent(s.primaryText, 46),
                ink = s.primaryText,
                sub = s.secondaryText,
                track = ColorUtils.setAlphaComponent(s.primaryText, 40),
            )
        }
        if (p != null) {
            return Ink(
                base = p.surfaceContainer,
                hero = p.primaryContainer,
                heroInk = p.onPrimaryContainer,
                heroSub = ColorUtils.setAlphaComponent(p.onPrimaryContainer, 200),
                heroTrack = ColorUtils.setAlphaComponent(p.onPrimaryContainer, 46),
                ink = p.onSurface,
                sub = p.onSurfaceVariant,
                track = ColorUtils.setAlphaComponent(p.onSurfaceVariant, 44),
            )
        }
        if (style == WidgetThemeStyle.MONOCHROME) {
            return Ink(
                base = s.surface,
                hero = ColorUtils.blendARGB(s.surface, s.primaryText, if (dark) 0.10f else 0.06f),
                heroInk = s.primaryText,
                heroSub = s.secondaryText,
                heroTrack = ColorUtils.setAlphaComponent(s.primaryText, 40),
                ink = s.primaryText,
                sub = s.secondaryText,
                track = ColorUtils.setAlphaComponent(s.primaryText, 36),
            )
        }
        // Classic: the hero block takes the battery's state colour.
        val pct = snap.batteryPct
        val heroTint = when {
            snap.isCharging || pct >= 50 -> if (dark) Color.rgb(18, 48, 30) else Color.rgb(222, 245, 228)
            pct >= 20 -> if (dark) Color.rgb(56, 40, 10) else Color.rgb(255, 240, 210)
            else -> if (dark) Color.rgb(62, 20, 18) else Color.rgb(255, 226, 222)
        }
        val heroInk = if (dark) Color.rgb(236, 240, 236) else Color.rgb(20, 28, 22)
        return Ink(
            base = s.surface,
            hero = heroTint,
            heroInk = heroInk,
            heroSub = ColorUtils.setAlphaComponent(heroInk, 200),
            heroTrack = ColorUtils.setAlphaComponent(heroInk, 40),
            ink = s.primaryText,
            sub = s.secondaryText,
            track = ColorUtils.setAlphaComponent(s.primaryText, if (dark) 46 else 30),
        )
    }

    private fun drawBase(
        canvas: Canvas,
        rect: RectF,
        corner: Float,
        ink: Ink,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        scratch: WidgetCanvasUtils.RenderScratch,
    ) {
        if (surface.isTranslucent) {
            WidgetCanvasUtils.drawRoundedSurface(canvas, rect, corner, surface, d, scratch)
            return
        }
        scratch.fillPaint.shader = null
        scratch.fillPaint.color = ink.base
        canvas.drawRoundRect(rect, corner, corner, scratch.fillPaint)
    }

    private fun textPaint(
        context: Context,
        weight: Int,
        size: Float,
        color: Int,
        surface: WidgetCanvasUtils.SurfaceColors,
        d: Float,
        align: Paint.Align = Paint.Align.LEFT,
    ): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = WidgetCanvasUtils.flex(context)
        fontVariationSettings = WidgetCanvasUtils.flexAxes(weight)
        fontFeatureSettings = "tnum"
        textSize = size
        this.color = color
        textAlign = align
        if (surface.isTranslucent) WidgetCanvasUtils.applyReadableTextStyle(this, surface, d)
    }
}
