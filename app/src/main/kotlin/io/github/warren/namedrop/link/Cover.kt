package io.github.warren.namedrop.link

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.warren.namedrop.quietly

/**
 * A full-screen overlay over the Quick Share sheet, so the user can't pick a device in it.
 * Needs "Display over other apps"; without it, [show] does nothing. Main thread only.
 */
class Cover(private val context: Context, private val onCancel: () -> Unit) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var status: TextView? = null

    fun show(text: String) {
        if (root != null) return setText(text)
        if (!Settings.canDrawOverlays(context)) return
        val label = TextView(context).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
        }
        val cancel = Button(context).apply {
            this.text = context.getString(android.R.string.cancel)
            setOnClickListener { onCancel() }
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xF0101418.toInt())
            val pad = (32 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            addView(label)
            addView(cancel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        )
        wm.addView(layout, params)
        root = layout
        status = label
    }

    fun setText(text: String) {
        status?.text = text
    }

    fun hide() {
        root?.let { quietly { wm.removeView(it) } }
        root = null
        status = null
    }
}
