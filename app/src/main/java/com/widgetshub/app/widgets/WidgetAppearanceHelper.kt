package com.widgetshub.app.widgets

import android.app.Activity
import android.widget.TextView
import com.widgetshub.app.R
import com.widgetshub.app.prefs.WidgetPrefs
import com.widgetshub.app.widgets.boost.BaseBoostWidgetProvider
import com.widgetshub.app.widgets.clock.ClockWidgetProvider
import com.widgetshub.app.widgets.focus.BaseFocusTimerWidgetProvider
import com.widgetshub.app.widgets.ringer.BaseRingerModeWidgetProvider
import com.widgetshub.app.widgets.toggles.BaseQuickTogglesWidgetProvider
import com.widgetshub.app.widgets.vitals.BaseVitalsWidgetProvider
import com.widgetshub.app.widgets.weather.WeatherWidgetUpdater
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/**
 * Reusable Material 3 Expressive binder for surface style (Default / Translucent / Liquid Glass),
 * opacity slider + quick presets, dynamic text contrast override, and per-widget vs all-widgets sync.
 */
object WidgetAppearanceHelper {

    data class Binding(
        val appWidgetId: Int,
        val defaultStyle: WidgetThemeStyle,
        val rgSurface: MaterialButtonToggleGroup,
        val sliderOpacity: Slider,
        val tvOpacityPct: TextView,
        val rgContrast: MaterialButtonToggleGroup,
        val switchApplyAll: MaterialSwitch,
        var isProgrammaticChange: Boolean = false,
    )

