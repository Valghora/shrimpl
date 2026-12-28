package com.valghora.shrimpl.sites

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import com.google.android.material.textview.MaterialTextView
import com.valghora.shrimpl.R

/** What a site window shows in a desktop window's title bar, after Android's own icon and arrow: the site's icon and name (docs/SHRIMPL_SPEC.md R16.4). */
class SiteTitleBar(context: Context) : LinearLayout(context) {
    private val image = ImageView(context).apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val label: TextView = MaterialTextView(context, null, com.google.android.material.R.attr.textAppearanceTitleSmall).apply {
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val gap = resources.getDimensionPixelSize(R.dimen.title_bar_gap)
        setPaddingRelative(gap, 0, gap, 0)
        val size = resources.getDimensionPixelSize(R.dimen.title_bar_icon)
        addView(image, LayoutParams(size, size))
        addView(label, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = gap })
    }

    var name: CharSequence
        get() = label.text
        set(value) {
            label.text = value
        }

    var icon: Bitmap? = null
        set(value) {
            field = value
            image.setImageBitmap(value)
        }

    /**
     * Colors the name for a bar that is [dark] or not: the color of text, softer while the window isn't [inFront]. On a
     * color of the user's own ([custom]), black or white, whichever can be read there.
     */
    fun colorFor(dark: Boolean, custom: Boolean, inFront: Boolean) {
        val role = if (inFront) com.google.android.material.R.attr.colorOnSurface else com.google.android.material.R.attr.colorOnSurfaceVariant
        label.setTextColor(if (custom) (if (dark) Color.WHITE else Color.BLACK) else MaterialColors.getColor(this, role))
    }
}
