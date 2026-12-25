package com.widgetshub.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.widgetshub.app.ui.FamilyId
import com.widgetshub.app.ui.WidgetCatalog
import com.widgetshub.app.ui.WidgetPreviews
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every widget (all styles, several sizes, light and dark) and the app screens to PNG
 * files in build/screenshots, so the design can be reviewed from CI artifacts without a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class RenderShotsTest {

    private val out = File("build/screenshots").apply { mkdirs() }
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val sizes: Map<FamilyId, List<Pair<String, Pair<Float, Float>>>> = mapOf(
        FamilyId.CLOCK to listOf("4x2" to (300f to 120f), "4x1" to (300f to 60f)),
        FamilyId.ANALOG to listOf("2x2" to (150f to 150f)),
        FamilyId.WEATHER to listOf("2x1" to (170f to 64f)),
        FamilyId.RINGER to listOf("2x1" to (170f to 64f)),
        FamilyId.TOGGLES to listOf("3x1" to (230f to 64f)),
        FamilyId.FOCUS to listOf("2x1" to (170f to 64f), "2x2" to (176f to 176f), "4x2" to (330f to 176f)),
        FamilyId.FORECAST to listOf("2x2" to (176f to 176f), "4x2" to (330f to 176f), "4x3" to (330f to 260f), "2x3" to (176f to 260f)),
        FamilyId.VITALS to listOf("2x1" to (170f to 64f), "4x1" to (330f to 64f), "2x2" to (176f to 176f), "4x2" to (330f to 176f), "2x3" to (176f to 260f)),
        FamilyId.BOOST to listOf("2x1" to (170f to 64f), "2x2" to (176f to 176f)),
    )

    private val sampleVitals = com.widgetshub.app.widgets.vitals.VitalsController.VitalsSnapshot(
        batteryPct = 82, isCharging = true, batteryTempC = 31.2f, batteryWatts = 18.4f, currentMa = 1650,
        thermalLabel = "Cool", socTempC = 41.5f, cpuMaxMhz = 1804, ramUsedPct = 62,
        ramFreeBytes = 3_100_000_000L, storageUsedPct = 48, storageFreeBytes = 61_000_000_000L, hasRootTelemetry = true,
    )

    @Test
    fun widgetsLight() = renderAll("light")

    /** Focus in other states: running part-way through round 2, and a short break. */
    @Test
    fun focusStates() {
        val d = ctx.resources.displayMetrics.density
        val total = 25L * 60_000L
        val states = listOf(
            "running" to com.widgetshub.app.widgets.focus.FocusTimerController.FocusState(
                running = true, endElapsedMs = 0L, remainingMs = (total * 0.6f).toLong(), totalMs = total,
                phase = 0, cyclePos = 1, rounds = 4, todayCount = 1, todayFocusMs = total, presetMinutes = 25,
            ),
            "break" to com.widgetshub.app.widgets.focus.FocusTimerController.FocusState(
                running = false, endElapsedMs = 0L, remainingMs = 3L * 60_000L, totalMs = 5L * 60_000L,
                phase = 1, cyclePos = 2, rounds = 4, todayCount = 2, todayFocusMs = 2 * total, presetMinutes = 5,
            ),
        )
        val family = WidgetCatalog.families.first { it.id == FamilyId.FOCUS }
        states.forEach { (name, st) ->
            listOf("2x1" to (170f to 64f), "2x2" to (176f to 176f)).forEach { (label, size) ->
                val (wDp, hDp) = size
                val cellW = (wDp * d).toInt()
                val cellH = (hDp * d).toInt()
                val gap = (12 * d).toInt()
                val sheet = Bitmap.createBitmap(gap + 4 * (cellW + gap), cellH + gap * 2, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(sheet)
                drawWallpaper(canvas, sheet.width, sheet.height, false)
                family.variants.forEachIndexed { i, v ->
                    val bmp = com.widgetshub.app.widgets.focus.FocusTimerRenderer.render(ctx, v.style!!, -1, st, wDp, hDp, drawLiveDigits = true).bitmap
                    val left = gap + i * (cellW + gap)
                    canvas.drawBitmap(bmp, null, android.graphics.Rect(left, gap, left + cellW, gap + cellH), Paint(Paint.FILTER_BITMAP_FLAG))
                }
                save(sheet, "w_focus_${label}_$name")
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    fun appOnboarding() {
        val activity = Robolectric.buildActivity(com.widgetshub.app.ui.OnboardingActivity::class.java).setup().get()
        settle()
        capture(activity.window.decorView, "app_onboarding_1")
        activity.findViewById<View>(com.widgetshub.app.R.id.onb_next).performClick()
        settle()
        Thread.sleep(400)
        settle()
        capture(activity.window.decorView, "app_onboarding_2")
    }

    @Test
    @Config(qualifiers = "w411dp-h2200dp-xxhdpi")
    fun appAbout() {
        val activity = Robolectric.buildActivity(com.widgetshub.app.ui.AboutActivity::class.java).setup().get()
        settle()
        capture(activity.window.decorView, "app_about")
    }

    @Test
    fun widgetsDark() {
        RuntimeEnvironment.setQualifiers("+night")
        renderAll("dark")
    }

    @Test
    @Config(qualifiers = "w411dp-h3600dp-xxhdpi")
    fun appHome() {
        val activity = Robolectric.buildActivity(com.widgetshub.app.ui.MainActivity::class.java).setup().get()
        settle()
        Thread.sleep(1500)
        settle()
        capture(activity.window.decorView, "app_home")
    }

    @Test
    @Config(qualifiers = "w411dp-h1800dp-xxhdpi")
    fun appSettings() {
        val activity = Robolectric.buildActivity(com.widgetshub.app.ui.SettingsActivity::class.java).setup().get()
        settle()
        capture(activity.window.decorView, "app_settings")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun sheetFocus() {
        val activity = Robolectric.buildActivity(com.widgetshub.app.widgets.focus.FocusConfigActivity::class.java).setup().get()
        settle()
        Thread.sleep(500)
        settle()
        capture(activity.window.decorView, "sheet_focus")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun sheetWeather() {
        val activity = Robolectric.buildActivity(com.widgetshub.app.widgets.weather.WeatherConfigActivity::class.java).setup().get()
        settle()
        Thread.sleep(500)
        settle()
        capture(activity.window.decorView, "sheet_weather")
    }

    /** The launcher icon in round, squircle and themed (monochrome) form, plus a 512px store icon. */
    @Test
    fun launcherIcon() {
        val res = ctx.resources
        val adaptive = androidx.core.content.res.ResourcesCompat.getDrawable(res, com.widgetshub.app.R.mipmap.ic_launcher, ctx.theme)
            as android.graphics.drawable.AdaptiveIconDrawable
        val size = 432
        val sheet = Bitmap.createBitmap(size * 4 + 50, size + 20, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(24, 24, 28))
        fun layer(i: Int, mask: Path?, d: android.graphics.drawable.Drawable?) {
            canvas.save()
            canvas.translate(10f + i * (size + 10f), 10f)
            if (mask != null) canvas.clipPath(mask)
            d?.setBounds(-size / 4 * 0 - (size * 18 / 108), -(size * 18 / 108), size + size * 18 / 108, size + size * 18 / 108)
            d?.draw(canvas)
            canvas.restore()
        }
        val circle = Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }
        val squircle = Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.30f, size * 0.30f, Path.Direction.CW) }
        listOf(circle, squircle).forEachIndexed { i, m ->
            layer(i, m, adaptive.background.constantState?.newDrawable()?.mutate())
            layer(i, m, adaptive.foreground.constantState?.newDrawable()?.mutate())
        }
        // Themed icon: monochrome layer tinted on a tonal circle.
        canvas.save()
        canvas.translate(10f + 2 * (size + 10f), 10f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(74, 68, 120) }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, p)
        canvas.clipPath(circle)
        adaptive.monochrome?.mutate()?.let {
            it.setTint(Color.rgb(226, 220, 255))
            it.setBounds(-(size * 18 / 108), -(size * 18 / 108), size + size * 18 / 108, size + size * 18 / 108)
            it.draw(canvas)
        }
        canvas.restore()
        // Full-bleed 512px store icon (rounded square), no mask scaling tricks.
        val store = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val sc = Canvas(store)
        sc.clipPath(Path().apply { addRoundRect(0f, 0f, 512f, 512f, 512f * 0.22f, 512f * 0.22f, Path.Direction.CW) })
        listOf(adaptive.background, adaptive.foreground).forEach { l ->
            val dd = l.constantState?.newDrawable()?.mutate() ?: return@forEach
            dd.setBounds(-(512 * 18 / 108), -(512 * 18 / 108), 512 + 512 * 18 / 108, 512 + 512 * 18 / 108)
            dd.draw(sc)
        }
        save(store, "icon_store_512")
        // Small size check (48 dp-ish) beside the large ones.
        val small = Bitmap.createScaledBitmap(store, 96, 96, true)
        canvas.drawBitmap(small, 10f + 3 * (size + 10f) + 40f, 10f + 40f, null)
        save(sheet, "icon_preview")
    }

    private fun settle() {
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
    }

    private fun renderAll(mode: String) {
        val d = ctx.resources.displayMetrics.density
        WidgetCatalog.families.forEach { family ->
            sizes[family.id].orEmpty().forEach { (label, size) ->
                val (wDp, hDp) = size
                val cellW = (wDp * d).toInt()
                val cellH = (hDp * d).toInt()
                val gap = (12 * d).toInt()
                val n = family.variants.size
                val sheet = Bitmap.createBitmap(gap + n * (cellW + gap), cellH + gap * 2, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(sheet)
                drawWallpaper(canvas, sheet.width, sheet.height, mode == "dark")
                family.variants.forEachIndexed { i, variant ->
                    val left = gap + i * (cellW + gap)
                    val preview = if (family.id == FamilyId.VITALS) {
                        WidgetPreviews.Preview.Image(
                            com.widgetshub.app.widgets.vitals.VitalsRenderer.render(ctx, variant.style!!, -1, wDp, hDp, snapshot = sampleVitals),
                        )
                    } else {
                        WidgetPreviews.render(ctx, family, variant.style, wDp, hDp)
                    }
                    val bmp = when (preview) {
                        is WidgetPreviews.Preview.Image -> preview.bitmap
                        is WidgetPreviews.Preview.Views -> {
                            val host = FrameLayout(ctx)
                            val v = preview.views.apply(ctx, host)
                            toBitmap(v, cellW, cellH)
                        }
                        null -> null
                    }
                    if (bmp != null) {
                        val dst = android.graphics.Rect(left, gap, left + cellW, gap + cellH)
                        canvas.drawBitmap(bmp, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                    } else {
                        canvas.drawRect(left.toFloat(), gap.toFloat(), (left + cellW).toFloat(), (gap + cellH).toFloat(), Paint().apply { color = Color.RED })
                    }
                }
                save(sheet, "w_${family.id.name.lowercase()}_${label}_$mode")
            }
        }
    }

    private fun drawWallpaper(canvas: Canvas, w: Int, h: Int, dark: Boolean) {
        val p = Paint()
        p.shader = if (dark) {
            LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(28, 32, 58), Color.rgb(70, 38, 66), Shader.TileMode.CLAMP)
        } else {
            LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), Color.rgb(146, 196, 230), Color.rgb(242, 190, 160), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    }

    private fun toBitmap(v: View, w: Int, h: Int): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        return bmp
    }

    private fun capture(v: View, name: String) {
        val w = v.width.takeIf { it > 0 } ?: ctx.resources.displayMetrics.widthPixels
        val h = v.height.takeIf { it > 0 } ?: ctx.resources.displayMetrics.heightPixels
        val bmp = toBitmap(v, w, h)
        save(scaleDown(bmp), name)
    }

    private fun scaleDown(bmp: Bitmap): Bitmap {
        val maxW = 720
        if (bmp.width <= maxW) return bmp
        val s = maxW.toFloat() / bmp.width
        return Bitmap.createScaledBitmap(bmp, maxW, (bmp.height * s).toInt(), true)
    }

    private fun save(bmp: Bitmap, name: String) {
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
