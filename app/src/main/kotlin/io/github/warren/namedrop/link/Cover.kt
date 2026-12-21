package io.github.warren.namedrop.link

import android.content.Context
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import io.github.warren.namedrop.R
import io.github.warren.namedrop.quietly

/**
 * A full-screen overlay over the Quick Share sheet, so the user can't pick a device in it, and
 * where they choose Share or Receive Only (PROTOCOL.md 5.3: our activity is hidden during a swap).
 * Needs "Display over other apps"; without it, [show] does nothing. Main thread only.
 */
class Cover(private val context: Context, private val onCancel: () -> Unit) {
    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var status: TextView? = null
    private var choice: View? = null
    private var onShare: (() -> Unit)? = null
    private var onReceiveOnly: (() -> Unit)? = null

    val isAsking get() = onShare != null

    fun show(text: String) {
        if (root != null) return setText(text)
        if (!Settings.canDrawOverlays(context)) return
        val pad = (32 * context.resources.displayMetrics.density).toInt()
        val label = TextView(context).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
        }
        val share = Button(context).apply {
            setText(R.string.cover_share)
            setOnClickListener { onShare?.invoke() }
        }
        val receiveOnly = Button(context).apply {
            setText(R.string.cover_receive_only)
            setOnClickListener { onReceiveOnly?.invoke() }
        }
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(share, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(receiveOnly, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val cancel = Button(context).apply {
            this.text = context.getString(android.R.string.cancel)
            setOnClickListener { cancel() }
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xF0101418.toInt())
            setPadding(pad, pad, pad, pad)
            addView(label)
            addView(buttons, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
            addView(cancel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad })
            // Back cancels too (the overlay has focus, so it gets the key).
            isFocusableInTouchMode = true
            setOnKeyListener { _, code, event ->
                (code == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP).also { if (it) cancel() }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        )
        wm.addView(layout, params)
        layout.requestFocus()
        root = layout
        status = label
        choice = buttons
    }

    /** Gone at once, whatever the link is doing; the link closes behind it. */
    private fun cancel() {
        hide()
        onCancel()
    }

    fun setText(text: String) {
        status?.text = text
    }

    /** Shows Share / Receive only under [text]; each handler runs once, then the buttons go. */
    fun ask(text: String, share: () -> Unit, receiveOnly: () -> Unit) {
        setText(text)
        onShare = { endAsk(); share() }
        onReceiveOnly = { endAsk(); receiveOnly() }
        choice?.visibility = View.VISIBLE
    }

    fun endAsk() {
        onShare = null
        onReceiveOnly = null
        choice?.visibility = View.GONE
    }

    fun hide() {
        root?.let { quietly { wm.removeView(it) } }
        root = null
        status = null
        choice = null
        onShare = null
        onReceiveOnly = null
    }
}
