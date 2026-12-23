package id.klikotomatis

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Komponen tampilan kecil yang dipakai bersama oleh layar utama, layar uji, dan panel melayang. */
class Ui(val context: Context) {
    fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).roundToInt()
    fun color(id: Int): Int = context.getColor(id)

    fun rounded(fill: Int, radius: Int, stroke: Int? = null): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun pressable(shape: Drawable, ripple: Int) = RippleDrawable(ColorStateList.valueOf(ripple), shape, null)

    fun column(padding: Int = 0): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        dp(padding).let { setPadding(it, it, it, it) }
    }

    fun row(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun text(value: CharSequence, size: Float = 15f, color: Int = color(R.color.ink), bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    /** Angka dengan lebar tetap, supaya jam yang berdetak tidak bergoyang. */
    fun digits(value: CharSequence, size: Float, color: Int = color(R.color.ink)) = text(value, size, color, bold = true).apply {
        fontFeatureSettings = "tnum"
    }

    fun button(label: String, primary: Boolean = false, onClick: () -> Unit): Button = Button(
        context, null, 0, android.R.style.Widget_Material_Button_Borderless,
    ).apply {
        text = label
        isAllCaps = false
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minHeight = dp(48)
        minimumHeight = dp(48)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(16), dp(8), dp(16), dp(8))
        setTextColor(color(if (primary) R.color.on_accent else R.color.ink))
        background = pressable(
            if (primary) rounded(color(R.color.accent), 12) else rounded(color(R.color.surface), 12, color(R.color.line)),
            if (primary) 0x33FFFFFF else 0x22808080,
        )
        setOnClickListener { onClick() }
    }

    fun chip(label: String, onClick: () -> Unit): TextView = text(label, 14f, bold = true).apply {
        gravity = Gravity.CENTER
        minHeight = dp(44)
        setPadding(dp(6), 0, dp(6), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        styleChip(this, false)
    }

    fun styleChip(view: TextView, selected: Boolean) {
        view.isSelected = selected
        view.setTextColor(color(if (selected) R.color.accent else R.color.ink))
        view.background = pressable(
            if (selected) rounded(color(R.color.accent_soft), 10, color(R.color.accent)) else rounded(color(R.color.field), 10),
            0x22808080,
        )
    }

    fun space(height: Int): View = View(context).apply { layoutParams = LinearLayout.LayoutParams(1, dp(height)) }

    fun divider(): View = View(context).apply {
        setBackgroundColor(color(R.color.line))
        layoutParams = LinearLayout.LayoutParams(MATCH, 1).apply { setMargins(0, dp(14), 0, dp(14)) }
    }
}

fun weight(w: Float = 1f, height: Int = WRAP) = LinearLayout.LayoutParams(0, height, w)
fun full(height: Int = WRAP) = LinearLayout.LayoutParams(MATCH, height)
