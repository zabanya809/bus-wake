package tw.buswake

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object C {
    const val ACC = 0xFF1590A3.toInt()
    const val ACC2 = 0xFF2F6FD6.toInt()
    const val HOT = 0xFFFF4D3D.toInt()
    const val HOT2 = 0xFFB3170C.toInt()
    const val BG = 0xFFEEF4F6.toInt()
    const val CARD = 0xFFFFFFFF.toInt()
    const val INK = 0xFF0C1418.toInt()
    const val MUTE = 0xFF4D6169.toInt()
    const val LINE = 0xFFCFDDE2.toInt()
    const val SEL = 0xFFCDE9EE.toInt()
}

const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.label(s: String, size: Float = 16f, color: Int = C.INK, bold: Boolean = false) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

fun Context.round(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

fun Context.btn(s: String, bg: Int = C.BG, fg: Int = C.INK, size: Float = 16f) = Button(this).apply {
    text = s
    isAllCaps = false
    textSize = size
    setTextColor(fg)
    typeface = Typeface.DEFAULT_BOLD
    background = round(bg, 10, if (bg == C.BG) C.LINE else null)
    minHeight = dp(48)
    stateListAnimator = null
    setPadding(dp(12), dp(8), dp(12), dp(8))
}

fun Context.link(s: String) = label(s, 15f, C.MUTE).apply {
    paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
    gravity = Gravity.CENTER
    setPadding(dp(8), dp(12), dp(8), dp(12))
    isClickable = true
    isFocusable = true
}

fun Context.card() = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(14), dp(14), dp(14), dp(14))
    background = round(C.CARD, 14, C.LINE)
}

fun lp(w: Int = MATCH, h: Int = WRAP, weight: Float = 0f, top: Int = 0, start: Int = 0, end: Int = 0) =
    LinearLayout.LayoutParams(w, h, weight).apply {
        topMargin = top
        marginStart = start
        marginEnd = end
    }
