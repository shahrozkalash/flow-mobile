package com.sheroz.flowmobile

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * FlowMobile design system v0.5.0 (see DESIGN.md).
 * Cinematic film-studio identity: dark charcoal surfaces, silver
 * text, electric blue accent only, amber for credits/warnings,
 * red only for STOP/danger, green only for done/alive.
 * Framework views + GradientDrawable + vector icons only.
 */
object Design {
    // Colour tokens
    const val BG = 0xFF0B0D10.toInt()
    const val SURFACE = 0xFF15181D.toInt()
    const val RAISED = 0xFF1D2129.toInt()
    const val STROKE = 0xFF2A2F3A.toInt()
    const val SILVER = 0xFFE8EBF0.toInt()
    const val SILVER_DIM = 0xFF9AA3B2.toInt()
    const val SILVER_FAINT = 0xFF646E7E.toInt()
    const val ACCENT = 0xFF2E7CF6.toInt()
    const val ACCENT_SOFT = 0xFF16345E.toInt()
    const val AMBER = 0xFFF5B544.toInt()
    const val AMBER_SOFT = 0xFF3A2C10.toInt()
    const val RED = 0xFFE5484D.toInt()
    const val RED_SOFT = 0xFF3A1416.toInt()
    const val GREEN = 0xFF3FB68B.toInt()
    const val GREEN_SOFT = 0xFF10302A.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    // Spacing tokens (dp): 4 / 8 / 12 / 16 / 24
    const val SP_XS = 4
    const val SP_S = 8
    const val SP_M = 12
    const val SP_L = 16
    const val SP_XL = 24

    // Radii (dp)
    const val R_CARD = 16
    const val R_HERO = 20
    const val R_INPUT = 12
    const val R_BUTTON = 14

    fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun bg(ctx: Context, fill: Int, radiusDp: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(ctx, 1), stroke)
        }

    fun pillBg(ctx: Context, fill: Int, stroke: Int? = null): GradientDrawable =
        bg(ctx, fill, 999, stroke)

    fun matchWrap(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun wrapWrap(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun topMargin(ctx: Context, lp: LinearLayout.LayoutParams, dpTop: Int):
        LinearLayout.LayoutParams = lp.apply { topMargin = dp(ctx, dpTop) }

    /** Vertical card with surface fill + hairline stroke. */
    fun card(ctx: Context, raised: Boolean = false): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = bg(ctx, if (raised) RAISED else SURFACE,
                if (raised) R_HERO else R_CARD, STROKE)
            val p = dp(ctx, SP_L)
            setPadding(p, p, p, p)
            layoutParams = matchWrap()
        }

    fun text(
        ctx: Context, value: String, sizeSp: Float = 15f,
        color: Int = SILVER, bold: Boolean = false, serif: Boolean = false,
        lineSpacing: Float = 1.3f
    ): TextView = TextView(ctx).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        typeface = when {
            serif && bold -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
            serif -> Typeface.SERIF
            bold -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            else -> Typeface.SANS_SERIF
        }
        setLineSpacing(0f, lineSpacing)
        layoutParams = matchWrap()
    }

    fun display(ctx: Context, value: String): TextView =
        text(ctx, value, 28f, SILVER, bold = true, lineSpacing = 1.12f)

    fun title(ctx: Context, value: String): TextView =
        text(ctx, value, 20f, SILVER, bold = true, lineSpacing = 1.18f)

    fun headline(ctx: Context, value: String): TextView =
        text(ctx, value, 17f, SILVER, bold = true, lineSpacing = 1.22f)

    fun body(ctx: Context, value: String, color: Int = SILVER_DIM): TextView =
        text(ctx, value, 15f, color)

    fun caption(ctx: Context, value: String, color: Int = SILVER_FAINT): TextView =
        text(ctx, value, 12f, color, bold = true).apply {
            letterSpacing = 0.08f
        }

    fun sectionLabel(ctx: Context, value: String): TextView =
        caption(ctx, value.uppercase(), SILVER_FAINT)

    fun spacer(ctx: Context, heightDp: Int): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp))
    }

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(STROKE)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1))
    }

    fun icon(ctx: Context, resId: Int, tint: Int, sizeDp: Int = 24,
             description: String? = null): ImageView = ImageView(ctx).apply {
        setImageResource(resId)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
        contentDescription = description
        importantForAccessibility = if (description == null)
            View.IMPORTANT_FOR_ACCESSIBILITY_NO else View.IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun baseButton(
        ctx: Context, label: String, fill: Int, textColor: Int,
        heightDp: Int, stroke: Int? = null, onClick: () -> Unit
    ): Button = Button(ctx).apply {
        text = label
        textSize = 16f
        setTextColor(textColor)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        isAllCaps = false
        background = bg(ctx, fill, R_BUTTON, stroke)
        minHeight = dp(ctx, heightDp)
        minimumHeight = dp(ctx, heightDp)
        val px = dp(ctx, SP_L)
        setPadding(px, dp(ctx, SP_M), px, dp(ctx, SP_M))
        stateListAnimator = null
        layoutParams = matchWrap()
        setOnClickListener { onClick() }
    }

    /** The one "do this next" action per screen. */
    fun primaryButton(ctx: Context, label: String, onClick: () -> Unit): Button =
        baseButton(ctx, label, ACCENT, WHITE, 56, onClick = onClick)

    fun secondaryButton(ctx: Context, label: String, onClick: () -> Unit): Button =
        baseButton(ctx, label, SURFACE, SILVER, 48, STROKE, onClick)

    /** STOP / danger only. Never used for ordinary actions. */
    fun dangerButton(ctx: Context, label: String, onClick: () -> Unit): Button =
        baseButton(ctx, label, RED, WHITE, 56, onClick = onClick)

    fun chip(ctx: Context, label: String, selected: Boolean = false,
             onClick: () -> Unit): TextView = TextView(ctx).apply {
        text = label
        textSize = 13.5f
        setTextColor(if (selected) WHITE else SILVER)
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        gravity = Gravity.CENTER
        background = pillBg(ctx, if (selected) ACCENT else RAISED,
            if (selected) null else STROKE)
        minHeight = dp(ctx, 48)
        val px = dp(ctx, SP_L)
        setPadding(px, dp(ctx, SP_M), px, dp(ctx, SP_M))
        isClickable = true
        isFocusable = true
        layoutParams = wrapWrap()
        contentDescription = label
        setOnClickListener { onClick() }
    }

    /** Small state label: coloured dot is part of the text so state
     *  is never colour alone. */
    fun statusPill(ctx: Context, label: String, color: Int, softFill: Int): TextView =
        TextView(ctx).apply {
            text = "●  $label"
            textSize = 12.5f
            setTextColor(color)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            // v0.6.4: hero "50 credits" chip wrapped "credit s";
            // pills never wrap — the row scrolls instead.
            setSingleLine(true)
            background = pillBg(ctx, softFill)
            val px = dp(ctx, SP_M)
            setPadding(px, dp(ctx, SP_XS), px, dp(ctx, SP_XS))
            layoutParams = wrapWrap()
            contentDescription = "Status: $label"
        }

    fun input(ctx: Context, hint: String, multi: Boolean = false,
              maxChars: Int = 600): EditText = EditText(ctx).apply {
        this.hint = hint
        textSize = 16f
        setTextColor(SILVER)
        setHintTextColor(SILVER_FAINT)
        background = bg(ctx, RAISED, R_INPUT, STROKE)
        val p = dp(ctx, SP_M)
        setPadding(p, p, p, p)
        minHeight = dp(ctx, 52)
        if (multi) {
            minLines = 3
            isSingleLine = false
            gravity = Gravity.TOP or Gravity.START
        } else {
            isSingleLine = false
            maxLines = 3
        }
        filters = arrayOf(android.text.InputFilter.LengthFilter(maxChars))
        layoutParams = matchWrap()
    }

    fun row(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = matchWrap()
    }

    /** Label above value for bible / checklist / meta. Stacked, never
     *  side-by-side: long labels (PROTAGONIST, SUPPORTING CHARACTER)
     *  overlapped the value in the old fixed 92dp label column. */
    fun keyValue(ctx: Context, key: String, value: String,
                 valueColor: Int = SILVER): LinearLayout {
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = matchWrap()
        }
        val k = caption(ctx, key.uppercase()).apply {
            layoutParams = matchWrap()
        }
        val v = text(ctx, value, 14.5f, valueColor).apply {
            layoutParams = matchWrap()
        }
        col.addView(k)
        col.addView(spacer(ctx, SP_XS))
        col.addView(v)
        return col
    }
}