    fun bind(activity: Activity, appWidgetId: Int): Binding {
        val defaultStyle = WidgetPrefs.resolveWidgetThemeStyle(activity, appWidgetId)
        val rawMode = WidgetPrefs.getRawSurfaceModeOverride(activity, appWidgetId)
        val effectiveMode = WidgetPrefs.getEffectiveSurfaceMode(activity, appWidgetId, defaultStyle)
        val initialOpacity = WidgetPrefs.getSurfaceOpacityPct(activity, appWidgetId, effectiveMode)
        val contrastMode = WidgetPrefs.getTextContrastMode(activity, appWidgetId)

        val rgSurface = activity.findViewById<MaterialButtonToggleGroup>(R.id.rg_surface_style)
        val slider = activity.findViewById<Slider>(R.id.slider_surface_opacity)
        val tvPct = activity.findViewById<TextView>(R.id.tv_surface_opacity_pct)
        val rgContrast = activity.findViewById<MaterialButtonToggleGroup>(R.id.rg_text_contrast)
        val switchAll = activity.findViewById<MaterialSwitch>(R.id.switch_apply_all_appearance)

        val binding = Binding(
            appWidgetId = appWidgetId,
            defaultStyle = defaultStyle,
            rgSurface = rgSurface,
            sliderOpacity = slider,
            tvOpacityPct = tvPct,
            rgContrast = rgContrast,
            switchApplyAll = switchAll,
        )

        binding.isProgrammaticChange = true
        when (rawMode) {
            WidgetPrefs.SURFACE_MODE_TRANSLUCENT -> rgSurface.check(R.id.rb_surface_translucent)
            WidgetPrefs.SURFACE_MODE_LIQUID_GLASS -> rgSurface.check(R.id.rb_surface_liquid_glass)
            WidgetPrefs.SURFACE_MODE_SOLID -> {
                if (defaultStyle == WidgetThemeStyle.LIQUID_GLASS) {
                    rgSurface.check(R.id.rb_surface_translucent)
                } else {
                    rgSurface.check(R.id.rb_surface_default)
                }
            }
            else -> rgSurface.check(R.id.rb_surface_default)
        }
        slider.value = initialOpacity.toFloat()
        tvPct.text = activity.getString(R.string.surface_opacity_value_pct, initialOpacity)

        when (contrastMode) {
            WidgetPrefs.TEXT_CONTRAST_LIGHT -> rgContrast.check(R.id.rb_contrast_light)
            WidgetPrefs.TEXT_CONTRAST_DARK -> rgContrast.check(R.id.rb_contrast_dark)
            else -> rgContrast.check(R.id.rb_contrast_auto)
        }
        switchAll.isChecked = appWidgetId <= 0
        binding.isProgrammaticChange = false

        rgSurface.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || binding.isProgrammaticChange) return@addOnButtonCheckedListener
            val targetEffective = when (checkedId) {
                R.id.rb_surface_translucent -> WidgetPrefs.SURFACE_MODE_TRANSLUCENT
                R.id.rb_surface_liquid_glass -> WidgetPrefs.SURFACE_MODE_LIQUID_GLASS
                else -> if (defaultStyle == WidgetThemeStyle.LIQUID_GLASS) {
                    WidgetPrefs.SURFACE_MODE_LIQUID_GLASS
                } else {
                    WidgetPrefs.SURFACE_MODE_SOLID
                }
            }
            val presetPct = WidgetPrefs.getDefaultOpacityPct(targetEffective)
            binding.isProgrammaticChange = true
            slider.value = presetPct.toFloat()
            tvPct.text = activity.getString(R.string.surface_opacity_value_pct, presetPct)
            binding.isProgrammaticChange = false
        }

        slider.addOnChangeListener { _, value, fromUser ->
            val pct = value.roundToInt().coerceIn(0, 100)
            tvPct.text = activity.getString(R.string.surface_opacity_value_pct, pct)
            if (fromUser && !binding.isProgrammaticChange &&
                rgSurface.checkedButtonId == R.id.rb_surface_default &&
                defaultStyle != WidgetThemeStyle.LIQUID_GLASS &&
                pct < 100
            ) {
                binding.isProgrammaticChange = true
                rgSurface.check(R.id.rb_surface_translucent)
                binding.isProgrammaticChange = false
            }
        }

        fun applyQuickPreset(pct: Int, solidPreset: Boolean = false) {
            binding.isProgrammaticChange = true
            if (solidPreset) {
                if (defaultStyle == WidgetThemeStyle.LIQUID_GLASS) {
                    rgSurface.check(R.id.rb_surface_translucent)
                } else {
                    rgSurface.check(R.id.rb_surface_default)
                }
            } else if (rgSurface.checkedButtonId == R.id.rb_surface_default &&
                defaultStyle != WidgetThemeStyle.LIQUID_GLASS
            ) {
                rgSurface.check(R.id.rb_surface_translucent)
            }
            slider.value = pct.toFloat()
            tvPct.text = activity.getString(R.string.surface_opacity_value_pct, pct)
            binding.isProgrammaticChange = false
        }

        activity.findViewById<MaterialButton>(R.id.btn_preset_clear).setOnClickListener {
            applyQuickPreset(15)
        }
        activity.findViewById<MaterialButton>(R.id.btn_preset_soft).setOnClickListener {
            applyQuickPreset(45)
        }
        activity.findViewById<MaterialButton>(R.id.btn_preset_frost).setOnClickListener {
            applyQuickPreset(72)
        }
        activity.findViewById<MaterialButton>(R.id.btn_preset_solid).setOnClickListener {
            applyQuickPreset(100, solidPreset = true)
        }

        return binding
    }

    fun save(activity: Activity, binding: Binding) {
        val opacityPct = binding.sliderOpacity.value.roundToInt().coerceIn(0, 100)
        val surfaceMode = when (binding.rgSurface.checkedButtonId) {
            R.id.rb_surface_liquid_glass -> WidgetPrefs.SURFACE_MODE_LIQUID_GLASS
            R.id.rb_surface_translucent -> if (opacityPct >= 100) {
                WidgetPrefs.SURFACE_MODE_SOLID
            } else {
                WidgetPrefs.SURFACE_MODE_TRANSLUCENT
            }
            else -> if (binding.defaultStyle != WidgetThemeStyle.LIQUID_GLASS && opacityPct < 100) {
                WidgetPrefs.SURFACE_MODE_TRANSLUCENT
            } else {
                WidgetPrefs.SURFACE_MODE_DEFAULT
            }
        }
        val contrastMode = when (binding.rgContrast.checkedButtonId) {
            R.id.rb_contrast_light -> WidgetPrefs.TEXT_CONTRAST_LIGHT
            R.id.rb_contrast_dark -> WidgetPrefs.TEXT_CONTRAST_DARK
            else -> WidgetPrefs.TEXT_CONTRAST_AUTO
        }
        WidgetPrefs.saveSurfaceAppearance(
            context = activity,
            widgetId = binding.appWidgetId,
            surfaceMode = surfaceMode,
            opacityPct = opacityPct,
            textContrastMode = contrastMode,
            applyToAll = binding.switchApplyAll.isChecked,
        )
    }

    /**
     * Redraws only what a save changed: the edited widget family, or every widget when the
     * look was applied to all widgets or the shared light/dark choice changed.
     */
    fun refreshAfterSave(
        context: android.content.Context,
        binding: Binding,
        themeChanged: Boolean,
        refreshFamily: (android.content.Context) -> Unit,
    ) {
        val app = context.applicationContext
        val everything = themeChanged || binding.switchApplyAll.isChecked
        WidgetRenderExecutor.launchRender {
            if (everything) refreshAllWidgets(app) else refreshFamily(app)
        }
    }

    fun refreshAllWidgets(context: android.content.Context) {
        val app = context.applicationContext
        BaseRingerModeWidgetProvider.updateAllActive(app)
        WeatherWidgetUpdater.renderAllCached(app)
        BaseBoostWidgetProvider.updateAllActive(app)
        BaseVitalsWidgetProvider.updateAllActive(app)
        BaseQuickTogglesWidgetProvider.updateAllActive(app)
        BaseFocusTimerWidgetProvider.updateAllActive(app)
        ClockWidgetProvider.updateAll(app)
    }
}
