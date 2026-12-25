package com.widgetshub.app.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.color.MaterialColors
import com.widgetshub.app.R
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Home list: hero card, then one section per level with its widget cards. */
class CatalogAdapter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onAdd: (WidgetFamily, WidgetVariant) -> Unit,
    private val onSettings: (WidgetFamily) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed interface Row {
        data object Hero : Row
        data class Section(val level: WidgetLevel, val number: Int) : Row
        data class Card(val family: WidgetFamily) : Row
    }

    private val rows: List<Row> = buildList {
        add(Row.Hero)
        WidgetLevel.entries.forEachIndexed { i, level ->
            val families = WidgetCatalog.families.filter { it.level == level }
            if (families.isNotEmpty()) {
                add(Row.Section(level, i + 1))
                families.forEach { add(Row.Card(it)) }
            }
        }
    }

    private val selected = HashMap<FamilyId, Int>()
    private val previews = LruCache<String, WidgetPreviews.Preview>(16)
    private var rootActive = false
    private var placedTotal = 0
    private var generation = 0

    fun updateStatus(root: Boolean, placed: Int) {
        rootActive = root
        placedTotal = placed
        notifyItemChanged(0)
        rows.forEachIndexed { i, row -> if (row is Row.Card) notifyItemChanged(i, PAYLOAD_STATUS) }
    }

    fun invalidatePreviews() {
        generation++
        previews.evictAll()
        rows.forEachIndexed { i, row -> if (row is Row.Card) notifyItemChanged(i) }
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        Row.Hero -> TYPE_HERO
        is Row.Section -> TYPE_SECTION
        is Row.Card -> TYPE_CARD
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HERO -> HeroHolder(inflater.inflate(R.layout.item_catalog_hero, parent, false))
            TYPE_SECTION -> SectionHolder(inflater.inflate(R.layout.item_catalog_section, parent, false))
            else -> CardHolder(inflater.inflate(R.layout.item_catalog_widget, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_STATUS) && holder is CardHolder) {
            holder.bindStatus((rows[position] as Row.Card).family)
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            Row.Hero -> (holder as HeroHolder).bind()
            is Row.Section -> (holder as SectionHolder).bind(row)
            is Row.Card -> (holder as CardHolder).bind(row.family)
        }
    }

    private inner class HeroHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val chipRoot = view.findViewById<TextView>(R.id.hero_chip_root)
        private val chipPlaced = view.findViewById<TextView>(R.id.hero_chip_placed)

        fun bind() {
            chipRoot.setText(if (rootActive) R.string.hero_root_on else R.string.hero_root_off)
            setChipIcon(chipRoot, if (rootActive) R.drawable.ic_ui_check else R.drawable.ic_ui_shield)
            chipPlaced.text = if (placedTotal == 0) {
                context.getString(R.string.hero_placed_none)
            } else {
                context.resources.getQuantityString(R.plurals.hero_placed, placedTotal, placedTotal)
            }
            setChipIcon(chipPlaced, R.drawable.ic_ui_widgets)
        }

        private fun setChipIcon(view: TextView, iconRes: Int) {
            val icon = ContextCompat.getDrawable(view.context, iconRes)?.mutate() ?: return
            icon.setTint(MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary))
            val size = (18 * view.resources.displayMetrics.density).toInt()
            icon.setBounds(0, 0, size, size)
            view.setCompoundDrawablesRelative(icon, null, null, null)
        }
    }

    private inner class SectionHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val badge = view.findViewById<TextView>(R.id.section_badge)
        private val title = view.findViewById<TextView>(R.id.section_title)
        private val blurb = view.findViewById<TextView>(R.id.section_blurb)

        fun bind(row: Row.Section) {
            badge.text = row.number.toString()
            title.setText(row.level.titleRes)
            blurb.setText(row.level.blurbRes)
        }
    }

    private inner class CardHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val stage = view.findViewById<FrameLayout>(R.id.preview_stage)
        private val fallback = view.findViewById<ImageView>(R.id.preview_fallback)
        private val image = view.findViewById<ImageView>(R.id.preview_image)
        private val viewsHost = view.findViewById<FrameLayout>(R.id.preview_views)
        private val size = view.findViewById<TextView>(R.id.preview_size)
        private val title = view.findViewById<TextView>(R.id.widget_title)
        private val placed = view.findViewById<TextView>(R.id.widget_placed)
        private val blurb = view.findViewById<TextView>(R.id.widget_blurb)
        private val rootNote = view.findViewById<TextView>(R.id.widget_root_note)
        private val styles = view.findViewById<MaterialButtonToggleGroup>(R.id.widget_styles)
        private val styleButtons = listOf(R.id.style_0, R.id.style_1, R.id.style_2, R.id.style_3)
            .map { view.findViewById<MaterialButton>(it) }
        private val settings = view.findViewById<MaterialButton>(R.id.widget_settings)
        private val add = view.findViewById<MaterialButton>(R.id.widget_add)
        private var boundKey: String? = null
        private var family: WidgetFamily? = null
        private var binding = false

        init {
            styles.addOnButtonCheckedListener { _, checkedId, isChecked ->
                val fam = family ?: return@addOnButtonCheckedListener
                if (!isChecked || binding) return@addOnButtonCheckedListener
                val index = styleButtons.indexOfFirst { it.id == checkedId }
                if (index >= 0) {
                    selected[fam.id] = index
                    loadPreview(fam)
                }
            }
            add.setOnClickListener {
                val fam = family ?: return@setOnClickListener
                onAdd(fam, fam.variants[selected[fam.id] ?: 0])
            }
            settings.setOnClickListener { family?.let(onSettings) }
            stage.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    MaterialColors.getColor(view, com.google.android.material.R.attr.colorPrimaryContainer),
                    MaterialColors.getColor(view, com.google.android.material.R.attr.colorTertiaryContainer),
                ),
            ).apply { cornerRadius = 22f * view.resources.displayMetrics.density }
            stage.clipToOutline = true
        }

        fun bind(fam: WidgetFamily) {
            binding = true
            family = fam
            title.setText(fam.titleRes)
            blurb.setText(fam.blurbRes)
            size.setText(fam.sizeRes)
            fallback.setImageResource(fam.iconRes)
            rootNote.visibility = if (fam.rootBoosted) View.VISIBLE else View.GONE
            settings.visibility = if (fam.settings != null) View.VISIBLE else View.GONE

            if (fam.variants.size > 1) {
                styles.visibility = View.VISIBLE
                styleButtons.forEachIndexed { i, b ->
                    val variant = fam.variants.getOrNull(i)
                    b.visibility = if (variant != null) View.VISIBLE else View.GONE
                    variant?.style?.let { st -> WidgetCatalog.STYLE_LABELS[st]?.let(b::setText) }
                }
                styles.check(styleButtons[(selected[fam.id] ?: 0).coerceIn(0, fam.variants.lastIndex)].id)
            } else {
                styles.visibility = View.GONE
            }
            binding = false
            bindStatus(fam)
            loadPreview(fam)
        }

        fun bindStatus(fam: WidgetFamily) {
            val count = fam.placedCount(context)
            placed.text = if (count == 0) {
                context.getString(R.string.widget_not_placed)
            } else {
                context.resources.getQuantityString(R.plurals.widget_placed, count, count)
            }
        }

        private fun loadPreview(fam: WidgetFamily) {
            val index = (selected[fam.id] ?: 0).coerceIn(0, fam.variants.lastIndex)
            val style = fam.variants[index].style
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val key = "${fam.id}:$index:$night:$generation"
            boundKey = key
            previews.get(key)?.let {
                show(fam, it)
                return
            }
            image.visibility = View.GONE
            viewsHost.visibility = View.GONE
            fallback.visibility = View.VISIBLE
            val appContext = context.applicationContext
            scope.launch {
                val preview = withContext(Dispatchers.Default) { WidgetPreviews.render(appContext, fam, style) }
                    ?: return@launch
                previews.put(key, preview)
                if (boundKey == key) show(fam, preview)
            }
        }

        private fun show(fam: WidgetFamily, preview: WidgetPreviews.Preview) {
            val dm = context.resources.displayMetrics
            val stageW = (if (stage.width > 0) stage.width else dm.widthPixels - (52 * dm.density).toInt()) - 24 * dm.density
            val stageH = (196 - 24) * dm.density
            val wantW = fam.previewWidthDp * dm.density
            val wantH = fam.previewHeightDp * dm.density
            val scale = min(1f, min(stageW / wantW, stageH / wantH))
            val lp = FrameLayout.LayoutParams((wantW * scale).toInt(), (wantH * scale).toInt(), android.view.Gravity.CENTER)
            fallback.visibility = View.GONE
            when (preview) {
                is WidgetPreviews.Preview.Image -> {
                    viewsHost.visibility = View.GONE
                    image.layoutParams = lp
                    image.setImageBitmap(preview.bitmap)
                    image.contentDescription = context.getString(R.string.preview_desc, context.getString(fam.titleRes))
                    image.visibility = View.VISIBLE
                }
                is WidgetPreviews.Preview.Views -> {
                    image.visibility = View.GONE
                    viewsHost.removeAllViews()
                    // Plain app context: an activity's AppCompat inflater swaps in views that
                    // RemoteViews refuses (that left the clock previews empty).
                    val applied = runCatching { preview.views.apply(context.applicationContext, viewsHost) }.getOrNull()
                    if (applied == null) {
                        fallback.visibility = View.VISIBLE
                        return
                    }
                    viewsHost.layoutParams = lp
                    viewsHost.addView(applied, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                    viewsHost.visibility = View.VISIBLE
                }
            }
        }
    }

    companion object {
        private const val TYPE_HERO = 0
        private const val TYPE_SECTION = 1
        private const val TYPE_CARD = 2
        private const val PAYLOAD_STATUS = "status"
    }
}
