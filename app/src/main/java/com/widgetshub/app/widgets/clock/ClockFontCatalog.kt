package com.widgetshub.app.widgets.clock

import android.content.Context
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.widgetshub.app.R

/** Curated font styles for the Digital Clock widget (including JetBrains Mono). */
object ClockFontCatalog {

    enum class ClockFont(
        val id: Int,
        val title: String,
        val styleTag: String,
        val fontRes: Int,
        val isVariable: Boolean,
    ) {
        GOOGLE_SANS(0, "Sans Modern", "Clean Pixel Flex", R.font.googlesansflex_variable, true),
        JETBRAINS_MONO(1, "JetBrains Mono", "Developer Monospace", R.font.jetbrains_mono, true),
        OUTFIT(2, "Minimal Neo", "Geometric Sans", R.font.outfit_variable, true),
        INSTRUMENT_SERIF(3, "Editorial Serif", "Magazine Fashion", R.font.instrument_serif, false),
        DM_SERIF(4, "Luxury Serif", "High-Contrast Roman", R.font.dm_serif_display, false),
        BEBAS_NEUE(5, "Poster Condensed", "Architectural Tall", R.font.bebas_neue, false),
        SYNE(6, "Sculptural Wide", "Avant-Garde Display", R.font.syne_variable, true),
        SPACE_MONO(7, "Retro Mono", "Swiss Brutalist", R.font.space_mono_bold, false),
        AUDIOWIDE(8, "Cyber Tech", "Futuristic Display", R.font.audiowide_regular, false),
        PACIFICO(9, "Brush Script", "Retro Signature", R.font.pacifico_regular, false),
        CAVEAT(10, "Handwritten Ink", "Casual Script", R.font.caveat_variable, true),
        ;

        companion object {
            fun fromId(id: Int): ClockFont = entries.firstOrNull { it.id == id } ?: GOOGLE_SANS
        }
    }

    fun loadTypeface(context: Context, font: ClockFont): Typeface {
        return runCatching {
            ResourcesCompat.getFont(context, font.fontRes)
        }.getOrNull() ?: Typeface.DEFAULT
    }
}
