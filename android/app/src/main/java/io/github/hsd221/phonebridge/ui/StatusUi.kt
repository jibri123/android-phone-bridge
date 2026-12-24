package io.github.hsd221.phonebridge.ui

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.hsd221.phonebridge.R

/** A state is always shown as words on a coloured label, never by colour alone. */
enum class Tone { OK, WARN, OFF, DANGER }

fun BridgeUi.toneColor(tone: Tone) = when (tone) { Tone.OK -> success; Tone.WARN -> warning; Tone.OFF -> secondary; Tone.DANGER -> danger }
fun BridgeUi.pill() = text("", 13f, true).apply {
    gravity = Gravity.CENTER; setPadding(dp(11), dp(6), dp(11), dp(6)); maxWidth = dp(150)
}
fun BridgeUi.bindPill(view: TextView, value: String, tone: Tone) {
    if (view.text.toString() == value && view.tag == tone) return
    val color = toneColor(tone)
    view.text = value; view.tag = tone; view.setTextColor(color)
    view.background = shape((color and 0x00FFFFFF) or 0x26000000, 14)
}

/** One line: what it is, its current state, and where to change it. */
@SuppressLint("ViewConstructor")
class StatusRow internal constructor(private val ui: BridgeUi, private val title: String, icon: Drawable?, action: () -> Unit) : LinearLayout(ui.context) {
    val detail = ui.text("", 13f, tint = ui.secondary).apply { visibility = View.GONE }
    private val state = ui.pill()
    init {
        orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = ui.dp(62)
        setPadding(0, ui.dp(10), 0, ui.dp(10))
        icon?.let { drawable ->
            addView(ImageView(context).apply { setImageDrawable(drawable); importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO },
                LayoutParams(ui.dp(38), ui.dp(38)).apply { marginEnd = ui.dp(12) })
        }
        addView(ui.column().apply {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(ui.text(title, 16f, true)); addView(detail, ui.gap(top = 4))
        }, LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(10) })
        addView(state.apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(-2, -2))
        addView(ui.text("›", 22f, tint = ui.secondary).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(-2, -2).apply { marginStart = ui.dp(8) })
        isFocusable = true; contentDescription = title
        background = RippleDrawable(ColorStateList.valueOf(if (ui.dark) 0x22FFFFFF else 0x16000000), null, ui.shape(Color.WHITE, 12))
        setOnClickListener { action() }
    }
    fun bind(value: String, tone: Tone, note: String? = null) {
        ui.bindPill(state, value, tone)
        if (detail.text.toString() != note.orEmpty()) detail.text = note.orEmpty()
        detail.visibility = if (note.isNullOrBlank()) View.GONE else View.VISIBLE
        contentDescription = listOfNotNull(title, value, note).joinToString("。")
    }
}

/** Closed by default, so a page reads as a short list; the label still says what is inside. */
@SuppressLint("ViewConstructor")
class Group internal constructor(private val ui: BridgeUi, private val title: String, private val key: String, private val open: MutableSet<String>) : LinearLayout(ui.context) {
    val body = ui.column()
    private val state = ui.pill().apply { visibility = View.GONE; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val arrow = ui.text("", 15f, true, ui.accent).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val header = ui.row().apply {
        minimumHeight = ui.dp(60); isFocusable = true
        addView(ui.text(title, 16f, true).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }, LayoutParams(0, -2, 1f).apply { marginEnd = ui.dp(10) })
        addView(state, LayoutParams(-2, -2)); addView(arrow, LayoutParams(-2, -2).apply { marginStart = ui.dp(12) })
        background = RippleDrawable(ColorStateList.valueOf(if (ui.dark) 0x22FFFFFF else 0x16000000), null, ui.shape(Color.WHITE, 12))
        setOnClickListener { if (!open.remove(key)) open.add(key); show() }
    }
    init { orientation = VERTICAL; addView(header, LayoutParams(-1, -2)); addView(body, LayoutParams(-1, -2)); show() }
    private fun show() {
        val expanded = key in open
        body.visibility = if (expanded) View.VISIBLE else View.GONE
        arrow.setText(if (expanded) R.string.group_close else R.string.group_open)
        describe()
    }
    private fun describe() { header.contentDescription = listOf(title, state.text, arrow.text).filter { it.isNotBlank() }.joinToString("。") }
    fun bind(value: String, tone: Tone) { state.visibility = View.VISIBLE; ui.bindPill(state, value, tone); describe() }
}
fun BridgeUi.statusRow(title: String, icon: Drawable? = null, action: () -> Unit) = StatusRow(this, title, icon, action)
